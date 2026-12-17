import assert from 'node:assert/strict';
import { test } from 'node:test';
import { editAmountInput, formatAmountInput } from '../src/components/amount-edit';
import { entryFields } from '../src/savings/goal-entry-form';
import { goalFields } from '../src/savings/goal-form';
import { ledgerAmount, normalizeTransfer, validateFields } from '../src/transactions/ledger-validation';
import { normalizeWallet } from '../src/wallets/validation';

const caret = (position: number) => ({ start: position, end: position });

test('groups digits as they are typed and keeps the caret next to the edit', () => {
  assert.deepEqual(editAmountInput('150', '1500', caret(3)), { value: '1500', position: 5 });
  assert.deepEqual(editAmountInput('150.000', '1520.000', caret(2)), { value: '1520000', position: 4 });
  assert.deepEqual(editAmountInput('150.000', '17000', { start: 1, end: 4 }), { value: '17000', position: 2 });
  assert.deepEqual(editAmountInput('100.000', '100.0000', caret(5)), { value: '1000000', position: 7 });
});

test('backspace and forward delete skip an inserted dot in the correct direction', () => {
  assert.deepEqual(editAmountInput('12.345', '12345', caret(3), 2), { value: '1345', position: 1 });
  assert.deepEqual(editAmountInput('12.345', '12345', caret(2), 2), { value: '1245', position: 3 });
  assert.deepEqual(editAmountInput('150.000', '150.00', caret(7)), { value: '15000', position: 6 });
  assert.deepEqual(editAmountInput('150.000', '', { start: 0, end: 7 }), { value: '', position: 0 });
});

test('pastes whole VND amounts without converting malformed strings into different values', () => {
  for (const text of ['150000', '150.000 đ', '150 000 VND', '150\u202f000 ₫']) {
    assert.deepEqual(editAmountInput('12.000', text, { start: 0, end: 6 }), { value: '150000', position: 7 });
  }
  for (const text of ['-50.000', '1.5', '12,50', '1,000', '1e5', '5k', 'đ', '  ']) {
    assert.ok(editAmountInput('', text, caret(0)).error, text);
    assert.ok(editAmountInput('12.000', text, { start: 0, end: 6 }).error, text);
  }
});

test('preserves the ledger amount limits and zero validation', () => {
  const maximum = editAmountInput('', '999.999.999.999.999 đ', caret(0));
  assert.deepEqual(maximum, { value: '999999999999999', position: 19 });
  assert.equal(formatAmountInput('999999999999999'), '999.999.999.999.999');
  assert.ok(editAmountInput('999.999.999.999.999', '999.999.999.999.9999', caret(19)).error);
  assert.deepEqual(editAmountInput('', '0', caret(0)), { value: '0', position: 1 });
  assert.ok(validateFields({ amount: '0', occurredOn: '2026-01-01', note: '' }).amount);
});

test('an existing amount above the write limit can be shortened one digit at a time', () => {
  const display = '9.223.372.036.854.775.807';
  assert.deepEqual(editAmountInput(display, display.slice(0, -1), caret(display.length)),
    { value: '922337203685477580', position: 23 });
  assert.ok(editAmountInput(display, display + '0', caret(display.length)).error);
});

test('the shared field preserves zero for opening balances and passes exact positive VND through the form validators', () => {
  const zero = editAmountInput('', '0 đ', caret(0)).value;
  assert.ok(zero);
  assert.equal(zero, '0');
  assert.equal(normalizeWallet({ name: 'Tiền mặt', kind: 'REGULAR', openingBalance: zero }).openingBalance, '0');
  assert.throws(() => ledgerAmount(zero));
  assert.ok(entryFields({ type: 'ALLOCATE', amount: zero, note: '' }).errors.amount);

  const amount = editAmountInput('', '999.999.999.999.999 VND', caret(0)).value;
  assert.ok(amount);
  assert.equal(amount, '999999999999999');
  assert.equal(ledgerAmount(amount), amount);
  assert.equal(normalizeTransfer({ amount, sourceWalletId: '1', destinationWalletId: '2', occurredOn: '2026-01-01' }).amount, amount);
  assert.equal(entryFields({ type: 'RELEASE', amount, note: '' }).value?.amount, amount);
  assert.equal(goalFields({ name: 'Du lịch', targetAmount: amount, deadline: '2027-01-01' }, new Date('2026-12-01')).value?.targetAmount, amount);
});
