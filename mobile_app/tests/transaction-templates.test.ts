import assert from 'node:assert/strict';
import { test } from 'node:test';
import { stale } from '../src/api/errors';
import type { Session } from '../src/auth/session';
import { TransactionTemplateStore } from '../src/transactions/transaction-template-store';
import { MemoryStore, user } from './helpers';

const expense = { type: 'EXPENSE', walletId: '9', categoryCode: 'FOOD', amount: '035000', note: '  Cơm trưa  ' } as const;
const income = { type: 'INCOME', walletId: '10', categoryCode: 'SALARY', amount: '1500000', note: null } as const;

function signedIn(id = '1') {
  return {
    epoch: 1,
    state: { phase: 'ready', user: user(id) } as Session['state'],
    assert(epoch: number) { if (epoch !== this.epoch) throw stale(); },
  };
}

test('templates persist across store instances and drop the original date and source', async () => {
  const storage = new MemoryStore();
  const store = new TransactionTemplateStore(storage, 'test', signedIn());
  const existingTransaction = { ...expense, id: '782', occurredOn: '2026-12-01', source: 'VOICE' };
  await store.save(existingTransaction);
  await store.save(income);

  const reopened = new TransactionTemplateStore(storage, 'test', signedIn());
  assert.deepEqual(await reopened.list(), [
    { id: '2', ...income },
    { id: '1', ...expense, amount: '35000', note: 'Cơm trưa' },
  ]);
});

test('concurrent saves preserve distinct templates and skip identical ones', async () => {
  const store = new TransactionTemplateStore(new MemoryStore(), 'test', signedIn());
  await Promise.all([store.save(expense), store.save(income), store.save({ ...expense, amount: '35000', note: 'Cơm trưa' })]);
  assert.deepEqual((await store.list()).map(row => row.type), ['INCOME', 'EXPENSE']);
});

test('templates are scoped by account and API environment, and queued work stops on session change', async () => {
  const storage = new MemoryStore();
  const session = signedIn();
  const store = new TransactionTemplateStore(storage, 'test', session);
  await store.save(expense);
  const queued = store.save(income);
  session.epoch++;
  session.state = { phase: 'ready', user: user('2') };

  await assert.rejects(queued, { kind: 'stale' });
  assert.deepEqual(await store.list(), []);
  assert.deepEqual(await new TransactionTemplateStore(storage, 'other', signedIn()).list(), []);
  assert.deepEqual((await new TransactionTemplateStore(storage, 'test', signedIn()).list()).map(row => row.type), ['EXPENSE']);
});

test('a failed template write can be retried without losing earlier templates', async () => {
  const storage = new MemoryStore();
  const store = new TransactionTemplateStore(storage, 'test', signedIn());
  await store.save(expense);
  storage.failWrite = true;
  await assert.rejects(store.save(income), { kind: 'storage' });
  storage.failWrite = false;
  await store.save(income);
  assert.deepEqual((await store.list()).map(row => row.type), ['INCOME', 'EXPENSE']);
});

test('deleting a saved template persists and leaves later templates available', async () => {
  const storage = new MemoryStore();
  const store = new TransactionTemplateStore(storage, 'test', signedIn());
  await store.save(expense);
  await store.save(income);
  await store.remove('1');

  const reopened = new TransactionTemplateStore(storage, 'test', signedIn());
  assert.deepEqual(await reopened.list(), [{ id: '2', ...income }]);
  await reopened.save(expense);
  await reopened.remove('1');
  assert.deepEqual((await reopened.list()).map(row => row.id), ['3', '2']);
});

test('deleting the last template leaves an empty list and allows another save', async () => {
  const store = new TransactionTemplateStore(new MemoryStore(), 'test', signedIn());
  await store.save(expense);
  await store.remove('1');
  assert.deepEqual(await store.list(), []);
  await store.save(income);
  assert.deepEqual(await store.list(), [{ id: '2', ...income }]);
});

test('deletion is scoped to the current account and a failed attempt can be retried', async () => {
  const storage = new MemoryStore();
  const owner = new TransactionTemplateStore(storage, 'test', signedIn());
  const other = new TransactionTemplateStore(storage, 'test', signedIn('2'));
  await owner.save(expense);
  await other.save(income);
  storage.failWrite = true;
  await assert.rejects(owner.remove('1'), { kind: 'storage' });
  assert.equal((await owner.list()).length, 1);
  storage.failWrite = false;
  await owner.remove('1');
  assert.deepEqual(await owner.list(), []);
  assert.deepEqual(await other.list(), [{ id: '1', ...income }]);
});
