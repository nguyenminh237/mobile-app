import test from 'node:test';
import assert from 'node:assert/strict';
import type { Request } from '../src/api/http';
import { listActivities, activityKey } from '../src/activities/api';
import { transfersApi } from '../src/transfers/api';
import { transferPath } from '../src/transactions/ledger-creation-store';
import { json } from './helpers';
import { row, page, ledgerSession, transferInput, transferRow, uuid } from './ledger-fixture';

test('transfer and activities adapters preserve filtering, IDs, kinds and pagination', async () => {
  const calls: Request[] = [];
  const activity = page([{ kind: 'EXPENSE', record: row }, { kind: 'TRANSFER', record: transferRow }], 1, 2);
  const session = await ledgerSession(async (request, token) => {
    assert.equal(token, 'access');
    calls.push(request);
    if (request.operation === 'createTransfer') return json(transferRow, 201);
    return json(request.operation === 'listActivities' ? activity : page([transferRow]));
  });
  const api = transfersApi(session), body = JSON.stringify(transferInput);
  assert.equal((await api.createTransfer({ path: transferPath, body, key: uuid, method: 'POST', schemaVersion: 1,
    ownerId: '1', environment: 'test', state: 'pending' })).id, transferRow.id);
  for (const walletId of [transferRow.sourceWalletId, transferRow.destinationWalletId]) {
    assert.equal((await api.listTransfers({ walletId })).items[0].id, transferRow.id);
  }
  const result = await listActivities(session, { walletId: '1', kind: 'TRANSFER', from: '2024-02-29', page: 1, size: 20 });
  assert.deepEqual(result, activity);
  assert.deepEqual(result.items.map(activityKey), ['EXPENSE:' + row.id, 'TRANSFER:' + row.id]);
  assert.deepEqual(calls.map(call => [call.path, call.method, call.expectedStatus]), [
    [transferPath, 'POST', 201], [transferPath + '?walletId=' + transferRow.sourceWalletId, 'GET', 200],
    [transferPath + '?walletId=1', 'GET', 200], ['/api/v1/activities?walletId=1&kind=TRANSFER&from=2024-02-29&page=1&size=20', 'GET', 200],
  ]);
  assert.equal(calls[0].headers?.['Idempotency-Key'], uuid);
  assert.equal(calls[0].body, body);
});
