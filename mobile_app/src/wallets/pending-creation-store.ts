import type { KeyValueStore } from '../auth/session-store';
import type { WalletInput } from '../api/contracts';
import { ClientError } from '../api/errors';
export type PendingCreation = Readonly<{ environment: string; ownerId: string; key: string; method: 'POST'; path: '/api/v1/wallets'; body: string; state: 'pending' | 'confirmed' | 'conflict'; walletId?: string }>;
export class PendingCreationStore {
  private queue: Promise<unknown> = Promise.resolve();
  constructor(private storage: KeyValueStore, public environment: string) {}
  private key(owner: string) { if (!/^\d+$/.test(owner)) throw new Error('Invalid owner ID'); return `dacn2.wallet.${this.environment}.${owner}`; }
  private ordered<T>(action: () => Promise<T>): Promise<T> { const next = this.queue.then(action); this.queue = next.catch(() => {}); return next; }
  read(owner: string): Promise<PendingCreation | null> { return this.ordered(async () => {
    const raw = await this.storage.getItem(this.key(owner)); if (!raw) return null;
    try {
      const v = JSON.parse(raw) as PendingCreation, body = JSON.parse(v.body) as WalletInput;
      if (v.ownerId !== owner || v.environment !== this.environment || v.method !== 'POST' || v.path !== '/api/v1/wallets'
        || !/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(v.key)
        || typeof body.name !== 'string' || !['REGULAR', 'SAVINGS'].includes(body.kind) || !/^\d{1,15}$/.test(body.openingBalance)
        || Object.keys(body).sort().join(',') !== 'kind,name,openingBalance'
        || !['pending', 'confirmed', 'conflict'].includes(v.state) || (v.state === 'confirmed' && !/^\d+$/.test(v.walletId ?? ''))) throw new Error();
      return Object.freeze(v);
    } catch { throw new ClientError('storage', 'Không đọc được thao tác ví đã lưu. Cần đối chiếu trước khi tạo mới.'); }
  }); }
  write(value: PendingCreation) { return this.ordered(() => this.storage.setItem(this.key(value.ownerId), JSON.stringify(value))); }
  clear(owner: string) { return this.ordered(() => this.storage.deleteItem(this.key(owner))); }
}
