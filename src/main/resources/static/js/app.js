// Console wiring: every read and write goes through the SOAP API (/ws) via soap.js.
import { call, asList } from './soap.js';
import { formatMoney, shortId, shortIban, formatTime, statusView, newRequestKey, faultHeadline } from './format.js';

const $ = (selector) => document.querySelector(selector);
const POLL_MS = 3000;

const state = {
  accounts: [],
  banks: [],
  statuses: new Map(),
  bankFilter: new URLSearchParams(location.search).get('bank') ?? '',
  requestKey: newRequestKey(),
  lastRequest: null,
  verifyTimer: null,
};

// ---------------------------------------------------------------- small DOM helpers

function el(tag, attrs = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(attrs)) {
    if (value === undefined || value === null || value === false) continue;
    if (key === 'class') node.className = value;
    else if (key === 'text') node.textContent = value;
    else if (key.startsWith('on')) node.addEventListener(key.slice(2), value);
    else node.setAttribute(key, value === true ? '' : value);
  }
  for (const child of children.flat()) {
    if (child !== null && child !== undefined) node.append(child);
  }
  return node;
}

function skeleton(tbody, columns, rows = 3) {
  tbody.replaceChildren(...Array.from({ length: rows }, () => el('tr', { class: 'skeleton', 'aria-hidden': 'true' },
    Array.from({ length: columns }, () => el('td', {}, el('span'))))));
}

function showState(container, kind, lines = [], retry) {
  container.className = `state${kind === 'error' ? ' state--error' : ''}`;
  const parts = lines.map((line) => el('p', { text: line }));
  if (retry) parts.push(el('button', { class: 'btn', type: 'button', text: 'Try again', onclick: retry }));
  container.replaceChildren(...parts);
}

const clearState = (container) => { container.className = 'state'; container.replaceChildren(); };

function setUrlParam(key, value) {
  const url = new URL(location.href);
  if (value) url.searchParams.set(key, value); else url.searchParams.delete(key);
  history.replaceState(null, '', url);
}

// ---------------------------------------------------------------- accounts and banks

async function loadReferenceData() {
  const rows = $('[data-account-rows]');
  const stateBox = $('[data-account-state]');
  if (state.accounts.length === 0) skeleton(rows, 5);
  try {
    const [banks, accounts] = await Promise.all([call('ListBanksRequest'), call('ListAccountsRequest')]);
    state.banks = asList(banks.bank);
    state.accounts = asList(accounts.account);
    renderBankControls();
    renderAccounts();
  } catch (error) {
    rows.replaceChildren();
    showState(stateBox, 'error', [faultHeadline(error.code), error.message], loadReferenceData);
  }
}

function renderBankControls() {
  const filter = $('[data-bank-filter]');
  filter.replaceChildren(
    ...[{ code: '', name: 'All banks' }, ...state.banks].map((bank) => el('button', {
      type: 'button', class: 'choice__cell', 'data-bank': bank.code,
      'aria-pressed': String(state.bankFilter === bank.code), text: bank.name,
      onclick: () => { state.bankFilter = bank.code; setUrlParam('bank', bank.code); renderBankControls(); renderAccounts(); },
    })),
  );

  const fromSelect = $('[data-from-select]');
  const chosenFrom = fromSelect.value;
  fromSelect.replaceChildren(el('option', { value: '', text: 'Choose an account' }),
    ...state.accounts.filter((a) => a.status === 'ACTIVE').map((a) => el('option', {
      value: a.iban, text: `${a.ownerName}, ${a.bankCode} (${formatMoney(a.balance, a.currency)})`,
    })));
  fromSelect.value = chosenFrom;

  const bankSelect = $('[data-bank-select]');
  const chosenBank = bankSelect.value;
  bankSelect.replaceChildren(el('option', { value: '', text: 'Choose a bank' }),
    ...state.banks.map((b) => el('option', { value: b.code, text: `${b.name} (${b.code})` })));
  bankSelect.value = chosenBank;

  $('[data-iban-list]').replaceChildren(...state.accounts.map((a) => el('option', {
    value: a.iban, label: `${a.ownerName}, ${a.bankCode}`,
  })));
}

