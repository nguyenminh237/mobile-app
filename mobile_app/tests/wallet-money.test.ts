import { test } from 'node:test';
import assert from 'node:assert/strict';
import { normalizeWallet } from '../src/wallets/validation';
import { formatVnd, totalBalance } from '../src/wallets/money';

test('wallet input accepts zero and normalizes leading zeroes, rejects malformed money', () => {
  assert.deepEqual(normalizeWallet({ name: ' Tiền mặt ', kind: 'REGULAR', openingBalance: '000' }), { name: 'Tiền mặt', kind: 'REGULAR', openingBalance: '0' });
  for (const amount of ['-1', '1.5', '1,000', '1a', '', '1000000000000000']) {
    assert.throws(() => normalizeWallet({ name: 'A', kind: 'SAVINGS', openingBalance: amount }));
  }
});
test('balances sum exactly above Number safe integer and allocation is not added twice', () => {
  assert.equal(totalBalance([{ balance: '9007199254740993' }, { balance: '200000' }]), '9007199254940993');
  assert.equal(formatVnd('300000'), '300.000 VND');
  assert.equal(formatVnd('0'), '0 VND');
});
