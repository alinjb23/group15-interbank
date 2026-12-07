// Unit tests for UI formatting helpers (run: node --test src/test/js/*.test.mjs)
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  formatMoney, shortId, formatTime, statusView, newRequestKey, faultHeadline, shortIban,
} from '../../main/resources/static/js/format.js';

test('formatMoney groups thousands, keeps two decimals and appends the currency', () => {
  assert.equal(formatMoney('25000', 'TRY'), '25,000.00 TRY');
  assert.equal(formatMoney('150.25', 'EUR'), '150.25 EUR');
  assert.equal(formatMoney('0.5', 'TRY'), '0.50 TRY');
});

test('formatMoney shows a dash for a missing amount', () => {
  assert.equal(formatMoney(undefined, 'TRY'), '–');
});

test('shortId keeps the first 8 characters of a UUID', () => {
  assert.equal(shortId('3f2a9c1e-1111-2222-3333-444455556666'), '3f2a9c1e');
  assert.equal(shortId(''), '');
});

test('formatTime renders a 24-hour clock time in the given zone', () => {
  assert.equal(formatTime('2026-12-06T09:05:07.123Z', 'UTC'), '09:05:07');
  assert.equal(formatTime(undefined, 'UTC'), '');
});

test('statusView maps transfer states to board labels', () => {
  assert.deepEqual(statusView('PENDING'), { label: 'Pending', modifier: 'pending', live: true });
  assert.deepEqual(statusView('COMPLETED'), { label: 'Settled', modifier: 'completed', live: false });
  assert.deepEqual(statusView('REJECTED'), { label: 'Rejected', modifier: 'rejected', live: false });
});

test('newRequestKey produces a schema-valid idempotency key (8-64 chars, [A-Za-z0-9_-])', () => {
  const key = newRequestKey(() => '0b7e1d3a-aaaa-bbbb-cccc-111122223333');
  assert.equal(key, 'ui-0b7e1d3a-aaaa-bbbb-cccc-111122223333');
  assert.match(key, /^[A-Za-z0-9_-]{8,64}$/);
});

test('shortIban keeps the country, check digits and last four characters', () => {
  assert.equal(shortIban('TR150001000000000000000001'), 'TR15…0001');
  assert.equal(shortIban('TR1500'), 'TR1500');
  assert.equal(shortIban(undefined), '');
});

test('faultHeadline turns an error code into a readable headline', () => {
  assert.equal(faultHeadline('INSUFFICIENT_FUNDS'), 'Insufficient funds');
  assert.equal(faultHeadline('NETWORK'), 'Service unreachable');
  assert.equal(faultHeadline(undefined), 'Request failed');
});
