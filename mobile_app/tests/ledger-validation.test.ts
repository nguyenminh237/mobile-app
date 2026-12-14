import test from 'node:test';
import assert from 'node:assert/strict';
import { calendarDate, ledgerAmount, ledgerId, ledgerNote, vietnamToday } from '../src/transactions/ledger-validation';
import { formatVnd, totalBalance } from '../src/wallets/money';
import { monthRange } from '../src/transactions/filters';

test('VND input boundaries and historical large integers stay exact', () => {
  assert.equal(ledgerAmount('1'), '1');
  assert.equal(ledgerAmount('999999999999999'), '999999999999999');
  for (const invalid of ['0', '-1', '1.5', '1000000000000000', '1e3']) assert.throws(() => ledgerAmount(invalid));
  assert.equal(ledgerId('9007199254740993'), '9007199254740993');
  assert.throws(() => ledgerId('9223372036854775808'));
  assert.equal(formatVnd('9007199254740993'), '9.007.199.254.740.993 VND');
  assert.equal(totalBalance([{ balance: '9007199254740993' }, { balance: '1' }]), '9007199254740994');
});

test('calendar dates use Vietnam day boundaries and notes use code points', () => {
  const now = new Date('2026-12-03T17:01:00Z');
  assert.equal(vietnamToday(now), '2026-12-04');
  assert.equal(calendarDate('2024-02-29', now), '2024-02-29');
  assert.equal(calendarDate('2026-12-04', now), '2026-12-04');
  assert.throws(() => calendarDate('2026-12-05', now));
  assert.throws(() => calendarDate('1900-02-29', now));
  assert.equal(ledgerNote('🙂'.repeat(255)), '🙂'.repeat(255));
  assert.throws(() => ledgerNote('🙂'.repeat(256)));
  assert.equal(ledgerNote('  '), null);
});

test('monthly history filters cover every day across leap months and year boundaries', () => {
  assert.deepEqual(monthRange('2024-02'), { from: '2024-02-01', to: '2024-02-29' });
  assert.deepEqual(monthRange('1900-02'), { from: '1900-02-01', to: '1900-02-28' });
  assert.deepEqual(monthRange('2026-12'), { from: '2026-12-01', to: '2026-12-31' });
});
