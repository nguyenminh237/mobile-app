import assert from 'node:assert/strict';
import test from 'node:test';
import { getOverview } from '../src/activities/overview-api';
import { overviewView } from '../src/reports/overview-view';
import { json, ledgerSession, month, overview, closed } from './savings-reports-fixture';

test('overview uses one snapshot, includes closed wallets and preserves order, net and exact amounts', async () => {
  let count = 0;
  const session = await ledgerSession(async request => {
    count++;
    assert.equal(request.path, '/api/v1/overview?month=' + month);
    return json(overview);
  });
  const snapshot = await getOverview(session, month);
  const view = overviewView({ ...snapshot, recentTransactions: [...snapshot.recentTransactions, ...snapshot.recentTransactions] });
  assert.equal(count, 1);
  assert.equal(view.totals.balance, '9007199254740999');
  assert.equal(view.wallets[2].id, closed.id);
  assert.equal(view.monthSummary.net, '-9007199254740999');
  assert.deepEqual(view.recentTransactions.map(r => r.id), [...overview.recentTransactions, ...overview.recentTransactions.slice(0, 2)].map(r => r.id));
});
