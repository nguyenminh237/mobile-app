import assert from 'node:assert/strict';
import test from 'node:test';
import type { Request } from '../src/api/http';
import { SavingsWriteStore } from '../src/savings/savings-write-store';
import { SavingsCreation } from '../src/savings/create-savings-record';
import { GoalChange } from '../src/savings/change-goal';
import { apiError, deferred, goal, json, ledgerSession, MemoryStore, origin, otherOrigin, saving, tokens, uuid } from './savings-reports-fixture';

const input = { walletId: goal.walletId, name: goal.name, targetAmount: goal.targetAmount, deadline: goal.deadline };

for (const fault of ['before', 'drop', 'refresh'] as const) {
  test('create goal recovers one operation after ' + fault, async () => {
    const storage = new MemoryStore(), saved = new SavingsWriteStore(storage, origin);
    let committed = false, refreshed = false, writes = 0;
    const requests: Request[] = [];
    const gate = deferred<void>();
    const session = await ledgerSession(async request => {
      if (request.operation === 'refresh') { refreshed = true; return json(tokens('new')); }
      requests.push(request);
      if (requests.length === 1) {
        await gate.promise;
        if (fault === 'refresh') return apiError('TOKEN_EXPIRED');
        if (fault === 'drop') { committed = true; writes++; }
        throw Error('lost response');
      }
      if (!committed) writes++;
      committed = true;
      return json(goal, 201);
    });
    const synchronize = async () => {};
    const creation = new SavingsCreation(session, saved, () => uuid, synchronize);
    const one = creation.createGoal(input), two = creation.createGoal(input);
    assert.equal(one, two);
    gate.resolve();
    if (fault === 'refresh') {
      assert.equal((await one)?.goalId, goal.id);
      assert.equal(refreshed, true);
    } else {
      await assert.rejects(one);
      assert.equal(await new SavingsWriteStore(storage, otherOrigin).read('1'), null);
      assert.equal(await saved.read('2'), null);
      assert.equal((await new SavingsCreation(session, saved, () => uuid, synchronize).retry())?.goalId, goal.id);
    }
    assert.deepEqual(requests[0], requests[1]);
    assert.equal(writes, 1);
  });
}

test('key conflict is preserved and confirmed receipts retry only missing data', async () => {
  const storage = new MemoryStore(), saved = new SavingsWriteStore(storage, origin);
  let posts = 0, reads = 0;
  const session = await ledgerSession(async request => {
    if (request.operation === 'createGoal') return ++posts === 1 ? json(goal, 201) : apiError('IDEMPOTENCY_KEY_REUSED', 409);
    if (++reads === 1) throw Error('missing GET');
    return json(goal);
  });
  const creation = new SavingsCreation(session, saved, () => uuid, async () => {
    await session.request({ operation: 'getGoal', method: 'GET', path: '/api/v1/goals/' + goal.id });
  });
  await assert.rejects(creation.createGoal(input));
  assert.equal((await saved.read('1'))?.receipt?.goalId, goal.id);
  await creation.retry();
  assert.equal(posts, 1);
  assert.equal(reads, 2);
  await assert.rejects(creation.createGoal(input));
  assert.equal((await saved.read('1'))?.state, 'conflict');
  await assert.rejects(creation.retry());
  assert.equal(posts, 2);
});

for (const committed of [true, false]) {
  test('metadata write reconciles after ' + (committed ? 'lost PATCH' : 'stale version') + ' and retries reads separately', async () => {
    const desired = { type: 'update', name: 'Tên mới', targetAmount: '90000', deadline: goal.deadline } as const;
    let patches = 0, goalReads = 0, walletReads = 0;
    const current = { ...goal, ...(committed ? { name: desired.name, targetAmount: desired.targetAmount } : {}), version: 1 };
    const session = await ledgerSession(async request => {
      if (request.operation === 'updateGoal') {
        patches++;
        if (committed) throw Error('response lost');
        return apiError('STALE_RESOURCE', 409);
      }
      if (request.operation === 'getGoal') { goalReads++; return json(current); }
      if (++walletReads === 1) throw Error('wallet read lost');
      return json(saving);
    });
    const change = new GoalChange(session, async () => {});
    const first = await change.write(goal, saving, desired);
    assert.equal(first.state, 'reconciling');
    assert.ok(first.state === 'reconciling');
    const outcome = await change.reconcile(first.intent);
    assert.equal(outcome.state, committed ? 'saved' : 'review');
    assert.equal(patches, 1);
    assert.equal(goalReads, 1);
    assert.equal(walletReads, 2);
  });
}
