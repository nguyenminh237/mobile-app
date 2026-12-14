import { strict as assert } from 'node:assert';
import { test } from 'node:test';
import { LedgerCreation } from '../src/transactions/ledger-creation';
import { LedgerCreationStore } from '../src/transactions/ledger-creation-store';
import { json, MemoryStore } from './helpers';
import { ledgerSession, transferInput, transferRow, uuid } from './ledger-fixture';

test('voice transfer uses the contract unchanged and a malformed receipt leaves it pending', async () => {
  const memory = new MemoryStore(), store = new LedgerCreationStore(memory, 'test');
  let count = 0;
  const session = await ledgerSession(async request => {
    count++;
    assert.equal(request.path, '/api/v1/transfers');
    assert.equal(request.headers?.['Idempotency-Key'], uuid);
    assert.deepEqual(JSON.parse(request.body!), transferInput);
    return json({ ...transferRow, id: count === 1 ? 1 : transferRow.id,
      destinationWalletId: count === 2 ? transferRow.sourceWalletId : transferRow.destinationWalletId }, 201);
  });
  const ledger = new LedgerCreation(session, store, () => uuid, async () => {});
  await assert.rejects(ledger.createTransfer(transferInput, Symbol()), { kind: 'transport' });
  await assert.rejects(ledger.retry(), { kind: 'transport' });
  assert.equal((await store.read('1'))?.state, 'pending');
  assert.equal(await ledger.retry(), transferRow.id);
  assert.equal(count, 3);
});
