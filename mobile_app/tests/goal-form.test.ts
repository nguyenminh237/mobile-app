import assert from 'node:assert/strict';
import test from 'node:test';
import { goalFields, goalWallets, walletFromReceipt, WalletReturn } from '../src/savings/goal-form';
import { goal, regular, closed, saving } from './savings-reports-fixture';

test('goal fields enforce Unicode lengths, exact VND and Vietnam midnight', () => {
  const now = new Date('2026-12-04T17:00:00Z');
  const input = { name: 'ế'.repeat(100), targetAmount: '999999999999999', deadline: '2026-12-05' };
  assert.ok(goalFields(input, now).value);
  assert.ok(goalFields({ ...input, deadline: '2100-12-31' }, now).value);
  assert.ok(goalFields({ ...input, deadline: '2101-01-01', name: input.name + 'ứ', targetAmount: '1000000000000000' }, now).errors.deadline);
  assert.deepEqual(Object.keys(goalFields({ ...input, deadline: '2026-12-04', name: input.name + 'ứ', targetAmount: '1000000000000000' }, now).errors),
    ['name', 'targetAmount', 'deadline']);
  assert.ok(goalFields({ ...input, deadline: '2100-02-29' }, now).errors.deadline);
});

test('wallet return is one-shot, scope-bound and validated against fresh active wallets', () => {
  assert.deepEqual(goalWallets([regular, closed, saving]).map(w => w.id), [goal.walletId]);
  const handoff = new WalletReturn();
  handoff.begin('draft', 1);
  assert.equal(handoff.take('draft', 1), undefined);
  handoff.complete('draft', 1, saving.id);
  assert.equal(handoff.take('draft', 1), undefined);
  handoff.begin('draft', 1);
  handoff.complete('draft', 2, saving.id);
  assert.equal(handoff.take('draft', 2), undefined);
  handoff.complete('draft', 1, saving.id);
  assert.equal(walletFromReceipt(handoff.take('draft', 1), [regular, saving]), saving.id);
  assert.equal(handoff.take('draft', 1), undefined);
  assert.equal(walletFromReceipt(saving.id, [{ ...saving, closedAt: closed.closedAt }]), undefined);
  assert.equal(walletFromReceipt(regular.id, [regular]), undefined);
});