function renderAccounts() {
  const rows = $('[data-account-rows]');
  const stateBox = $('[data-account-state]');
  const visible = state.accounts.filter((a) => !state.bankFilter || a.bankCode === state.bankFilter);
  if (visible.length === 0) {
    rows.replaceChildren();
    showState(stateBox, 'empty', ['No accounts at this bank yet.']);
    return;
  }
  clearState(stateBox);
  rows.replaceChildren(...visible.map((a) => el('tr', {},
    el('td', { class: 'table__owner', text: a.ownerName }),
    el('td', { text: a.iban }),
    el('td', { class: 'table__muted', text: a.bankName }),
    el('td', {}, el('span', { class: a.status === 'FROZEN' ? 'tag tag--frozen' : 'tag', text: a.status === 'FROZEN' ? 'Frozen' : 'Active' })),
    el('td', { class: 'num table__balance', text: formatMoney(a.balance, a.currency) }),
  )));
}

// ---------------------------------------------------------------- settlement board

async function loadBoard({ quiet = false } = {}) {
  const rows = $('[data-board-rows]');
  const stateBox = $('[data-board-state]');
  if (!quiet) skeleton(rows, 4, 4);
  try {
    const result = await call('ListTransactionsRequest', { limit: 12 });
    const transfers = asList(result.transfer);
    const changed = renderBoard(transfers);
    $('[data-clock]').textContent = `Updated ${formatTime(new Date().toISOString())}`;
    return { changed, pending: transfers.some((t) => t.status === 'PENDING') };
  } catch (error) {
    rows.replaceChildren();
    showState(stateBox, 'error', [faultHeadline(error.code), error.message], () => loadBoard());
    return { changed: false, pending: false };
  }
}

/** Account owner for an IBAN, or "Unknown account" when no bank in the network holds it. */
function ownerOf(iban) {
  return state.accounts.find((a) => a.iban === iban)?.ownerName ?? 'Unknown account';
}

function renderBoard(transfers) {
  const rows = $('[data-board-rows]');
  const stateBox = $('[data-board-state]');
  if (transfers.length === 0) {
    rows.replaceChildren();
    showState(stateBox, 'empty', ['No transfers yet. Send one with the form and it appears here as pending.']);
    return false;
  }
  clearState(stateBox);
  let anyChanged = false;
  rows.replaceChildren(...transfers.map((t) => {
    const previous = state.statuses.get(t.transactionId);
    const changed = previous !== undefined && previous !== t.status;
    anyChanged ||= changed || previous === undefined;
    state.statuses.set(t.transactionId, t.status);
    const view = statusView(t.status);
    return el('tr', { class: changed ? 'row--changed' : null, onclick: () => verify(t.transactionId) },
      el('td', {},
        el('button', {
          type: 'button', class: 'board__row-button', 'aria-label': `Verify transfer ${shortId(t.transactionId)} from ${ownerOf(t.fromIban)}`,
          text: ownerOf(t.fromIban), onclick: (e) => { e.stopPropagation(); verify(t.transactionId); },
        }),
        el('span', { class: 'board__bank', text: `${t.fromBankCode}, ${shortIban(t.fromIban)}` })),
      el('td', {}, el('span', { class: 'board__iban', text: ownerOf(t.toIban) }),
        el('span', { class: 'board__bank', text: `${t.toBankCode}, ${shortIban(t.toIban)}` })),
      el('td', { class: 'num board__amount', text: formatMoney(t.amount, t.currency) }),
      el('td', {}, el('span', { class: `status status--${view.modifier}`, title: t.failureReason || null },
        view.live || changed ? el('span', { class: 'status__live', 'aria-hidden': 'true' }) : null,
        view.label),
        el('span', { class: 'board__time', text: `Sent ${formatTime(t.createdAt)}` })),
    );
  }));
  return anyChanged;
}

