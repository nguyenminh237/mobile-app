import test from 'node:test';
import assert from 'node:assert/strict';
import type { ActivityResponse } from '../src/api/contracts';
import { PagedList } from '../src/activities/paged-list';
import { activityKey } from '../src/activities/api';
import { normalizeFilters } from '../src/transactions/filters';
import { deferred } from './helpers';
import { page, row, transferRow } from './ledger-fixture';

test('20+1 locations preserve server order and typed same-ID rows; page error retries page 1', async () => {
  const list = new PagedList<ActivityResponse>(activityKey, () => true);
  const initial: ActivityResponse[] = Array.from({ length: 19 }, (_, i) => ({ kind: 'EXPENSE', record: { ...row, id: String(100 - i) } }));
  initial.push({ kind: 'EXPENSE', record: row });
  const final: ActivityResponse = { kind: 'TRANSFER', record: transferRow };
  const seen: number[] = [];
  const read = async (n: number) => {
    seen.push(n);
    if (seen.length === 2) throw new Error('Offline');
    return page(n ? [final] : initial, n, 2);
  };
  await list.load(read); await list.load(read);
  assert.equal(list.snapshot().items.length, 20);
  assert.ok(list.snapshot().error);
  await list.load(read);
  assert.deepEqual(seen, [0, 1, 1]);
  assert.deepEqual(list.snapshot().items, [...initial, final]);
});

test('old page is ignored after filter, write or session transition', async () => {
  let valid = true;
  const list = new PagedList<string>(x => x, () => valid);
  const pending = deferred<ReturnType<typeof page<string>>>();
  const read = list.load(() => pending.promise);
  list.invalidate(true);
  await list.load(async () => page(['new']));
  pending.resolve(page(['old']));
  await read;
  assert.deepEqual(list.snapshot().items, ['new']);
  const second = deferred<ReturnType<typeof page<string>>>();
  list.invalidate();
  const late = list.load(() => second.promise);
  valid = false;
  second.resolve(page(['old session']));
  await late;
  assert.deepEqual(list.snapshot().items, []);
});

test('filters preserve inclusive calendar bounds and empty fields; backwards ranges fail', () => {
  assert.deepEqual(normalizeFilters({ walletId: row.walletId, from: '2024-02-29', to: '', categoryCode: 'OLD' }),
    { walletId: row.walletId, from: '2024-02-29', to: undefined, categoryCode: 'OLD' });
  assert.throws(() => normalizeFilters({ from: '2024-03-01', to: '2024-02-29' }));
});
