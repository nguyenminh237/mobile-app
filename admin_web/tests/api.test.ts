import test from 'node:test';
import assert from 'node:assert/strict';
import {AdminApi, ApiFailure} from '../src/api/client';
import type {AdminUser} from '../src/api/types';

const admin: AdminUser = {id: '1', email: 'admin@example.invalid', displayName: 'Admin test', role: 'ADMIN', status: 'ACTIVE', version: '0', createdAt: '2026-12-12T00:00:00Z', updatedAt: '2026-12-12T00:00:00Z'};
const tokens = (n: number) => ({accessToken: `test-access-${n}`, refreshToken: `test-refresh-${n}`, tokenType: 'Bearer', expiresIn: 900, sessionExpiresAt: '2026-12-19T00:00:00Z'});
const ok = (data: unknown) => Response.json(data);
const failed = (status: number, code: string) => Response.json({code, message: 'Test error', fieldErrors: [], traceId: 'test-trace'}, {status});
const authorization = (init?: RequestInit) => new Headers(init?.headers).get('Authorization');
const deferred = <T,>() => {let resolve!: (value: T) => void; const promise = new Promise<T>(r => {resolve = r;}); return {promise, resolve};};
type Handler = (path: string, init?: RequestInit) => Promise<Response>;
test('the default browser fetch keeps its global receiver', async () => {
  const original = globalThis.fetch;
  try {
    globalThis.fetch = async function(this: unknown, path) {
      assert.equal(this, globalThis);
      return ok(path === '/api/v1/auth/login' ? tokens(1) : admin);
    };
    const api = new AdminApi();
    await api.login('admin@example.invalid', 'test-only');
    assert.equal(api.snapshot().user?.role, 'ADMIN');
  } finally {globalThis.fetch = original;}
});
function apiWith(handler: Handler, timeout = 1000) {
  return new AdminApi(async (path, init) => {
    assert.equal(init?.credentials, 'omit');
    if (path === '/api/v1/auth/login') return ok(tokens(1));
    if (path === '/api/v1/admin/me') return ok(admin);
    return handler(String(path), init);
  }, timeout);
}

test('login preserves exact password, trims email, and rejects USER with session cleanup', async () => {
  let logout = 0;
  const api = new AdminApi(async (path, init) => {
    if (path === '/api/v1/auth/login') {
      const body = JSON.parse(String(init?.body));
      assert.equal(body.email, 'user@example.invalid'); assert.equal(body.password, '  test-only  ');
      return ok(tokens(1));
    }
    if (path === '/api/v1/admin/me') return failed(403, 'ACCESS_DENIED');
    assert.equal(path, '/api/v1/auth/logout'); logout++; return new Response(null, {status: 204});
  });
  await assert.rejects(api.login(' user@example.invalid ', '  test-only  '), (e: unknown) => e instanceof ApiFailure && e.status === 403);
  assert.equal(api.snapshot().user, null); assert.equal(logout, 1);
});

test('concurrent expired GETs share one refresh and retry once with the new access token', async () => {
  let refreshes = 0; let reads = 0;
  const api = apiWith(async (path, init) => {
    if (path === '/api/v1/auth/refresh') {refreshes++; await new Promise(r => setTimeout(r, 8)); return ok(tokens(2));}
    reads++;
    return authorization(init) === 'Bearer test-access-1' ? failed(401, 'TOKEN_EXPIRED') : ok({fresh: true});
  });
  await api.login('admin@example.invalid', 'test-only');
  const results = await Promise.all([1, 2, 3].map(n => api.request(`/api/v1/admin/read-${n}`)));
  assert.deepEqual(results, [{fresh: true}, {fresh: true}, {fresh: true}]);
  assert.equal(refreshes, 1); assert.equal(reads, 6); assert.equal(api.snapshot().user?.role, 'ADMIN');
});

test('a late 401 from the old token does not rotate the already rotated refresh token', async () => {
  let refreshes = 0; const late = deferred<Response>();
  const api = apiWith(async (path, init) => {
    if (path === '/api/v1/auth/refresh') {refreshes++; return ok(tokens(2));}
    if (authorization(init) === 'Bearer test-access-2') return ok({fresh: true});
    if (path.endsWith('/late')) return late.promise;
    return failed(401, 'TOKEN_EXPIRED');
  });
  await api.login('admin@example.invalid', 'test-only');
  const pending = api.request('/api/v1/admin/late');
  await api.request('/api/v1/admin/fast'); late.resolve(failed(401, 'TOKEN_EXPIRED'));
  assert.deepEqual(await pending, {fresh: true}); assert.equal(refreshes, 1);
});

