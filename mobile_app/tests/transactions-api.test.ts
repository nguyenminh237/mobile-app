import test from 'node:test';
import assert from 'node:assert/strict';
import type { Request } from '../src/api/http';
import { transactionsApi } from '../src/transactions/api';
import { listCategories } from '../src/transactions/categories-api';
import { getOverview } from '../src/activities/overview-api';
import { walletsApi } from '../src/wallets/api';
import { transactionPath } from '../src/transactions/ledger-creation-store';
import { apiError, json } from './helpers';
import { input, row, page, ledgerSession, uuid } from './ledger-fixture';

test('transaction, category, wallet and overview operations honor contract request shapes', async () => {
  const calls: Request[] = [];
  const session = await ledgerSession(async (request, token) => {
    assert.equal(token, 'access');
    calls.push(request);
    return request.operation === 'createTransaction' ? json(row, 201)
      : request.operation === 'getTransaction' ? json(row) : json(page([row]));
  });
  const api = transactionsApi(session), body = JSON.stringify({ ...input, source: 'MANUAL' });
  assert.equal((await api.createTransaction({ schemaVersion: 1, environment: 'test', ownerId: '1', key: uuid, method: 'POST',
    path: transactionPath, body, state: 'pending' })).id, row.id);
  assert.equal((await api.getTransaction(row.id)).note, row.note);
  await api.listTransactions({ walletId: input.walletId, type: 'EXPENSE', categoryCode: 'FOOD', from: input.occurredOn, page: 0, size: 20 });
  await api.listTransactions({ to: input.occurredOn });
  await listCategories(session, 'INCOME');
  await walletsApi(session).getWallet(input.walletId);
  await walletsApi(session).listWallets(true);
  await getOverview(session, '2024-02');
  assert.deepEqual(calls.map(call => [call.method, call.path, call.expectedStatus]), [
    ['POST', transactionPath, 201], ['GET', transactionPath + '/' + row.id, 200],
    ['GET', transactionPath + '?walletId=' + input.walletId + '&type=EXPENSE&categoryCode=FOOD&from=2024-02-29&page=0&size=20', 200],
    ['GET', transactionPath + '?to=2024-02-29', 200], ['GET', '/api/v1/categories?type=INCOME', 200],
    ['GET', '/api/v1/wallets/' + input.walletId, 200], ['GET', '/api/v1/wallets?includeClosed=true', 200],
    ['GET', '/api/v1/overview?month=2024-02', 200],
  ]);
  assert.equal(calls[0].headers?.['Idempotency-Key'], uuid);
  assert.equal(calls[0].body, body);
});

test('PATCH sends a complete payload and DELETE sends version only; both preserve API errors', async () => {
  const calls: Request[] = [];
  const answers = [json({ ...row, note: null, version: 1 }), new Response(null, { status: 204 }),
    apiError('STALE_RESOURCE', 409), apiError('RESOURCE_NOT_FOUND', 404), apiError('INSUFFICIENT_AVAILABLE_BALANCE', 409)];
  const session = await ledgerSession(async request => { calls.push(request); return answers.shift()!; });
  const api = transactionsApi(session), changes = { ...input, note: null };
  assert.equal((await api.updateTransaction(row, changes)).note, null);
  assert.equal(await api.deleteTransaction({ ...row, version: 1 }), undefined);
  assert.deepEqual(JSON.parse(calls[0].body!), { ...changes, version: 0 });
  assert.equal(calls[0].method, 'PATCH');
  assert.equal(calls[1].method, 'DELETE');
  assert.equal(calls[1].body, undefined);
  assert.equal(calls[1].path, transactionPath + '/' + row.id + '?version=1');
  await assert.rejects(api.updateTransaction(row, changes), { code: 'STALE_RESOURCE' });
  await assert.rejects(api.deleteTransaction(row), { code: 'RESOURCE_NOT_FOUND' });
  await assert.rejects(api.updateTransaction(row, changes), { code: 'INSUFFICIENT_AVAILABLE_BALANCE' });
});
