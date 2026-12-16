import test from 'node:test';
import assert from 'node:assert/strict';
import { calendarDays, shiftMonth } from '../src/components/calendar';
import { listCategories } from '../src/transactions/categories-api';
import { transactionsApi } from '../src/transactions/api';
import { expenseHistoryParams, historyFilters, monthRange } from '../src/transactions/filters';
import { json } from './helpers';
import { ledgerSession, page } from './ledger-fixture';

test('a report category carries the month, wallet and expense filter into history', () => {
  const category = { categoryCode: 'LEGACY', label: 'Khoản cũ' };
  const params = expenseHistoryParams('2024-02', category, '9223372036854775807');
  const result = historyFilters(params, '2026-12-16');
  assert.deepEqual(result, { month: '2024-02', filters: { walletId: '9223372036854775807', categoryCode: 'LEGACY', type: 'EXPENSE' } });
  assert.equal(params.categoryLabel, category.label);
  assert.deepEqual(monthRange(result.month), { from: '2024-02-01', to: '2024-02-29' });
  assert.equal(historyFilters({ allTime: 'true', month: '2024-02' }).month, '');
  assert.equal(historyFilters({ month: '0000-13' }, '2026-12-16').month, '2026-12');
});

test('calendar weeks start Monday and month navigation crosses year boundaries', () => {
  const february = calendarDays('2024-02');
  assert.deepEqual(february.slice(0, 4), [null, null, null, '2024-02-01']);
  assert.equal(february.at(-1), '2024-02-29');
  assert.equal(calendarDays('2025-02').at(-1), '2025-02-28');
  assert.equal(shiftMonth('2025-01', -1), '2024-12');
  assert.equal(shiftMonth('2024-12', 1), '2025-01');
  assert.equal(shiftMonth('0001-01', -1), undefined);
});

test('transaction history encodes typed notes and opts into inactive categories only for filters', async () => {
  const paths: string[] = [];
  const session = await ledgerSession(async request => {
    paths.push(request.path);
    return json(request.operation === 'listTransactions' ? page([]) : { items: [] });
  });
  await transactionsApi(session).listTransactions({ q: 'cà phê %_&', walletId: '2', categoryCode: 'FOOD', size: 1, page: 1 });
  await listCategories(session, undefined, true);
  await listCategories(session, 'EXPENSE');
  assert.deepEqual(paths, [
    '/api/v1/transactions?q=c%C3%A0%20ph%C3%AA%20%25_%26&walletId=2&categoryCode=FOOD&size=1&page=1',
    '/api/v1/categories?includeInactive=true', '/api/v1/categories?type=EXPENSE',
  ]);
});
