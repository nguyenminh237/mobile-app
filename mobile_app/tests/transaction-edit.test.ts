import test from 'node:test';
import assert from 'node:assert/strict';
import type { Request } from '../src/api/http';
import { LedgerRefresh } from '../src/transactions/ledger-refresh';
import { TransactionEdit } from '../src/transactions/edit-transaction';
import { apiError, json, wallet } from './helpers';
import { input, ledgerSession, row } from './ledger-fixture';

for (const remove of [false, true]) {
  test((remove ? 'DELETE' : 'PATCH') + ' stale reads back transaction and balances without resubmitting', async () => {
    const calls: Request[] = [];
    const session = await ledgerSession(async request => {
      calls.push(request);
      if (request.method !== 'GET') return apiError('STALE_RESOURCE', 409);
      return json(request.operation === 'getTransaction' ? { ...row, version: 1 } : wallet(row.walletId));
    });
    const edit = new TransactionEdit(session, new LedgerRefresh(session));
    const outcome = await edit.write(row, remove ? undefined : { ...input, note: null });
    assert.equal(outcome.state, 'review');
    assert.equal(outcome.current?.version, 1);
    assert.deepEqual(calls.slice(0, 3).map(call => call.operation), [remove ? 'deleteTransaction' : 'updateTransaction', 'getTransaction', 'getWallet']);
    assert.equal(calls.filter(call => call.method !== 'GET').length, 1);
    if (remove) assert.match(calls[0].path, /version=0$/);
    else assert.equal(JSON.parse(calls[0].body!).version, 0);
  });
}

test('lost PATCH response only reconciles and stale DELETE returning 404 closes edit', async () => {
  const calls: Request[] = [];
  let gone = false;
  const session = await ledgerSession(async request => {
    calls.push(request);
    if (request.method === 'PATCH') throw new Error('Lost 200');
    if (request.method === 'DELETE') return apiError('STALE_RESOURCE', 409);
    if (request.operation === 'getTransaction') return gone ? apiError('RESOURCE_NOT_FOUND', 404) : json({ ...row, version: 1 });
    return json(wallet(row.walletId));
  });
  const edit = new TransactionEdit(session, new LedgerRefresh(session));
  assert.equal((await edit.write(row, { ...input, note: null })).state, 'review');
  gone = true;
  assert.equal((await edit.write(row)).current, null);
  assert.deepEqual(calls.filter(call => call.method !== 'GET').map(call => call.method), ['PATCH', 'DELETE']);
});

test('confirmed edit refreshes both wallets and both months and retry is GET-only', async () => {
  const calls: Request[] = [];
  const change = { ...input, occurredOn: '2024-03-01', walletId: '7', note: null };
  let fault = true;
  const current = { ...row, ...change, version: 1 };
  const session = await ledgerSession(async request => {
    calls.push(request);
    if (request.method === 'PATCH' || request.operation === 'getTransaction') return json(current);
    if (request.operation === 'getOverview' && request.path.endsWith('2024-03') && fault) return apiError('DOWN', 503);
    return json({});
  });
  const refresh = new LedgerRefresh(session), edit = new TransactionEdit(session, refresh);
  assert.equal((await edit.write(row, change)).state, 'saved');
  assert.deepEqual(refresh.snapshot().missing, ['Tổng quan 2024-03']);
  assert.equal(calls.filter(call => call.operation === 'getWallet').length, 2);
  assert.equal(calls.filter(call => call.operation === 'getOverview').length, 2);
  fault = false;
  await refresh.retry();
  assert.equal(calls.at(-1)?.method, 'GET');
  assert.equal(calls.filter(call => call.method === 'PATCH').length, 1);
});
