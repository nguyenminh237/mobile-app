import assert from 'node:assert/strict';
import test from 'node:test';
import { PagedList } from '../src/activities/paged-list';
import type { GoalEntry } from '../src/api/contracts';
import { goalActions } from '../src/savings/goal-entry-form';
import { closed, deferred, entry, goal, page, saving } from './savings-reports-fixture';

test('history keeps 20 lines through page-two failure, dedupes and ignores prior generation', async () => {
  const list = new PagedList<GoalEntry>(row => row.id, () => true);
  const rows = Array.from({ length: 21 }, (_, index) => ({ ...entry, id: (9007199254741100n - BigInt(index)).toString() }));
  await list.load(async () => ({ ...page(rows.slice(0, 20), 0, 2), totalElements: '21' }));
  await list.load(async () => { throw Error('network'); });
  assert.deepEqual(list.snapshot().items, rows.slice(0, 20));
  assert.equal(list.snapshot().next, 1);
  await list.load(async index => ({ ...page(rows.slice(19), index, 2), totalElements: '21' }));
  assert.deepEqual(list.snapshot().items, rows);
  assert.equal(list.snapshot().totalElements, '21');
  list.invalidate();
  const held = deferred<ReturnType<typeof page<GoalEntry>>>();
  const old = list.load(() => held.promise);
  list.invalidate();
  await list.load(async () => page([entry]));
  held.resolve(page(rows.slice(0, 20)));
  await old;
  assert.deepEqual(list.snapshot().items, [entry]);
});

test('archive on a closed wallet is allowed only with zero allocation; archived history remains readable', () => {
  const inClosed = { ...goal, walletId: closed.id };
  assert.deepEqual(goalActions(inClosed, closed), { edit: false, allocate: false, release: false, archive: true, restore: false });
  assert.equal(goalActions({ ...inClosed, archivedAt: closed.closedAt }, closed).restore, false);
  assert.equal(goalActions({ ...goal, archivedAt: closed.closedAt }, saving).restore, true);
  assert.equal(goalActions({ ...goal, currentAmount: '1' }, saving).archive, false);
});
