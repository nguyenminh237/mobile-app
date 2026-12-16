import assert from 'node:assert/strict';
import test from 'node:test';
import { ClientError } from '../src/api/errors';
import type { Request } from '../src/api/http';
import { closeWallet, walletCloseProblem } from '../src/wallets/close-wallet';
import { apiError, json, wallet } from './helpers';
import { ledgerSession } from './ledger-fixture';

const empty = { ...wallet('9007199254740993'), balance: '0', available: '0', version: 3 };
const closed = { ...empty, closedAt: '2026-12-15T00:00:00Z', version: 4 };

test('close sends the current version and preserves the large wallet ID', async () => {
  const requests: Request[] = [];
  const session = await ledgerSession(async request => {
    requests.push(request);
    return json(closed);
  });
  assert.deepEqual(await closeWallet(session, empty), closed);
  assert.deepEqual(requests, [{
    operation: 'closeWallet', method: 'POST', path: '/api/v1/wallets/9007199254740993/close',
    body: '{"version":3}', expectedStatus: 200,
  }]);
});

test('a balance or allocation blocks the mutation before an API call', async () => {
  const session = await ledgerSession(async () => assert.fail('A blocked close must not send a request.'));
  for (const candidate of [wallet(), { ...empty, kind: 'SAVINGS' as const, allocated: '10' }, closed]) {
    assert.ok(walletCloseProblem(candidate));
    await assert.rejects(closeWallet(session, candidate), ClientError);
  }
});

test('read the closed wallet after a lost response without replaying POST', async () => {
  const requests: string[] = [];
  const session = await ledgerSession(async request => {
    requests.push(request.operation);
    if (request.operation === 'closeWallet') throw new ClientError('transport', 'Lost response');
    return json(closed);
  });
  assert.deepEqual(await closeWallet(session, empty), closed);
  assert.deepEqual(requests, ['closeWallet', 'getWallet']);
});

test('a stale version and still-open wallet require a new confirmation', async () => {
  const requests: string[] = [];
  const session = await ledgerSession(async request => {
    requests.push(request.operation);
    if (request.operation === 'closeWallet') return apiError('STALE_RESOURCE', 409);
    return json({ ...empty, version: 4 });
  });
  await assert.rejects(closeWallet(session, empty), e => e instanceof ClientError && e.code === 'STALE_RESOURCE');
  assert.deepEqual(requests, ['closeWallet', 'getWallet']);
});
