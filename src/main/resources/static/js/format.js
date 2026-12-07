// Pure display helpers for the console. No DOM access, so they are unit-tested in Node.

const MONEY = new Intl.NumberFormat('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

export function formatMoney(amount, currency) {
  if (amount === undefined || amount === null || amount === '') return '–';
  return `${MONEY.format(Number(amount))} ${currency ?? ''}`.trim();
}

export function shortIban(iban) {
  if (!iban) return '';
  return iban.length > 10 ? `${iban.slice(0, 4)}…${iban.slice(-4)}` : iban;
}

export const shortId =(id) => (id ? String(id).slice(0, 8) : '');

export function formatTime(iso, timeZone) {
  if (!iso) return '';
  return new Intl.DateTimeFormat('en-GB', {
    hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false, timeZone,
  }).format(new Date(iso));
}

const STATUS = {
  PENDING: { label: 'Pending', modifier: 'pending', live: true },
  COMPLETED: { label: 'Settled', modifier: 'completed', live: false },
  REJECTED: { label: 'Rejected', modifier: 'rejected', live: false },
};

export const statusView = (status) => ({ ...(STATUS[status] ?? { label: status, modifier: 'pending', live: false }) });

export const newRequestKey = (uuid = () => crypto.randomUUID()) => `ui-${uuid()}`;

const HEADLINES = {
  NETWORK: 'Service unreachable',
  VALIDATION_ERROR: 'Request rejected by the schema',
  INTERNAL_ERROR: 'Server error',
};

export function faultHeadline(code) {
  if (!code) return 'Request failed';
  if (HEADLINES[code]) return HEADLINES[code];
  const words = code.toLowerCase().replace(/_/g, ' ');
  return words.charAt(0).toUpperCase() + words.slice(1);
}
