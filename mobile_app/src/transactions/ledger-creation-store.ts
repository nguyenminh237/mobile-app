import { ClientError, stale } from '../api/errors';
import type { KeyValueStore } from '../auth/session-store';
import { ledgerId, normalizeTransaction, normalizeTransfer } from './ledger-validation';

export const transactionPath = '/api/v1/transactions';
export const transferPath = '/api/v1/transfers';
export type CreationPath = typeof transactionPath | typeof transferPath;
export type LedgerCreationRecord = Readonly<{
  schemaVersion: 1;
  environment: string;
  ownerId: string;
  key: string;
  method: 'POST';
  path: CreationPath;
  body: string;
  state: 'pending' | 'confirmed' | 'conflict';
  recordId?: string;
}>;
const uuidV4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

export class LedgerCreationStore {
  private queue: Promise<unknown> = Promise.resolve();
  constructor(private storage: KeyValueStore, readonly environment: string) {}
  private storageKey(owner: string) { return 'dacn2.ledger.' + this.environment + '.' + ledgerId(owner); }
  private ordered<T>(action: () => Promise<T>): Promise<T> {
    const next = this.queue.then(action);
    this.queue = next.catch(() => {});
    return next;
  }
  private async readRecord(owner: string): Promise<LedgerCreationRecord | null> {
    try {
      const raw = await this.storage.getItem(this.storageKey(owner));
      if (raw === null) return null;
      const record = JSON.parse(raw) as LedgerCreationRecord;
      if (record.schemaVersion !== 1 || record.ownerId !== owner || record.environment !== this.environment ||
        record.method !== 'POST' || !uuidV4.test(record.key) ||
        !['pending', 'confirmed', 'conflict'].includes(record.state)) throw new Error();
      const body = JSON.parse(record.body);
      const normalized = record.path === transactionPath ? normalizeTransaction(body, body.source === 'VOICE' ? 'VOICE' : 'MANUAL')
        : record.path === transferPath ? normalizeTransfer(body) : undefined;
      if (!normalized || record.body !== JSON.stringify(normalized)) throw new Error();
      if (record.state === 'confirmed') ledgerId(record.recordId);
      return Object.freeze(record);
    } catch {
      throw new ClientError('storage', 'Không đọc được yêu cầu đã lưu. Cần đối chiếu trước khi tạo mới.');
    }
  }
  read(owner: string) { return this.ordered(() => this.readRecord(owner)); }
  replace(owner: string, expectedKey: string | undefined, next: LedgerCreationRecord | null, check: () => void) {
    return this.ordered(async () => {
      check();
      const current = await this.readRecord(owner);
      check();
      if (current?.key !== expectedKey) throw stale();
      try {
        if (next) await this.storage.setItem(this.storageKey(owner), JSON.stringify(next));
        else await this.storage.deleteItem(this.storageKey(owner));
      } catch {
        throw new ClientError('storage', 'Chưa lưu được trạng thái yêu cầu. Hãy đọc lại yêu cầu đã lưu.');
      }
      check();
    });
  }
}
