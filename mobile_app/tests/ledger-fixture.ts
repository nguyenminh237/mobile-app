import { HttpClient, type Transport } from '../src/api/http';
import { Session } from '../src/auth/session';
import { SessionStore } from '../src/auth/session-store';
import type { TransactionResponse, TransferResponse } from '../src/api/contracts';
import { json, MemoryStore, tokens, user } from './helpers';

export const input = { walletId: '9007199254740993', amount: '50000', categoryCode: 'FOOD', type: 'EXPENSE', occurredOn: '2024-02-29', note: 'Ăn trưa 🥢' } as const;
export const dateTime = '2024-02-29T00:00:00Z';
export const row: TransactionResponse = { ...input, id: '9007199254740994', version: 0, source: 'MANUAL',
  walletName: 'Tiền mặt', categoryLabel: 'Ăn uống', createdAt: dateTime, updatedAt: dateTime };
export const transferInput = { sourceWalletId: input.walletId, destinationWalletId: '1', amount: input.amount, occurredOn: input.occurredOn, note: null };
export const transferRow: TransferResponse = { ...transferInput, id: row.id, createdAt: dateTime };
export const uuid = 'f062f276-5e69-47a2-8ce4-238fb4124312';
export const page = <T>(items: T[], index = 0, pages = 1) => ({ items, page: index, size: 20, totalPages: pages, totalElements: String(items.length) });
export async function ledgerSession(run: Transport, storage = new MemoryStore(), owner = '1') {
  const transport: Transport = (request, token) => {
    if (request.operation === 'login') return Promise.resolve(json(tokens()));
    if (request.operation === 'getMe') return Promise.resolve(json(user(owner, false)));
    return run(request, token);
  };
  const session = new Session(new HttpClient(transport), new SessionStore(storage, 'session'));
  await session.login({ email: 'test@example.com', password: 'example' });
  return session;
}
