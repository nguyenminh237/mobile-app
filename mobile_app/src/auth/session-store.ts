import type { TokenResponse } from '../api/contracts';
export interface KeyValueStore { getItem(key: string): Promise<string | null>; setItem(key: string, value: string): Promise<void>; deleteItem(key: string): Promise<void>; }
export type StoredSession = { status: 'active' | 'rotating'; tokens: TokenResponse };
export class SessionStore {
  private queue: Promise<unknown> = Promise.resolve();
  constructor(private storage: KeyValueStore, private key: string) {}
  private ordered<T>(action: () => Promise<T>): Promise<T> {
    const result = this.queue.then(action); this.queue = result.catch(() => {}); return result;
  }
  read(): Promise<StoredSession | null> { return this.ordered(async () => {
    const raw = await this.storage.getItem(this.key); if (!raw) return null;
    try {
      const value = JSON.parse(raw) as StoredSession;
      if (!['active', 'rotating'].includes(value.status) || !value.tokens.accessToken || !value.tokens.refreshToken || !value.tokens.sessionExpiresAt) throw new Error();
      return value;
    } catch { await this.storage.deleteItem(this.key); return null; }
  }); }
  write(tokens: TokenResponse, status: StoredSession['status'] = 'active') { return this.ordered(() => this.storage.setItem(this.key, JSON.stringify({ status, tokens }))); }
  clear() { return this.ordered(() => this.storage.deleteItem(this.key)); }
}
