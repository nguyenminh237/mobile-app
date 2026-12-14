import test from 'node:test';
import assert from 'node:assert/strict';
import type { Request } from '../src/api/http';
import { LedgerCreation } from '../src/transactions/ledger-creation';
import { LedgerCreationStore } from '../src/transactions/ledger-creation-store';
import { PendingCreationStore } from '../src/wallets/pending-creation-store';
import { apiError, deferred, json, MemoryStore, tokens } from './helpers';
import { input, ledgerSession, row, transferInput, transferRow, uuid } from './ledger-fixture';

test('a manual command and a separate voice intent never adopt a transfer already in flight', async () => {
  const store = new LedgerCreationStore(new MemoryStore(), 'test');
  const response = deferred<Response>();
  let sent = 0;
  const session = await ledgerSession(async () => { sent++; return response.promise; });
  const ledger = new LedgerCreation(session, store, () => uuid, async () => {});
  const voiceIntent = Symbol(), started = ledger.createTransfer(transferInput, voiceIntent);
  assert.equal(ledger.createTransfer(transferInput, voiceIntent), started);
  await assert.rejects(ledger.createTransfer(transferInput), { kind: 'storage' });
  await assert.rejects(ledger.createTransfer(transferInput, Symbol()), { kind: 'storage' });
  await assert.rejects(ledger.createVoiceTransaction(input), { kind: 'storage' });
  response.resolve(json(transferRow, 201));
  assert.equal(await started, transferRow.id);
  assert.equal(sent, 1);
});

for (const kind of ['income', 'expense', 'transfer'] as const) {
  test(kind + ' reserves before storage and replays identical persisted command after lost receipt', async () => {
    const memory = new MemoryStore(), store = new LedgerCreationStore(memory, 'test');
    const calls: Request[] = [];
    const response = kind === 'transfer' ? transferRow : { ...row, type: kind === 'income' ? 'INCOME' : 'EXPENSE' };
    const transport = async (request: Request) => {
      calls.push(request);
      const saved = await store.read('1');
      assert.equal(saved?.body, request.body);
      assert.equal(saved?.key, request.headers?.['Idempotency-Key']);
      if (calls.length === 1) throw new Error('201 lost');
      return json(response, 201);
    };
    const session = await ledgerSession(transport, memory);
    const first = new LedgerCreation(session, store, () => uuid, async () => {});
    function submit(ledger: LedgerCreation) {
      return kind === 'transfer' ? ledger.createTransfer(transferInput) : ledger.createTransaction({ ...input, type: kind === 'income' ? 'INCOME' : 'EXPENSE' });
    }
    const started = submit(first);
    assert.equal(submit(first), started);
    await assert.rejects(started);
    assert.equal(calls.length, 1);
    const restart = await ledgerSession(transport, memory);
    const secondStore = new LedgerCreationStore(memory, 'test');
    const restored = new LedgerCreation(restart, secondStore, () => { throw new Error('No new key'); }, async confirmed => {
      assert.equal((await secondStore.read('1'))?.recordId, confirmed.recordId);
    });
    assert.equal(await restored.retry(), response.id);
    assert.deepEqual(calls[0], calls[1]);
    assert.equal(await store.read('1'), null);
  });
}

test('failed storage write prevents sending; possibly committed malformed receipt remains recoverable', async () => {
  const memory = new MemoryStore(), store = new LedgerCreationStore(memory, 'test');
  let sent = 0;
  const session = await ledgerSession(async () => { sent++; return json({ id: 5 }, 201); }, memory);
  const creation = new LedgerCreation(session, store, () => uuid, async () => {});
  memory.failWrite = true;
  await assert.rejects(creation.createTransaction(input), { kind: 'storage' });
  assert.equal(sent, 0);
  memory.failWrite = false;
  await assert.rejects(creation.createTransaction(input), { kind: 'transport' });
  assert.equal(sent, 1);
  assert.equal((await store.read('1'))?.state, 'pending');
  await assert.rejects(creation.createTransaction(input), { kind: 'storage' });
  assert.equal(sent, 1);
});

test('lost receipt stays isolated by owner, origin and wallet namespace; stale response cannot overwrite', async () => {
  const memory = new MemoryStore(), store = new LedgerCreationStore(memory, 'test');
  const reply = deferred<Response>(), sent = deferred<void>();
  const session = await ledgerSession(async request => {
    if (request.operation === 'logout') return new Response(null, { status: 204 });
    sent.resolve(); return reply.promise;
  }, memory);
  const creation = new LedgerCreation(session, store, () => uuid, async () => { throw new Error('Stale result'); });
  const flight = creation.createTransaction(input);
  await sent.promise;
  await session.logout();
  assert.equal(await store.read('2'), null);
  assert.equal(await new LedgerCreationStore(memory, 'other').read('1'), null);
  assert.equal(await new PendingCreationStore(memory, 'test').read('1'), null);
  reply.resolve(json(row, 201));
  await assert.rejects(flight, { kind: 'stale' });
  assert.equal((await store.read('1'))?.state, 'pending');
  await assert.rejects(store.replace('1', 'older-key', null, () => {}), { kind: 'stale' });
});

