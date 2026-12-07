// Unit tests for the browser SOAP client (run: node --test src/test/js)
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  NS, escapeXml, buildEnvelope, parseXml, readSoapResponse, asList, call, SoapError,
} from '../../main/resources/static/js/soap.js';

const ok = (inner) => `<?xml version="1.0" encoding="UTF-8"?>
<SOAP-ENV:Envelope xmlns:SOAP-ENV="http://schemas.xmlsoap.org/soap/envelope/"><SOAP-ENV:Header/>
<SOAP-ENV:Body>${inner}</SOAP-ENV:Body></SOAP-ENV:Envelope>`;

const fault = (code, message, detail) => ok(`<SOAP-ENV:Fault><faultcode>SOAP-ENV:${code}</faultcode>
<faultstring xml:lang="en">${message}</faultstring>${detail ? `<detail>${detail}</detail>` : ''}</SOAP-ENV:Fault>`);

test('escapeXml escapes the five XML special characters', () => {
  assert.equal(escapeXml(`a<b>&"c'`), 'a&lt;b&gt;&amp;&quot;c&apos;');
  assert.equal(escapeXml(42), '42');
});

test('buildEnvelope wraps the operation in a SOAP 1.1 body, fields in order', () => {
  const xml = buildEnvelope('InitiateTransferRequest', {
    idempotencyKey: 'key-12345', fromIban: 'TR1', amount: '10.50', description: 'rent & food',
  });
  assert.match(xml, /^<soapenv:Envelope xmlns:soapenv="http:\/\/schemas.xmlsoap.org\/soap\/envelope\/"/);
  assert.ok(xml.includes(`<ib:InitiateTransferRequest xmlns:ib="${NS}">`));
  assert.ok(xml.indexOf('<ib:idempotencyKey>') < xml.indexOf('<ib:fromIban>'));
  assert.ok(xml.includes('<ib:description>rent &amp; food</ib:description>'));
});

test('buildEnvelope omits empty, null and undefined fields', () => {
  const xml = buildEnvelope('ListTransactionsRequest', { iban: '', status: null, limit: undefined });
  assert.ok(xml.includes('<ib:ListTransactionsRequest xmlns:ib="' + NS + '"></ib:ListTransactionsRequest>'));
});

test('parseXml builds a tree with local names, text and decoded entities', () => {
  const root = parseXml('<?xml version="1.0"?><a:root xmlns:a="x"><a:item>1 &amp; 2</a:item><a:empty/></a:root>');
  assert.equal(root.name, 'root');
  assert.equal(root.children[0].name, 'item');
  assert.equal(root.children[0].text, '1 & 2');
  assert.equal(root.children[1].name, 'empty');
});

test('parseXml rejects malformed XML', () => {
  assert.throws(() => parseXml('<a><b></a>'), /malformed/i);
});

test('readSoapResponse returns the body payload as plain objects, repeated elements as arrays', () => {
  const res = readSoapResponse(ok(`<ns2:ListBanksResponse xmlns:ns2="${NS}">
    <ns2:bank><ns2:code>G15ABANK</ns2:code><ns2:name>Bank A</ns2:name></ns2:bank>
    <ns2:bank><ns2:code>G15BBANK</ns2:code><ns2:name>Bank B</ns2:name></ns2:bank>
  </ns2:ListBanksResponse>`));
  assert.equal(res.fault, null);
  assert.equal(res.operation, 'ListBanksResponse');
  assert.deepEqual(res.body.bank.map((b) => b.code), ['G15ABANK', 'G15BBANK']);
});

test('readSoapResponse reads a business fault with its error code', () => {
  const res = readSoapResponse(fault('Client', 'Account X has insufficient funds',
    `<ns2:code xmlns:ns2="${NS}">INSUFFICIENT_FUNDS</ns2:code>`));
  assert.deepEqual(res.fault, { kind: 'client', code: 'INSUFFICIENT_FUNDS', message: 'Account X has insufficient funds' });
});

test('readSoapResponse reads a schema validation fault', () => {
  const res = readSoapResponse(fault('Client', 'Validation error',
    '<spring-ws:ValidationError xmlns:spring-ws="http://springframework.org/spring-ws">cvc-minExclusive-valid: -5 is not valid</spring-ws:ValidationError>'));
  assert.equal(res.fault.code, 'VALIDATION_ERROR');
  assert.match(res.fault.message, /-5 is not valid/);
});

test('readSoapResponse marks a server fault without detail as INTERNAL_ERROR', () => {
  const res = readSoapResponse(fault('Server', 'Internal server error'));
  assert.deepEqual(res.fault, { kind: 'server', code: 'INTERNAL_ERROR', message: 'Internal server error' });
});

test('asList normalises missing, single and repeated values', () => {
  assert.deepEqual(asList(undefined), []);
  assert.deepEqual(asList({ a: 1 }), [{ a: 1 }]);
  assert.deepEqual(asList([1, 2]), [1, 2]);
});

test('call posts the envelope as text/xml and returns the body', async () => {
  let seen;
  const fetchImpl = async (url, init) => {
    seen = { url, init };
    return { ok: true, status: 200, text: async () => ok(`<ns2:GetAccountResponse xmlns:ns2="${NS}"><ns2:account><ns2:iban>TR1</ns2:iban></ns2:account></ns2:GetAccountResponse>`) };
  };
  const body = await call('GetAccountRequest', { iban: 'TR1' }, { fetchImpl, endpoint: '/ws' });
  assert.equal(seen.url, '/ws');
  assert.equal(seen.init.method, 'POST');
  assert.match(seen.init.headers['Content-Type'], /^text\/xml/);
  assert.equal(body.account.iban, 'TR1');
});

test('call throws a SoapError for a fault returned with HTTP 500', async () => {
  const fetchImpl = async () => ({ ok: false, status: 500, text: async () => fault('Client', 'Bank X is not part of the network', `<ns2:code xmlns:ns2="${NS}">BANK_NOT_FOUND</ns2:code>`) });
  await assert.rejects(call('InitiateTransferRequest', {}, { fetchImpl }), (err) => {
    assert.ok(err instanceof SoapError);
    assert.equal(err.code, 'BANK_NOT_FOUND');
    return true;
  });
});

test('call turns a network failure into a SoapError with code NETWORK', async () => {
  const fetchImpl = async () => { throw new TypeError('Failed to fetch'); };
  await assert.rejects(call('ListBanksRequest', {}, { fetchImpl }), { code: 'NETWORK' });
});

test('call turns a non-SOAP error page into a SoapError with code HTTP_<status>', async () => {
  const fetchImpl = async () => ({ ok: false, status: 502, text: async () => '<html>Bad gateway</html>' });
  await assert.rejects(call('ListBanksRequest', {}, { fetchImpl }), { code: 'HTTP_502' });
});
