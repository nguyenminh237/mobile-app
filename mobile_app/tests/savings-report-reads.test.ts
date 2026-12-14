import assert from 'node:assert/strict';
import test from 'node:test';
import { ScopedReads, type QueryKey } from '../src/api/scoped-read';
import { deferred, origin, otherOrigin, owner, otherOwner, month, otherMonth } from './savings-reports-fixture';

const a: QueryKey = { origin, owner, epoch: 1, kind: 'overview', params: [month] };
const b: QueryKey = { ...a, params: [otherMonth] };

test('same-key readers share a request; A → B → A discards the detached A result and late errors', async () => {
  const reads = new ScopedReads(), old = deferred<string>(), next = deferred<string>();
  const first = reads.query<string>(a), second = reads.query<string>(b);
  const stop = first.watch(() => old.promise);
  const one = first.load(() => old.promise), two = first.load(() => Promise.resolve('duplicate'));
  assert.equal(one, two);
  const ignored = assert.rejects(one);
  await Promise.resolve();
  stop();
  await second.load(async () => 'B');
  const stopAgain = first.watch(() => next.promise);
  old.resolve('first A');
  await ignored;
  assert.equal(first.snapshot().loading, true);
  next.resolve('second A');
  assert.equal(await first.load(() => next.promise), 'second A');
  assert.equal(first.snapshot().data, 'second A');
  stopAgain();
});

test('invalidation starts a new revision and delayed errors cannot overwrite the new read', async () => {
  const reads = new ScopedReads(), first = deferred<string>(), second = deferred<string>();
  let calls = 0;
  const query = reads.query<string>(a);
  query.watch(async () => {
    if (++calls === 1) { await first.promise; throw Error('late'); }
    if (calls === 2) return second.promise;
    return 'latest';
  });
  const firstRun = reads.invalidate(() => true);
  const settled = Promise.allSettled(firstRun.map(item => item.promise));
  await Promise.resolve();
  const secondRun = reads.invalidate(() => true);
  await Promise.resolve();
  const thirdRun = reads.invalidate(() => true);
  const secondSettled = Promise.allSettled(secondRun.map(item => item.promise));
  await Promise.all(thirdRun.map(item => item.promise));
  second.resolve('previous'); first.resolve('');
  await Promise.all([settled, secondSettled]);
  assert.equal(query.snapshot().data, 'latest');
  assert.equal(query.snapshot().error, undefined);
  assert.equal(query.revision, 3);
});

test('owner, origin and epoch isolate data and clear invalidates retained requests', async () => {
  const reads = new ScopedReads(), hold = deferred<string>();
  const old = reads.query<string>(a);
  const pending = old.load(() => hold.promise);
  for (const key of [{ ...a, owner: otherOwner }, { ...a, origin: otherOrigin }, { ...a, epoch: 2 }]) {
    assert.equal(reads.query(key).snapshot().data, undefined);
  }
  reads.clear();
  hold.resolve('private');
  await assert.rejects(pending);
  assert.equal(old.snapshot().data, undefined);
});
