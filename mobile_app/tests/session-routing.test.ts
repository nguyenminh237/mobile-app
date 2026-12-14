import { test } from 'node:test';
import assert from 'node:assert/strict';
import { Session } from '../src/auth/session';
import { SessionStore } from '../src/auth/session-store';
import { HttpClient, type Transport } from '../src/api/http';
import { tokens, user, json, apiError, deferred, MemoryStore } from './helpers';

const protectedRequest = { operation: 'listWallets', method: 'GET', path: '/api/v1/wallets' } as const;
async function setup(transport: Transport, memory = new MemoryStore()) {
  const store = new SessionStore(memory, 'session'); await store.write(tokens());
  const session = new Session(new HttpClient(transport), store); await session.bootstrap();
  return { session, store, memory };
}
test('profile flag decides route, network read failure keeps session for retry', async () => {
  let fail = true, setupRequired = true;
  const { session } = await setup(async () => { if (fail) throw new Error('offline'); return json(user('1', setupRequired)); });
  assert.equal(session.state.phase, 'profile-error');
  fail = false; await session.loadProfile(); assert.equal(session.state.user?.walletSetupRequired, true);
  setupRequired = false; await session.loadProfile(); assert.equal(session.state.user?.walletSetupRequired, false);
});
test('two concurrent expirations use one refresh; late old-token 401 uses new access', async () => {
  let refreshes = 0, reads = 0;
  const refresh = deferred<Response>(), late = deferred<Response>();
  const { session } = await setup(async (r, access) => {
    if (r.operation === 'getMe') return json(user());
    if (r.operation === 'refresh') { refreshes++; return refresh.promise; }
    reads++;
    if (access === 'access') return reads === 2 ? late.promise : apiError('TOKEN_EXPIRED');
    return json({ items: [] });
  });
  const first = session.request(protectedRequest), second = session.request(protectedRequest);
  await new Promise<void>(r => setImmediate(r));
  refresh.resolve(json(tokens('new', 'rotated'))); await first;
  late.resolve(apiError('TOKEN_EXPIRED')); await second;
  assert.equal(refreshes, 1); assert.equal(reads, 4);
});
test('requests replay only once and second 401 ends session', async () => {
  let calls = 0;
  const { session, store } = await setup(async r => r.operation === 'getMe' ? json(user()) : r.operation === 'refresh' ? json(tokens('new')) : (calls++, apiError('TOKEN_EXPIRED')));
  await assert.rejects(session.request(protectedRequest)); assert.equal(calls, 2);
  assert.equal(session.state.phase, 'anonymous'); assert.equal(await store.read(), null);
});
test('lost refresh response clears tokens and never retries rotation', async () => {
  let refreshes = 0;
  const { session, store } = await setup(async r => {
    if (r.operation === 'getMe') return json(user());
    if (r.operation === 'refresh') { refreshes++; throw new Error('lost'); }
    return apiError('TOKEN_EXPIRED');
  });
  await assert.rejects(session.request(protectedRequest));
  assert.equal(refreshes, 1); assert.equal(await store.read(), null); assert.equal(session.state.phase, 'anonymous');
});
test('restart with durable rotating marker requires login', async () => {
  const memory = new MemoryStore(), store = new SessionStore(memory, 'session');
  await store.write(tokens(), 'rotating');
  const session = new Session(new HttpClient(async () => { throw new Error('must not send'); }), store);
  await session.bootstrap(); assert.equal(session.state.phase, 'anonymous'); assert.equal(await store.read(), null);
});
test('new pair persistence failure ends session', async () => {
  const memory = new MemoryStore();
  const { session, store } = await setup(async r => {
    if (r.operation === 'getMe') return json(user());
    if (r.operation === 'refresh') { memory.failWrite = true; return json(tokens('new')); }
    return apiError('TOKEN_EXPIRED');
  }, memory);
  await assert.rejects(session.request(protectedRequest)); assert.equal(await store.read(), null);
});
test('revoked sessions and expired absolute deadline become anonymous', async () => {
  const { session } = await setup(async () => apiError('SESSION_REVOKED'));
  assert.equal(session.state.phase, 'anonymous');
  const memory = new MemoryStore(), store = new SessionStore(memory, 'session');
  await store.write({ ...tokens(), sessionExpiresAt: '2000-01-01T00:00:00Z' });
  const expired = new Session(new HttpClient(async () => { throw new Error(); }), store);
  await expired.bootstrap(); assert.equal(expired.state.phase, 'anonymous');
});
test('old wallet response and late logout cannot touch the next account', async () => {
  const delayedWallets = deferred<Response>(), delayedLogout = deferred<Response>();
  const { session } = await setup(async r => {
    if (r.operation === 'getMe') return json(user('2'));
    if (r.operation === 'listWallets') return delayedWallets.promise;
    if (r.operation === 'logout') return delayedLogout.promise;
    return json(tokens('account-A'));
  });
  const reading = session.request(protectedRequest); const rejected = assert.rejects(reading);
  const logout = session.logout();
  assert.equal(session.state.phase, 'anonymous');
  await session.login({ email: 'a@example.com', password: 'password' });
  delayedWallets.resolve(json({ items: [{ id: 'B-wallet' }] })); await rejected;
  delayedLogout.resolve(new Response(null, { status: 204 })); await logout;
  assert.equal(session.state.phase, 'ready'); assert.equal(session.state.notice, undefined);
});
test('offline logout removes persistent record and only confirms local logout', async () => {
  const { session, store } = await setup(async r => { if (r.operation === 'logout') throw new Error('offline'); return json(user()); });
  assert.equal(await session.logout(), false); assert.equal(await store.read(), null);
  assert.match(session.state.notice!, /Chưa xác nhận/);
});

test('foreground profile read preserves ready route until the same owner is checked', async () => {
  const recheck = deferred<Response>();
  let calls = 0;
  const { session } = await setup(async () => ++calls === 1 ? json(user('1', false)) : recheck.promise);
  const epoch = session.epoch;
  const read = session.retryProfile(true);
  assert.equal(session.state.phase, 'ready');
  assert.equal(session.state.user?.walletSetupRequired, false);
  recheck.resolve(json(user('2', false)));
  await read;
  assert.equal(session.state.phase, 'anonymous');
  assert.notEqual(session.epoch, epoch);
});