// ---------------------------------------------------------------- Kafka event log

async function loadEvents() {
  const rows = $('[data-event-rows]');
  const stateBox = $('[data-event-state]');
  if (!rows.children.length) skeleton(rows, 6);
  try {
    const events = asList((await call('GetAuditLogRequest', { limit: 15 })).event);
    if (events.length === 0) {
      rows.replaceChildren();
      showState(stateBox, 'empty', ['No events yet. Every transfer adds an initiated and a settled event here.']);
      return;
    }
    clearState(stateBox);
    rows.replaceChildren(...events.map((e) => el('tr', {},
      el('td', { class: 'table__muted', text: formatTime(e.recordedAt) }),
      el('td', { class: 'table__owner', text: e.eventType === 'TRANSFER_INITIATED' ? 'Initiated' : 'Settled' }),
      el('td', {}, el('button', { type: 'button', class: 'linklike', text: shortId(e.transactionId), onclick: () => verify(e.transactionId) })),
      el('td', { class: 'table__muted', text: e.topic }),
      el('td', { class: 'num', text: e.partition }),
      el('td', { class: 'num', text: e.offset }),
    )));
  } catch (error) {
    rows.replaceChildren();
    showState(stateBox, 'error', [faultHeadline(error.code), error.message], loadEvents);
  }
}

// ---------------------------------------------------------------- transfer form

function transferFields(form) {
  const data = new FormData(form);
  return {
    idempotencyKey: state.requestKey,
    fromIban: data.get('fromIban'),
    toIban: String(data.get('toIban')).trim().toUpperCase(),
    toBankCode: data.get('toBankCode'),
    amount: data.get('amount'),
    currency: data.get('currency'),
    description: String(data.get('description') ?? '').trim(),
  };
}

function showOutcome(kind, code, message, transactionId) {
  const box = $('[data-transfer-outcome]');
  box.className = `outcome${kind === 'fault' ? ' outcome--fault' : ''}`;
  const parts = [
    el('p', { class: 'outcome__code', text: code }),
    el('p', { class: 'outcome__message', text: message }),
  ];
  if (transactionId) {
    parts.push(el('p', {}, el('button', {
      type: 'button', class: 'linklike', text: `Follow ${shortId(transactionId)} in verify`, onclick: () => verify(transactionId),
    })));
  }
  box.replaceChildren(...parts);
}

async function sendTransfer(fields, submitButton) {
  submitButton.setAttribute('aria-busy', 'true');
  submitButton.disabled = true;
  try {
    const result = await call('InitiateTransferRequest', fields);
    const t = result.transfer;
    showOutcome('ok', `Accepted, ${formatMoney(t.amount, t.currency)}`, result.message, t.transactionId);
    state.lastRequest = fields;
    $('[data-resend]').disabled = false;
    rotateKey();
    await refreshAll();
  } catch (error) {
    showOutcome('fault', `${faultHeadline(error.code)} (${error.code})`, error.message);
  } finally {
    submitButton.removeAttribute('aria-busy');
    submitButton.disabled = false;
  }
}

function rotateKey() {
  state.requestKey = newRequestKey();
  showKey();
}

function showKey() {
  const key = $('[data-key]');
  key.textContent = state.requestKey;
  key.title = state.requestKey;
}

function wireTransferForm() {
  const form = $('[data-transfer-form]');
  const fromSelect = $('[data-from-select]');
  const toIban = $('#toIban');

  fromSelect.addEventListener('change', () => {
    const account = state.accounts.find((a) => a.iban === fromSelect.value);
    $('[data-currency]').value = account?.currency ?? 'TRY';
  });
  toIban.addEventListener('change', () => {
    const account = state.accounts.find((a) => a.iban === toIban.value.trim().toUpperCase());
    if (account) $('[data-bank-select]').value = account.bankCode;
  });

  form.addEventListener('submit', (event) => {
    event.preventDefault();
    if (!form.reportValidity()) return;
    sendTransfer(transferFields(form), $('[data-submit]'));
  });

  $('[data-resend]').addEventListener('click', (event) => {
    if (state.lastRequest) sendTransfer(state.lastRequest, event.currentTarget);
  });
  showKey();
}

