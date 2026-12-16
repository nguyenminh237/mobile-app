import assert from 'node:assert/strict';
import test from 'node:test';
import { getOverview } from '../src/activities/overview-api';
import { overviewView } from '../src/reports/overview-view';
import { walletFilterId, walletFilterOptions } from '../src/wallets/wallet-choices';
import { json, ledgerSession, month, overview, closed, regular, saving } from './savings-reports-fixture';

test('overview hides closed wallets and their labels, using one snapshot and preserving history and totals', async () => {
  let count = 0;
  const session = await ledgerSession(async request => {
    count++;
    assert.equal(request.path, '/api/v1/overview?month=' + month);
    return json(overview);
  });
  const snapshot = await getOverview(session, month);
  const recent = [...snapshot.recentTransactions, ...snapshot.recentTransactions];
  recent[0] = { ...recent[0], walletId: closed.id, walletName: closed.name };
  recent[1] = { ...recent[1], walletId: regular.id, walletName: regular.name };
  const view = overviewView({ ...snapshot, recentTransactions: recent });
  assert.equal(count, 1);
  assert.equal(view.totals.balance, '9007199254740999');
  assert.deepEqual(view.wallets.map(wallet => wallet.id), [regular.id, saving.id]);
  assert.equal(view.recentTransactions[0].walletName, undefined);
  assert.equal(view.recentTransactions[1].walletName, regular.name);
  assert.equal(recent[0].walletName, closed.name);
  assert.equal(view.monthSummary.net, '-9007199254740999');
  assert.deepEqual(view.recentTransactions.map(r => r.id), [...overview.recentTransactions, ...overview.recentTransactions.slice(0, 2)].map(r => r.id));
});

test('wallet selectors hide closed choices and clear a selected ID once the active list arrives', () => {
  assert.deepEqual(walletFilterOptions(overview.wallets), [
    { value: '', label: 'Tất cả ví' },
    { value: regular.id, label: regular.name },
    { value: saving.id, label: saving.name },
  ]);
  assert.equal(walletFilterId(undefined, closed.id), closed.id);
  assert.equal(walletFilterId(overview.wallets, closed.id), undefined);
  assert.equal(walletFilterId([regular, saving], closed.id), undefined);
  assert.equal(walletFilterId(overview.wallets, saving.id), saving.id);
  assert.equal(walletFilterId(overview.wallets, closed.id, true), closed.id);
  assert.ok(walletFilterOptions(overview.wallets, true).some(option => option.value === closed.id && option.label.endsWith('(đã đóng)')));
});