test('a write is never automatically replayed after token refresh', async () => {
  let writes = 0; let refreshes = 0;
  const api = apiWith(async path => {
    if (path === '/api/v1/auth/refresh') {refreshes++; return ok(tokens(2));}
    writes++; return failed(401, 'TOKEN_EXPIRED');
  });
  await api.login('admin@example.invalid', 'test-only');
  await assert.rejects(api.request('/api/v1/admin/users/2/lock', {method: 'POST', body: {version: '0', reason: 'Test'}}),
    (e: unknown) => e instanceof ApiFailure && e.kind === 'auth-renewed');
  assert.equal(writes, 1); assert.equal(refreshes, 1); assert.equal(api.snapshot().user?.role, 'ADMIN');
});

test('failed refresh clears authentication and never retries consumed refresh tokens', async () => {
  let refreshes = 0;
  const api = apiWith(async path => {
    if (path === '/api/v1/auth/refresh') {refreshes++; return failed(401, 'SESSION_REVOKED');}
    return failed(401, 'TOKEN_EXPIRED');
  });
  await api.login('admin@example.invalid', 'test-only');
  await assert.rejects(api.request('/api/v1/admin/dashboard'));
  assert.equal(api.snapshot().user, null); assert.equal(refreshes, 1);
  await assert.rejects(api.request('/api/v1/admin/dashboard')); assert.equal(refreshes, 1);
});

test('a second 401 after refresh ends the session without a retry loop', async () => {
  let refreshes = 0; let reads = 0;
  const api = apiWith(async path => {
    if (path === '/api/v1/auth/refresh') {refreshes++; return ok(tokens(2));}
    reads++; return failed(401, 'TOKEN_EXPIRED');
  });
  await api.login('admin@example.invalid', 'test-only');
  await assert.rejects(api.request('/api/v1/admin/dashboard'));
  assert.equal(api.snapshot().user, null); assert.equal(refreshes, 1); assert.equal(reads, 2);
});

test('logout waits for a pending refresh, revokes the new token, and cancels pending reads', async () => {
  const started = deferred<void>(); const refresh = deferred<Response>(); let logoutToken: string | null = null;
  const api = apiWith(async (path, init) => {
    if (path === '/api/v1/auth/refresh') {started.resolve(); return refresh.promise;}
    if (path === '/api/v1/auth/logout') {logoutToken = authorization(init); return new Response(null, {status: 204});}
    return failed(401, 'TOKEN_EXPIRED');
  });
  await api.login('admin@example.invalid', 'test-only');
  const read = api.request('/api/v1/admin/dashboard');
  const rejected = assert.rejects(read, (e: unknown) => e instanceof ApiFailure && e.kind === 'cancelled');
  await started.promise;
  const logout = api.logout(); refresh.resolve(ok(tokens(2)));
  await Promise.all([logout, rejected]);
  assert.equal(logoutToken, 'Bearer test-access-2'); assert.equal(api.snapshot().user, null);
  assert.equal(api.snapshot().notice, 'Bạn đã đăng xuất.');
});

test('a late successful response cannot restore data after logout', async () => {
  const pending = deferred<Response>();
  const api = apiWith(async path => path === '/api/v1/auth/logout' ? new Response(null, {status: 204}) : pending.promise);
  await api.login('admin@example.invalid', 'test-only');
  const read = api.request('/api/v1/admin/dashboard');
  const rejected = assert.rejects(read, (e: unknown) => e instanceof ApiFailure && e.kind === 'cancelled');
  await api.logout(); pending.resolve(ok({sensitive: 'test-only'})); await rejected;
  assert.equal(api.snapshot().user, null);
});

test('offline logout clears local authentication without claiming server revocation', async () => {
  const api = apiWith(async () => {throw new Error('Simulated network failure');});
  await api.login('admin@example.invalid', 'test-only'); await api.logout();
  assert.equal(api.snapshot().user, null); assert.match(api.snapshot().notice, /Chưa xác nhận/);
});

test('request timeout is distinguishable from validation errors and does not replay requests', async () => {
  let reads = 0;
  const api = apiWith(async (_path, init) => {reads++; return new Promise((_resolve, reject) => init?.signal?.addEventListener('abort', () => reject(new Error('Aborted')), {once: true}));}, 10);
  await api.login('admin@example.invalid', 'test-only');
  await assert.rejects(api.request('/api/v1/admin/dashboard'), (e: unknown) => e instanceof ApiFailure && e.kind === 'timeout');
  assert.equal(reads, 1); assert.equal(api.snapshot().user?.role, 'ADMIN');
});
