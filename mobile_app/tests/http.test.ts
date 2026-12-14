import { test } from 'node:test';
import assert from 'node:assert/strict';
import { HttpClient, fetchTransport } from '../src/api/http';
import { debugTransport } from '../src/api/debug-transport';
import { parseOrigin, environmentKey } from '../src/api/config';
import { ClientError } from '../src/api/errors';
import { json, apiError } from './helpers';
const request = { operation: 'createWallet', method: 'POST', path: '/api/v1/wallets', body: '{"name":"A"}', headers: { 'Idempotency-Key': 'key' } } as const;
test('only a plain origin is accepted and secure keys isolate environments', () => {
  assert.equal(parseOrigin('http://192.168.1.5:8081'), 'http://192.168.1.5:8081');
  for (const value of [undefined, 'ftp://host', 'http://host/api/v1', 'http://user:pass@host', 'http://host/?q=x']) assert.throws(() => parseOrigin(value));
  assert.notEqual(environmentKey('http://a:80'), environmentKey('http://a:8080'));
  assert.match(environmentKey('https://a.example'), /^[a-z0-9-]+$/);
});
test('204 is empty; ApiError retains field errors and Retry-After', async () => {
  const empty = new HttpClient(async () => new Response(null, { status: 204 })); assert.equal(await empty.send(request), undefined);
  const limited = new HttpClient(async () => new Response(JSON.stringify({ code: 'RATE_LIMITED', message: 'wait', fieldErrors: [{ field: 'name', code: 'invalid', message: 'Name invalid' }] }), { status: 429, headers: { 'Retry-After': '30' } }));
  await assert.rejects(limited.send(request), e => e instanceof ClientError && e.retryAfter === 30 && e.detail?.fieldErrors[0].field === 'name');
});
test('only the required status confirms a financial receipt or server revocation', async () => {
  const http = new HttpClient(async () => json({ id: '1' }, 200));
  await assert.rejects(http.send({ ...request, expectedStatus: 201 }), e => e instanceof ClientError && e.kind === 'transport');
  await assert.rejects(http.send({ ...request, operation: 'logout', expectedStatus: 204 }));
});
test('debug fault is one-shot and release transport cannot arm faults or collect diagnostics', async () => {
  let calls = 0;
  const base = async () => { calls++; return json({ id: '1' }, 201); };
  const debug = debugTransport(base, true); debug.arm({ operation: 'createWallet', mode: 'before' });
  await assert.rejects(debug.transport(request)); assert.equal(calls, 0); await debug.transport(request); assert.equal(calls, 1);
  debug.arm({ operation: 'createWallet', mode: 'drop' }); await assert.rejects(debug.transport(request)); assert.equal(calls, 2);
  assert.deepEqual(debug.snapshot().observed, [{ operation: 'createWallet', status: 201 }, { operation: 'createWallet', status: 201 }]);
  const release = debugTransport(base, false); release.arm({ operation: 'createWallet', mode: 'before' }); await release.transport(request);
  assert.equal(calls, 3); assert.deepEqual(release.snapshot(), { counts: {}, observed: [] });
});
test('fetch sends frozen body/key with current Bearer, consumes response and aborts timeout', async () => {
  const original = globalThis.fetch;
  try {
    globalThis.fetch = async (url, init) => { assert.equal(url, 'http://localhost:8081/api/v1/wallets'); assert.equal(init?.body, request.body); assert.equal((init?.headers as Record<string, string>).Authorization, 'Bearer current'); assert.equal((init?.headers as Record<string, string>)['Idempotency-Key'], 'key'); return json({ id: '1' }, 201); };
    const http = new HttpClient(fetchTransport('http://localhost:8081')); assert.deepEqual(await http.send(request, 'current'), { id: '1' });
    globalThis.fetch = (_url, init) => new Promise((_resolve, reject) => { init?.signal?.addEventListener('abort', () => reject(new Error('timeout'))); });
    await assert.rejects(new HttpClient(fetchTransport('http://localhost:8081', 5)).send(request), e => e instanceof ClientError && e.kind === 'transport');
  } finally { globalThis.fetch = original; }
});
test('React Native Response polyfill preserves Vietnamese JSON after transport buffering', async () => {
  const originalFetch = globalThis.fetch, OriginalResponse = globalThis.Response;
  // React Native uses whatwg-fetch: its ArrayBuffer-to-text path reads bytes as Latin-1.
  const NativeResponse = require('whatwg-fetch').Response as typeof Response;
  try {
    globalThis.Response = NativeResponse;
    globalThis.fetch = async () => new OriginalResponse(JSON.stringify({ name: 'Tiền mặt', displayName: 'Nguyễn Minh', message: 'Đã tạo ví' }), { status: 200, headers: { 'Content-Type': 'application/json' } });
    const result = await new HttpClient(fetchTransport('http://localhost:8081')).send(request);
    assert.deepEqual(result, { name: 'Tiền mặt', displayName: 'Nguyễn Minh', message: 'Đã tạo ví' });
  } finally { globalThis.fetch = originalFetch; globalThis.Response = OriginalResponse; }
});

test('fetch PATCH and DELETE preserve Bearer, Unicode JSON and bodyless 204', async () => {
  const original = globalThis.fetch;
  const observed: RequestInit[] = [];
  globalThis.fetch = async (_url, options) => {
    observed.push(options!);
    return options?.method === 'DELETE' ? new Response(null, { status: 204 }) :
      new Response(JSON.stringify({ note: 'Ăn trưa 🥢' }), { status: 200 });
  };
  try {
    const client = new HttpClient(fetchTransport('http://localhost:8080'));
    const path = '/api/v1/transactions/9007199254740993';
    const body = JSON.stringify({ note: 'Ăn trưa 🥢', version: 1 });
    assert.deepEqual(await client.send({ operation: 'updateTransaction', method: 'PATCH', path, body, expectedStatus: 200 }, 'token'), { note: 'Ăn trưa 🥢' });
    assert.equal(await client.send({ operation: 'deleteTransaction', method: 'DELETE', path: path + '?version=2', expectedStatus: 204 }, 'token'), undefined);
    assert.deepEqual(observed.map(o => [o.method, o.body, new Headers(o.headers).get('Authorization')]), [
      ['PATCH', body, 'Bearer token'], ['DELETE', undefined, 'Bearer token'],
    ]);
  } finally { globalThis.fetch = original; }
});
