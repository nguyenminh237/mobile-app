import test from 'node:test';
import assert from 'node:assert/strict';
import type { Operation } from '../src/api/http';
import { ScopedReads } from '../src/api/scoped-read';
import { LedgerCreation } from '../src/transactions/ledger-creation';
import { LedgerCreationStore } from '../src/transactions/ledger-creation-store';
import { LedgerRefresh } from '../src/transactions/ledger-refresh';
import { availableError, normalizeTransfer } from '../src/transactions/ledger-validation';
import { apiError, deferred, json, MemoryStore, wallet } from './helpers';
import { input, ledgerSession, row, transferInput, transferRow, uuid, page } from './ledger-fixture';

for (const kind of ['transaction', 'voice', 'transfer'] as const) {
  const transfer = kind === 'transfer';
  test(kind + ' saves receipt before reads, retries only missing GET and restores from confirmed', async () => {
    const memory = new MemoryStore(), store = new LedgerCreationStore(memory, 'test');
    const counts: Partial<Record<Operation, number>> = {};
    let fail = true;
    const session = await ledgerSession(async request => {
      counts[request.operation] = (counts[request.operation] ?? 0) + 1;
      if (request.method === 'POST') return json(transfer ? transferRow : { ...row, source: kind === 'voice' ? 'VOICE' : 'MANUAL' }, 201);
      assert.equal((await store.read('1'))?.state, 'confirmed');
      if (request.operation === 'getTransaction') return apiError('RESOURCE_NOT_FOUND', 404);
      if (request.operation === 'listWallets' && fail) return apiError('DOWN', 503);
      if (request.operation === 'listTransfers') return json(page([transferRow]));
      return json({});
    }, memory);
    const refresh = new LedgerRefresh(session), creation = new LedgerCreation(session, store, () => uuid, refresh.forCreation);
    await assert.rejects(transfer ? creation.createTransfer(transferInput)
      : kind === 'voice' ? creation.createVoiceTransaction(input) : creation.createTransaction(input));
    assert.deepEqual(refresh.snapshot().missing, ['Ví']);
    assert.equal(refresh.snapshot().confirmed, true);
    assert.equal(counts.getWallet, transfer ? 2 : 1);
    if (!transfer) assert.equal(refresh.snapshot().values['Chi tiết #' + row.id], null);
    assert.equal(await store.read('1').then(record => record?.recordId), row.id);
    fail = false;
    const original = { ...counts };
    const reconstructed = new LedgerCreation(session, new LedgerCreationStore(memory, 'test'), () => uuid, refresh.forCreation);
    await reconstructed.retry();
    assert.deepEqual(counts, { ...original, listWallets: 2 });
    assert.equal(await store.read('1'), null);
    assert.deepEqual(refresh.snapshot().missing, []);
  });
}

test('voice refresh invalidates the correct report and goal keys and leaves unrelated scopes alone', async () => {
  const store = new LedgerCreationStore(new MemoryStore(), 'test'), scoped = new ScopedReads();
  const session = await ledgerSession(async request => request.method === 'POST' ? json({ ...row, source: 'VOICE' }, 201) : json({}));
  const calls: string[] = [];
  const scope = { origin: 'test', owner: '1', epoch: session.epoch };
  const month = input.occurredOn.slice(0, 7);
  const watch = (kind: string, params: string[], label: string) => scoped.query({ ...scope, kind, params }).watch(async () => { calls.push(label); });
  const watchers = [
    watch('monthly', [month, input.walletId], 'wallet report'), watch('monthly', [month, ''], 'month report'),
    watch('monthly', [month, '2'], 'unrelated report'), watch('monthly', ['2000-01', input.walletId], 'unrelated month'),
    watch('overview', ['2000-01'], 'retained overview'), watch('goal', ['90', input.walletId], 'included goal'),
    watch('goal', ['91', '2'], 'unrelated goal'),
  ];
  try {
    const ledger = new LedgerCreation(session, store, () => uuid, new LedgerRefresh(session, scoped).forCreation);
    assert.equal(await ledger.createVoiceTransaction(input), row.id);
    assert.deepEqual(calls.sort(), ['included goal', 'month report', 'retained overview', 'wallet report']);
  } finally { watchers.forEach(stop => stop()); }
});

test('transfer uses available after allocated savings and rejects same wallet', () => {
  const savings = { ...wallet(), allocated: '80000', available: '120000', balance: '200000' };
  assert.equal(availableError('120000', savings), undefined);
  assert.ok(availableError('120001', savings));
  assert.throws(() => normalizeTransfer({ ...transferInput, destinationWalletId: transferInput.sourceWalletId }));
  assert.ok(availableError('1', undefined));
});

test('new refresh coordinator starts from the durable receipt and never repeats POST', async () => {
  const memory = new MemoryStore(), store = new LedgerCreationStore(memory, 'test');
  const methods: string[] = [];
  let reading = false;
  const session = await ledgerSession(async request => {
    methods.push(request.method);
    if (request.method === 'POST') return json(row, 201);
    return reading ? json({}) : apiError('DOWN', 503);
  }, memory);
  const before = new LedgerCreation(session, store, () => uuid, new LedgerRefresh(session).forCreation);
  await assert.rejects(before.createTransaction(input));
  reading = true;
  methods.length = 0;
  const next = new LedgerCreation(session, new LedgerCreationStore(memory, 'test'), () => uuid, new LedgerRefresh(session).forCreation);
  assert.equal(await next.retry(), row.id);
  assert.ok(methods.length > 0);
  assert.ok(methods.every(method => method === 'GET'));
});

test('late GET results cannot publish into a newer authenticated session', async () => {
  const memory = new MemoryStore();
  const get = deferred<Response>();
  const sent = deferred<void>();
  const session = await ledgerSession(async request => {
    if (request.operation === 'logout') return new Response(null, { status: 204 });
    sent.resolve();
    return get.promise;
  }, memory);
  const refresh = new LedgerRefresh(session);
  const finish = refresh.refresh('old', { kind: 'transaction', walletIds: [row.walletId], months: [] });
  await sent.promise;
  await session.logout();
  get.resolve(json(wallet(row.walletId)));
  await assert.rejects(finish, { kind: 'stale' });
  assert.notEqual(refresh.snapshot().epoch, session.epoch);
  assert.deepEqual(refresh.snapshot().values, {});
});
