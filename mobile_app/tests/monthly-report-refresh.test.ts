import assert from 'node:assert/strict';
import test from 'node:test';
import { ScopedReads, type QueryKey } from '../src/api/scoped-read';
import { LedgerRefresh, refreshesQuery, transactionRefreshScope } from '../src/transactions/ledger-refresh';
import { row } from './ledger-fixture';
import { deferred, json, ledgerSession, month, origin, otherMonth, owner, report, saving } from './savings-reports-fixture';

const query = (m: string, id = ''): QueryKey => ({ origin, owner, epoch: 1, kind: 'monthly', params: [m, id] });

test('edit matches exact old and new month/wallet pairs, delete matches its month, transfer refreshes its current report', () => {
  const before = row, after = { ...row, walletId: '2', amount: '40000', categoryCode: 'SHOPPING', occurredOn: otherMonth + '-01' };
  const edit = transactionRefreshScope(before, after);
  for (const key of [query(month), query(month, before.walletId), query(otherMonth), query(otherMonth, '2')]) assert.ok(refreshesQuery(edit, key));
  for (const key of [query(otherMonth, before.walletId), query(month, '2')]) assert.equal(refreshesQuery(edit, key), false);
  assert.equal(refreshesQuery(transactionRefreshScope(after), query(month)), false);
  assert.ok(refreshesQuery(transactionRefreshScope(undefined, after), query(month, '3')));
  const transfer = { kind: 'transfer' as const, walletIds: [before.walletId, '2'], months: [month] };
  assert.equal(refreshesQuery(transfer, query(otherMonth)), false);
  assert.ok(refreshesQuery(transfer, query(otherMonth), true));
  assert.ok(refreshesQuery(transfer, query(month, '2')));
});

test('overlapping writes combine outstanding query scopes, and report retry sends zero new writes', async () => {
  const reads = new ScopedReads();
  const scopes = [reads.query(query(month, row.walletId)), reads.query(query(otherMonth, '2'))];
  const gate = deferred<typeof report>();
  let calls = 0, otherReads = 0;
  scopes[0].watch(async () => { if (++calls === 1) return gate.promise; return report; });
  scopes[1].watch(async () => { if (++otherReads === 1) throw Error('report network'); return report; });
  const session = await ledgerSession(async request => {
    assert.equal(request.method, 'GET');
    return json(request.operation === 'getWallet' ? saving : { items: [] });
  });
  const refresh = new LedgerRefresh(session, reads);
  const writes = Promise.allSettled([
    refresh.refresh('one', transactionRefreshScope(row, undefined, false)),
    refresh.refresh('two', transactionRefreshScope({ ...row, walletId: '2', occurredOn: otherMonth + '-01' }, undefined, false)),
  ]);
  gate.resolve(report);
  await writes;
  assert.deepEqual(refresh.snapshot().missing, ['Báo cáo ' + otherMonth + ' · Ví #2']);
  await refresh.retry();
  assert.equal(calls, 1);
  assert.equal(otherReads, 2);
  assert.deepEqual(refresh.snapshot().missing, []);
});

test('retry from the displayed report only retries its exact month and wallet', async () => {
  const session = await ledgerSession(async request => {
    assert.equal(request.method, 'GET');
    return json({ items: [] });
  });
  const reads = new ScopedReads(), allKey = query(month), walletKey = query(month, row.walletId);
  const all = reads.query(allKey), selected = reads.query(walletKey);
  let allReads = 0, walletReads = 0;
  all.watch(async () => { allReads++; throw Error('all failed'); });
  selected.watch(async () => { walletReads++; throw Error('wallet failed'); });
  const refresh = new LedgerRefresh(session, reads);
  await assert.rejects(refresh.refresh('transaction', transactionRefreshScope(row, undefined, false)));
  await refresh.retryScoped(walletKey, () => selected.load(async () => { walletReads++; return report; }));
  assert.deepEqual(refresh.snapshot().missing, ['Báo cáo ' + month + ' · Tất cả ví']);
  assert.deepEqual([allReads, walletReads], [1, 2]);
  assert.equal(selected.snapshot().data, report);
});