// ---------------------------------------------------------------- verification

function routeStep(label, event) {
  if (!event) {
    return el('li', { class: 'route__missing' },
      el('span', { class: 'route__step', text: label }),
      el('span', { class: 'route__where', text: 'Waiting for this event' }));
  }
  return el('li', {},
    el('span', { class: 'route__step', text: label }),
    el('span', { class: 'route__where', text: `${event.topic}, partition ${event.partition}` }),
    el('span', { class: 'route__offset', text: `Offset ${event.offset}` }),
    el('span', { class: 'route__where', text: `Recorded ${formatTime(event.recordedAt)}` }));
}

function fact(label, value) {
  return value ? el('div', {}, el('dt', { text: label }), el('dd', { text: value })) : null;
}

async function verify(transactionId, { poll = false } = {}) {
  clearTimeout(state.verifyTimer);
  const box = $('[data-verify-result]');
  if (!poll) {
    $('#transactionId').value = transactionId;
    setUrlParam('tx', transactionId);
    box.replaceChildren(el('p', { class: 'table__muted', text: 'Checking both banks' }));
    $('#verify').scrollIntoView({ block: 'start' });
  }

  try {
    const v = await call('VerifyTransactionRequest', { transactionId });
    const t = v.transfer;
    const events = asList(v.event);
    const initiated = events.find((e) => e.eventType === 'TRANSFER_INITIATED');
    const settled = events.find((e) => e.eventType === 'TRANSFER_SETTLED');
    const verified = v.verified === 'true';
    const headline = verified ? 'Verified' : statusView(t.status).label;

    box.replaceChildren(
      el('div', { class: `verdict${verified ? ' verdict--verified' : ''}` },
        el('h3', { text: headline }),
        el('p', { text: v.verificationMessage })),
      el('dl', { class: 'facts' },
        fact('Transaction', t.transactionId),
        fact('Amount', formatMoney(t.amount, t.currency)),
        fact('From', `${t.fromIban}, ${t.fromBankCode}`),
        fact('To', `${t.toIban}, ${t.toBankCode}`),
        fact('Created', formatTime(t.createdAt)),
        fact('Settled', formatTime(t.settledAt))),
      el('ol', { class: 'route', 'aria-label': 'Kafka events for this transaction' },
        routeStep('Initiated by sending bank', initiated),
        routeStep('Settled by receiving bank', settled)),
    );
    if (t.status === 'PENDING' || (t.status === 'COMPLETED' && !verified)) {
      state.verifyTimer = setTimeout(() => verify(transactionId, { poll: true }), 1500);
    }
  } catch (error) {
    box.replaceChildren(el('div', { class: 'outcome outcome--fault' },
      el('p', { class: 'outcome__code', text: `${faultHeadline(error.code)} (${error.code})` }),
      el('p', { class: 'outcome__message', text: error.message })));
  }
}

function wireVerifyForm() {
  const form = $('[data-verify-form]');
  form.addEventListener('submit', (event) => {
    event.preventDefault();
    if (!form.reportValidity()) return;
    verify($('#transactionId').value.trim());
  });
}

// ---------------------------------------------------------------- polling

async function refreshAll() {
  const board = await loadBoard({ quiet: true });
  if (board.changed || board.pending) {
    await Promise.all([loadReferenceData(), loadEvents()]);
  }
}

function startPolling() {
  setInterval(() => {
    if (!document.hidden) refreshAll();
  }, POLL_MS);
}

// ---------------------------------------------------------------- start

wireTransferForm();
wireVerifyForm();
skeleton($('[data-board-rows]'), 4, 4);
await loadReferenceData(); // the board names account owners, so accounts load first
await Promise.all([loadBoard({ quiet: true }), loadEvents()]);
const initialTx = new URLSearchParams(location.search).get('tx');
if (initialTx) verify(initialTx);
startPolling();
