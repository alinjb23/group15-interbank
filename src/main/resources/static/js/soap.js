// Minimal SOAP 1.1 client for the Interbank service. No dependencies; works in the browser and in Node.

export const NS = 'http://group15.com/interbank';
const SOAP_ENV = 'http://schemas.xmlsoap.org/soap/envelope/';

export class SoapError extends Error {
  constructor(code, message, kind = 'client') {
    super(message);
    this.name = 'SoapError';
    this.code = code;
    this.kind = kind;
  }
}

export function escapeXml(value) {
  return String(value)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&apos;');
}

/** Builds a SOAP envelope; fields keep their order (the XSD uses xs:sequence) and blanks are omitted. */
export function buildEnvelope(operation, fields = {}) {
  const body = Object.entries(fields)
    .filter(([, v]) => v !== undefined && v !== null && v !== '')
    .map(([k, v]) => `<ib:${k}>${escapeXml(v)}</ib:${k}>`)
    .join('');
  return `<soapenv:Envelope xmlns:soapenv="${SOAP_ENV}"><soapenv:Header/><soapenv:Body>`
    + `<ib:${operation} xmlns:ib="${NS}">${body}</ib:${operation}>`
    + '</soapenv:Body></soapenv:Envelope>';
}

const ENTITIES = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'" };

function decode(text) {
  return text.replace(/&(#x[0-9a-f]+|#\d+|\w+);/gi, (m, e) => {
    if (e[0] === '#') {
      return String.fromCodePoint(e[1].toLowerCase() === 'x' ? parseInt(e.slice(2), 16) : parseInt(e.slice(1), 10));
    }
    return ENTITIES[e] ?? m;
  });
}

const localName = (qname) => qname.slice(qname.indexOf(':') + 1);

/** Parses the XML subset SOAP responses use: elements, attributes (ignored), text, entities. */
export function parseXml(xml) {
  const tokens = xml.replace(/<\?[\s\S]*?\?>/g, '').replace(/<!--[\s\S]*?-->/g, '')
    .match(/<[^>]+>|[^<]+/g) ?? [];
  const root = { name: '#document', text: '', children: [] };
  const stack = [root];
  for (const token of tokens) {
    const top = stack[stack.length - 1];
    if (token.startsWith('</')) {
      const name = localName(token.slice(2, -1).trim());
      if (stack.length < 2 || top.name !== name) throw new Error(`Malformed XML near ${token}`);
      stack.pop();
    } else if (token.startsWith('<')) {
      const selfClosing = token.endsWith('/>');
      const name = localName(token.slice(1, selfClosing ? -2 : -1).trim().split(/\s/)[0]);
      const node = { name, text: '', children: [] };
      top.children.push(node);
      if (!selfClosing) stack.push(node);
    } else {
      top.text += decode(token);
    }
  }
  if (stack.length !== 1 || root.children.length !== 1) throw new Error('Malformed XML document');
  const doc = root.children[0];
  trim(doc);
  return doc;
}

function trim(node) {
  node.text = node.text.trim();
  node.children.forEach(trim);
}

/** Leaf -> its text; element -> object keyed by child name, repeated children -> array. */
function toPlain(node) {
  if (node.children.length === 0) return node.text;
  const out = {};
  for (const child of node.children) {
    const value = toPlain(child);
    if (child.name in out) {
      out[child.name] = [].concat(out[child.name], value);
    } else {
      out[child.name] = value;
    }
  }
  return out;
}

const find = (node, name) => node.children.find((c) => c.name === name);

export function readSoapResponse(xml) {
  const envelope = parseXml(xml);
  const body = envelope && find(envelope, 'Body');
  const payload = body?.children[0];
  if (!payload) throw new SoapError('BAD_RESPONSE', 'The server sent an empty SOAP body', 'server');

  if (payload.name === 'Fault') {
    const faultcode = find(payload, 'faultcode')?.text ?? '';
    const message = find(payload, 'faultstring')?.text ?? 'Unknown error';
    const kind = /server/i.test(faultcode) ? 'server' : 'client';
    const detail = find(payload, 'detail');
    const codeNode = detail && find(detail, 'code');
    const validation = detail && find(detail, 'ValidationError');
    let code = kind === 'server' ? 'INTERNAL_ERROR' : 'CLIENT_ERROR';
    let text = message;
    if (codeNode) code = codeNode.text;
    else if (validation) {
      code = 'VALIDATION_ERROR';
      text = `${message}: ${validation.text}`;
    }
    return { fault: { kind, code, message: text } };
  }
  return { fault: null, operation: payload.name, body: toPlain(payload) || {} };
}

export const asList = (value) => (value === undefined || value === null ? [] : [].concat(value));

/** Sends one SOAP operation and resolves with its response payload, or rejects with a SoapError. */
export async function call(operation, fields = {}, { fetchImpl = globalThis.fetch, endpoint = '/ws' } = {}) {
  let response;
  try {
    response = await fetchImpl(endpoint, {
      method: 'POST',
      headers: { 'Content-Type': 'text/xml; charset=utf-8', SOAPAction: '""' },
      body: buildEnvelope(operation, fields),
    });
  } catch (e) {
    throw new SoapError('NETWORK', 'The service could not be reached. Check your connection and try again.', 'server');
  }
  const text = await response.text();
  let parsed;
  try {
    parsed = readSoapResponse(text);
  } catch (e) {
    throw new SoapError(`HTTP_${response.status}`, `The service answered with HTTP ${response.status}.`, 'server');
  }
  if (parsed.fault) throw new SoapError(parsed.fault.code, parsed.fault.message, parsed.fault.kind);
  return parsed.body;
}
