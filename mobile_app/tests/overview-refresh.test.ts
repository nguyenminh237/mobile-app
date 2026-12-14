import assert from 'node:assert/strict';
import test from 'node:test';
import { ScopedReads, type QueryKey } from '../src/api/scoped-read';
import { LedgerRefresh, refreshesQuery } from '../src/transactions/ledger-refresh';
import { month, otherMonth, origin, owner, overview, ledgerSession, json, saving } from './savings-reports-fixture';

test('all retained overview months are flagged after every write; a visible GET alone is retried', async () => {
  const reads = new ScopedReads();
  const key: QueryKey = { origin, owner, epoch: 1, kind: 'overview', params: [month] };
  const first = reads.query(key), other = reads.query({ ...key, params: [otherMonth] });
  let calls = 0;
  first.watch(async () => { if (++calls === 1) throw Error('lost GET'); return overview; });
  const methods: string[] = [];
  const session = await ledgerSession(async request => { methods.push(request.method); return json(saving); });
  const refresh = new LedgerRefresh(session, reads);
  await assert.rejects(refresh.refresh('added', { kind: 'wallet', walletIds: [saving.id], months: [] }));
  assert.deepEqual(refresh.snapshot().missing, ['Tổng quan ' + month]);
  assert.equal(other.revision, 1);
  await refresh.retry();
  assert.equal(calls, 2);
  assert.ok(methods.length > 0 && methods.every(method => method === 'GET'));
  for (const kind of ['wallet', 'savings', 'transaction', 'transfer'] as const) {
    assert.ok(refreshesQuery({ kind, walletIds: [], months: [] }, key));
  }
});
