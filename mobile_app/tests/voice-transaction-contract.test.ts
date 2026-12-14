import { strict as assert } from 'node:assert';
import { test } from 'node:test';
import type { Request } from '../src/api/http';
import { LedgerCreation } from '../src/transactions/ledger-creation';
import { LedgerCreationStore } from '../src/transactions/ledger-creation-store';
import { json, MemoryStore } from './helpers';
import { input, ledgerSession, row, uuid } from './ledger-fixture';

for (const type of ['INCOME', 'EXPENSE'] as const) {
  test('confirmed voice ' + type + ' stores and restores the exact command after a mismatched 201', async () => {
    const memory = new MemoryStore(), store = new LedgerCreationStore(memory, 'test');
    const requests: Request[] = [];
    const session = await ledgerSession(async request => {
      requests.push(request);
      return json({ ...row, type, source: requests.length === 1 ? 'MANUAL' : 'VOICE' }, 201);
    }, memory);
    const ledger = new LedgerCreation(session, store, () => uuid, async () => {});
    const first = ledger.createVoiceTransaction({ ...input, type });
    assert.equal(ledger.createVoiceTransaction({ ...input, type }), first);
    await assert.rejects(first, { kind: 'transport' });
    const saved = await store.read('1');
    assert.equal(saved?.state, 'pending');
    assert.deepEqual(JSON.parse(saved!.body), { ...input, type, source: 'VOICE' });
    const restarted = new LedgerCreation(session, new LedgerCreationStore(memory, 'test'), () => { throw new Error('new key'); }, async () => {});
    assert.equal(await restarted.retry(), row.id);
    assert.equal(requests.length, 2);
    assert.deepEqual(requests[1], requests[0]);
    assert.equal(requests[0].headers?.['Idempotency-Key'], uuid);
    assert.equal(await store.read('1'), null);
  });
}