test('definite rejection permits a corrected form with a new key; key conflict blocks future POST', async () => {
  const memory = new MemoryStore(), store = new LedgerCreationStore(memory, 'test');
  const keys: string[] = [];
  const session = await ledgerSession(async request => {
    keys.push(request.headers!['Idempotency-Key']);
    return keys.length === 1 ? apiError('INSUFFICIENT_AVAILABLE_BALANCE', 409) : apiError('IDEMPOTENCY_KEY_REUSED', 409);
  }, memory);
  const creation = new LedgerCreation(session, store, () => keys.length ? uuid.slice(0, -1) + '3' : uuid, async () => {});
  await assert.rejects(creation.createTransaction(input), { code: 'INSUFFICIENT_AVAILABLE_BALANCE' });
  assert.equal(await store.read('1'), null);
  await assert.rejects(creation.createTransaction({ ...input, amount: '2' }), { code: 'IDEMPOTENCY_KEY_REUSED' });
  await assert.rejects(creation.retry(), { kind: 'storage' });
  assert.notEqual(keys[0], keys[1]);
  assert.equal(keys.length, 2);
  assert.equal((await store.read('1'))?.state, 'conflict');
});

test('lost refresh response preserves the pending command and only the same owner can replay it', async () => {
  const memory = new MemoryStore(), store = new LedgerCreationStore(memory, 'test'), calls: Request[] = [];
  let expired = true;
  const transport = async (request: Request) => {
    if (request.operation === 'refresh') throw new Error('Rotated token response lost');
    calls.push(request);
    if (expired) return apiError('TOKEN_EXPIRED');
    return json(row, 201);
  };
  let session = await ledgerSession(transport, memory);
  let creation = new LedgerCreation(session, store, () => uuid, async () => {});
  await assert.rejects(creation.createTransaction(input));
  assert.equal(session.state.phase, 'anonymous');
  assert.equal((await store.read('1'))?.state, 'pending');
  session = await ledgerSession(transport, memory, '2');
  creation = new LedgerCreation(session, store, () => uuid, async () => {});
  assert.equal(await creation.retry(), undefined);
  assert.equal(calls.length, 1);
  expired = false;
  session = await ledgerSession(transport, memory);
  creation = new LedgerCreation(session, store, () => uuid, async () => {});
  assert.equal(await creation.retry(), row.id);
  assert.deepEqual(calls[0], calls[1]);
});

test('confirmed-receipt storage failure leaves the original command pending', async () => {
  const memory = new MemoryStore(), store = new LedgerCreationStore(memory, 'test');
  let sent = 0, reads = 0;
  const session = await ledgerSession(async () => {
    if (++sent === 1) memory.failWrite = true;
    return json(row, 201);
  }, memory);
  const creation = new LedgerCreation(session, store, () => uuid, async () => { reads++; });
  await assert.rejects(creation.createTransaction(input), { kind: 'storage' });
  assert.equal((await store.read('1'))?.state, 'pending');
  assert.equal(reads, 0);
  memory.failWrite = false;
  assert.equal(await creation.retry(), row.id);
  assert.equal(reads, 1);
});

test('storage read failure blocks POST, and unknown server failure keeps the same command', async () => {
  class ReadFaultStore extends MemoryStore {
    blocked = false;
    override async getItem(key: string) {
      if (this.blocked) throw new Error('Read blocked');
      return super.getItem(key);
    }
  }
  const memory = new ReadFaultStore(), store = new LedgerCreationStore(memory, 'test');
  const calls: Request[] = [];
  const session = await ledgerSession(async request => {
    calls.push(request);
    return calls.length === 1 ? apiError('UNAVAILABLE', 503) : json(row, 201);
  }, memory);
  const creation = new LedgerCreation(session, store, () => uuid, async () => {});
  memory.blocked = true;
  await assert.rejects(creation.createTransaction(input), { kind: 'storage' });
  assert.equal(calls.length, 0);
  memory.blocked = false;
  await assert.rejects(creation.createTransaction(input), { status: 503 });
  assert.equal(await creation.retry(), row.id);
  assert.deepEqual(calls[0], calls[1]);
});

test('successful token refresh replays the saved command with the new Bearer', async () => {
  const memory = new MemoryStore(), store = new LedgerCreationStore(memory, 'test');
  const calls: { request: Request; token?: string }[] = [];
  const session = await ledgerSession(async (request, token) => {
    if (request.operation === 'refresh') return json(tokens('new', 'rotated'));
    calls.push({ request, token });
    return token === 'access' ? apiError('TOKEN_EXPIRED') : json(row, 201);
  }, memory);
  const creator = new LedgerCreation(session, store, () => uuid, async () => {});
  assert.equal(await creator.createTransaction(input), row.id);
  assert.deepEqual(calls.map(call => call.token), ['access', 'new']);
  assert.deepEqual(calls[0].request, calls[1].request);
  assert.equal(await store.read('1'), null);
});
