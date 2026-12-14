import { test } from 'node:test';
import assert from 'node:assert/strict';
import { Session } from '../src/auth/session';
import { SessionStore } from '../src/auth/session-store';
import { HttpClient, type Request } from '../src/api/http';
import { PendingCreationStore } from '../src/wallets/pending-creation-store';
import { WalletCreation } from '../src/wallets/create-wallet';
import { apiError, json, tokens, user, wallet, MemoryStore } from './helpers';
const input = { name: ' Tiền mặt ', kind: 'REGULAR', openingBalance: '0300000' } as const;
const key = '12345678-1234-4123-8123-123456789012';
async function fixture() {
  const memory = new MemoryStore(), store = new SessionStore(memory, 'session'), pending = new PendingCreationStore(memory, 'env');
  let owner = '1', committed = false, fault = '', posts = 0, getsFail = false, expire = false;
  const sent: Request[] = [];
  const http = new HttpClient(async r => {
    if (r.operation === 'login' || r.operation === 'refresh') return json(tokens('new'));
    if (r.operation === 'getMe') return json(user(owner, !committed));
    if (r.operation === 'logout') return new Response(null, { status: 204 });
    if (r.operation === 'listWallets') { if (getsFail) throw new Error(); return json({ items: committed ? [wallet()] : [] }); }
    sent.push(r); posts++;
    if (expire) { expire = false; return apiError('TOKEN_EXPIRED'); }
    if (fault === 'before') { fault = ''; throw new Error('before send'); }
    if (fault === 'conflict') return apiError('IDEMPOTENCY_KEY_REUSED', 409);
    if (fault === 'name') return apiError('CONCURRENT_MODIFICATION', 409);
    committed = true;
    if (fault === 'after') { fault = ''; throw new Error('lost response'); }
    return json(wallet(), 201);
  });
  await store.write(tokens()); const session = new Session(http, store); await session.bootstrap();
  const create = () => new WalletCreation(session, pending, () => key, () => {});
  return { memory, pending, session, create, sent, posts: () => posts, setFault: (v: string) => { fault = v; }, setOwner: (v: string) => { owner = v; }, failGets: () => { getsFail = true; }, fixGets: () => { getsFail = false; }, expire: () => { expire = true; } };
}
test('synchronous double tap sends one POST', async () => {
  const f = await fixture(), creation = f.create();
  await Promise.all([creation.create(input), creation.create(input)]); assert.equal(f.posts(), 1); assert.equal(await f.pending.read('1'), null);
});
test('failed durable save prevents sending a financial write', async () => {
  const f = await fixture(); f.memory.failWrite = true;
  await assert.rejects(f.create().create(input)); assert.equal(f.posts(), 0);
});
for (const fault of ['before', 'after']) test(`replay after ${fault} lost response uses identical request across restart/login and refresh`, async () => {
  const f = await fixture(); f.setFault(fault);
  await assert.rejects(f.create().create(input)); const original = await f.pending.read('1');
  assert.equal(original?.state, 'pending');
  await f.session.logout(); f.setOwner('2'); await f.session.login({ email: 'b@example.com', password: 'password' });
  assert.equal(await f.pending.read('2'), null); await f.create().retry(); assert.equal(f.posts(), 1);
  await f.session.logout(); f.setOwner('1'); await f.session.login({ email: 'a@example.com', password: 'password' });
  f.expire(); await f.create().retry();
  assert.equal(f.posts(), 3); assert.deepEqual(f.sent[0], f.sent[1]); assert.deepEqual(f.sent[1], f.sent[2]);
  assert.equal(await f.pending.read('1'), null);
});
test('key conflict blocks new writes and preserves evidence', async () => {
  const f = await fixture(); f.setFault('conflict');
  await assert.rejects(f.create().create(input)); assert.equal((await f.pending.read('1'))?.state, 'conflict');
  await assert.rejects(f.create().retry()); await assert.rejects(f.create().create(input)); assert.equal(f.posts(), 1);
});
test('confirmed receipt survives failed reads, retry only does GET', async () => {
  const f = await fixture(); f.failGets();
  await assert.rejects(f.create().create(input));
  assert.equal((await f.pending.read('1'))?.walletId, '9'); assert.equal(f.session.state.user?.walletSetupRequired, false);
  f.fixGets(); await f.create().retry(); assert.equal(f.posts(), 1); assert.equal(await f.pending.read('1'), null);
});
test('definite name conflict releases form for a new confirmation', async () => {
  const f = await fixture(); f.setFault('name'); await assert.rejects(f.create().create(input)); assert.equal(await f.pending.read('1'), null);
});
test('corrupt stored request blocks creating another wallet', async () => {
  const f = await fixture(); f.memory.data.set('dacn2.wallet.env.1', '{broken');
  await assert.rejects(f.create().create(input)); assert.equal(f.posts(), 0);
});

test('the same coordinator creates B after A and replays B once after a lost 201', async () => {
  const memory = new MemoryStore(), store = new SessionStore(memory, 'session'), pending = new PendingCreationStore(memory, 'env');
  const created = new Map<string, ReturnType<typeof wallet>>();
  const commands: Request[] = [];
  let drop = false;
  const session = new Session(new HttpClient(async request => {
    if (request.operation === 'getMe') return json(user('1', created.size === 0));
    if (request.operation === 'listWallets') return json({ items: [...created.values()] });
    commands.push(request);
    const commandKey = request.headers!['Idempotency-Key'];
    if (!created.has(commandKey)) created.set(commandKey, wallet(String(created.size + 1)));
    if (drop) { drop = false; throw new Error('Lost B receipt'); }
    return json(created.get(commandKey), 201);
  }), store);
  await store.write(tokens());
  await session.bootstrap();
  const creation = new WalletCreation(session, pending, () => commands.length ? key.slice(0, -1) + '3' : key, () => {});
  await creation.create(input);
  assert.equal(session.state.user?.walletSetupRequired, false);
  drop = true;
  await assert.rejects(creation.create({ name: 'B', kind: 'REGULAR', openingBalance: '0' }));
  assert.equal((await pending.read('1'))?.state, 'pending');
  await creation.retry();
  assert.equal(created.size, 2);
  assert.deepEqual(commands[1], commands[2]);
  assert.notEqual(commands[0].headers?.['Idempotency-Key'], commands[1].headers?.['Idempotency-Key']);
  assert.equal(await pending.read('1'), null);
});
