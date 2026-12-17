import test from 'node:test';
import assert from 'node:assert/strict';
import { budgetsApi } from '../src/budgets/api';
import { recurringApi } from '../src/recurring/api';
import type { QueryKey } from '../src/api/scoped-read';
import type { Request } from '../src/api/http';
import { refreshesQuery, transactionRefreshScope } from '../src/transactions/ledger-refresh';
import { ledgerSession, row, uuid } from './ledger-fixture';
import { json } from './helpers';

test('budget update and recurring confirmation use their month, category and occurrence routes', async () => {
  const calls: Request[] = [];
  const session = await ledgerSession(async request => {
    calls.push(request);
    if (request.operation === 'createRecurringExpense') return json({ id: '9' }, 201);
    if (request.operation === 'confirmRecurringExpense') return json({ transactionId: '7', walletId: '2', occurredOn: '2026-02-28' });
    return new Response(null, { status: 204 });
  });
  await budgetsApi(session).put('2026-02', 'FOOD', { limit: '2000000' });
  await recurringApi(session).create({ name: 'Internet', walletId: '2', categoryCode: 'BILLS', amount: '50000', firstDueOn: '2026-02-28' }, uuid);
  await recurringApi(session).confirm('9', '2026-02-28', { type: 'EXPENSE', source: 'MANUAL', walletId: '2',
    amount: '55000', occurredOn: '2026-02-28', categoryCode: 'BILLS' });
  assert.deepEqual(calls.map(({ method, path }) => [method, path]), [
    ['PUT', '/api/v1/budgets/2026-02/FOOD'], ['POST', '/api/v1/recurring-expenses'],
    ['POST', '/api/v1/recurring-expenses/9/occurrences/2026-02-28/confirm'],
  ]);
  assert.equal(calls[1].headers?.['Idempotency-Key'], uuid);
  assert.equal(JSON.parse(calls[2].body!).amount, '55000');
});

test('moving an expense refreshes budgets in both months', () => {
  const scope = transactionRefreshScope({ ...row, occurredOn: '2026-01-31' }, { ...row, occurredOn: '2026-02-01' });
  const key = (month: string): QueryKey => ({ origin: 'test', owner: '1', epoch: 1, kind: 'budgets', params: [month] });
  assert.equal(refreshesQuery(scope, key('2026-01')), true);
  assert.equal(refreshesQuery(scope, key('2026-02')), true);
  assert.equal(refreshesQuery(scope, key('2026-03')), false);
});
