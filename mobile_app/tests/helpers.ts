import type { TokenResponse, UserResponse, WalletResponse } from '../src/api/contracts';
import type { KeyValueStore } from '../src/auth/session-store';
export const tokens = (access = 'access', refresh = 'refresh'): TokenResponse => ({ accessToken: access, refreshToken: refresh, tokenType: 'Bearer', expiresIn: 900, sessionExpiresAt: '2099-01-01T00:00:00Z' });
export const user = (id = '1', setup = true): UserResponse => ({ id, email: 'test@example.com', displayName: 'Test', walletSetupRequired: setup });
export const wallet = (id = '9'): WalletResponse => ({ id, name: 'Tiền mặt', kind: 'REGULAR', currency: 'VND', openingBalance: '300000', balance: '300000', allocated: '0', available: '300000', closedAt: null, version: 0, createdAt: '2026-12-04T00:00:00Z', updatedAt: '2026-12-04T00:00:00Z' });
export const json = (value: unknown, status = 200) => new Response(JSON.stringify(value), { status, headers: { 'Content-Type': 'application/json' } });
export const apiError = (code: string, status = 401) => json({ code, message: code, fieldErrors: [], traceId: 'test', timestamp: '2026-12-04T00:00:00Z' }, status);
export function deferred<T>() { let resolve!: (value: T) => void; const promise = new Promise<T>(r => { resolve = r; }); return { promise, resolve }; }
export class MemoryStore implements KeyValueStore {
  data = new Map<string, string>(); failWrite = false;
  async getItem(key: string) { return this.data.get(key) ?? null; }
  async setItem(key: string, value: string) { if (this.failWrite) throw new Error('storage failed'); this.data.set(key, value); }
  async deleteItem(key: string) { this.data.delete(key); }
}
