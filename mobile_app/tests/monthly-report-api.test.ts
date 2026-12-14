import assert from 'node:assert/strict';
import test from 'node:test';
import { getMonthlyReport } from '../src/reports/monthly-api';
import { monthlyView } from '../src/reports/monthly-view';
import { closed, json, ledgerSession, month, report } from './savings-reports-fixture';

test('monthly adapter omits all-wallet scope and preserves signed, historic and rounded data', async () => {
  const paths: string[] = [];
  const session = await ledgerSession(async request => { paths.push(request.path); return json(report); });
  const all = monthlyView(await getMonthlyReport(session, month));
  await getMonthlyReport(session, month, closed.id);
  assert.deepEqual(paths, [
    '/api/v1/reports/monthly?month=' + month, '/api/v1/reports/monthly?month=' + month + '&walletId=' + closed.id,
  ]);
  assert.equal(all.totals.net, report.net);
  assert.equal(all.categories[0].label, 'Ăn uống (cũ)');
  assert.equal(all.categories[0].percentage, 33.33);
  assert.equal(monthlyView({ ...report, income: '1', expense: '0', net: '1', expenseByCategory: [] }).empty, false);
  assert.equal(monthlyView({ ...report, income: '0', expense: '0', net: '0', expenseByCategory: [] }).empty, true);
});
