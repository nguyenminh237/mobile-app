import assert from 'node:assert/strict';
import test from 'node:test';
import { GoalChange } from '../src/savings/change-goal';
import { SavingsCreation } from '../src/savings/create-savings-record';
import { SavingsWriteStore } from '../src/savings/savings-write-store';
import { entryFields, entryPreview } from '../src/savings/goal-entry-form';
import { apiError, entry, goal, json, ledgerSession, MemoryStore, origin, saving, uuid } from './savings-reports-fixture';

for (const type of ['ALLOCATE', 'RELEASE'] as const) {
  test(type + ' restores the same receipt after a committed POST and an interrupted GET', async () => {
    const storage = new SavingsWriteStore(new MemoryStore(), origin);
    const requests: unknown[] = [];
    let count = 0, reads = 0;
    const session = await ledgerSession(async request => {
      requests.push(request);
      if (count++ === 0) throw Error('committed 201 lost');
      return json({ ...entry, type }, 201);
    });
    const sync = async () => { if (++reads === 1) throw Error('GET unavailable'); };
    const first = new SavingsCreation(session, storage, () => uuid, sync);
    const sent = first.createEntry(goal.id, { type, amount: entry.amount, note: entry.note });
    assert.equal(first.createEntry(goal.id, { type, amount: entry.amount }), sent);
    await assert.rejects(sent);
    const reopened = new SavingsCreation(session, storage, () => uuid, sync);
    await assert.rejects(reopened.retry());
    assert.equal((await storage.read('1'))?.receipt?.entryId, entry.id);
    assert.equal((await reopened.retry())?.entryId, entry.id);
    assert.deepEqual(requests[0], requests[1]);
    assert.equal(count, 2);
    assert.equal(reads, 2);
  });
}

for (const type of ['archive', 'restore'] as const) {
  test(type + ' distinguishes stale version and lost response without reposting', async () => {
    const archived = { ...goal, archivedAt: '2026-12-05T00:00:00Z' };
    const input = type === 'archive' ? goal : archived;
    let post = 0, reads = 0;
    const session = await ledgerSession(async request => {
      if (request.method === 'POST') {
        if (++post === 1) return apiError('STALE_RESOURCE', 409);
        throw Error('response dropped after commit');
      }
      if (request.operation === 'getWallet') return json(saving);
      reads++;
      return json({ ...(post === 1 ? input : type === 'archive' ? archived : goal), version: post });
    });
    const change = new GoalChange(session, async () => {});
    const review = await change.write(input, saving, { type });
    assert.equal(review.state, 'review');
    assert.equal(post, 1);
    assert.ok(review.state === 'review');
    assert.equal((await change.write(review.current, review.wallet, { type })).state, 'saved');
    assert.equal(post, 2);
    assert.equal(reads, 2);
  });
}

test('entry form respects the source wallet and validates exact amount, note and release cap', () => {
  const input = { type: 'ALLOCATE', amount: '30000' } as const;
  assert.equal(entryPreview(goal, saving, input)?.available, '70000');
  assert.equal(entryPreview(goal, { ...saving, available: '29999' }, input), undefined);
  assert.equal(entryPreview({ ...goal, currentAmount: '29999' }, saving, { ...input, type: 'RELEASE' }), undefined);
  assert.ok(entryFields({ ...input, amount: '1.25', note: 'a'.repeat(256) }).errors.note);
  assert.ok(entryFields({ ...input, amount: '0' }).errors.amount);
});
