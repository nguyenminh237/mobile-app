import { ClientError, stale } from '../api/errors';
import { environmentKey } from '../api/config';
import type { KeyValueStore } from '../auth/session-store';
import { ledgerId } from '../transactions/ledger-validation';
import { goalFields } from './goal-form';
import { entryFields } from './goal-entry-form';
import { entriesPath, goalsPath } from './goals-api';

export type SavingsReceipt = Readonly<{ goalId: string; walletId: string; entryId?: string }>;
export type PendingSavingsWrite = Readonly<{
  origin: string; owner: string; key: string; method: 'POST'; path: string; body: string;
  state: 'pending' | 'confirmed' | 'conflict'; receipt?: SavingsReceipt;
}>;
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

export class SavingsWriteStore {
  private queue: Promise<unknown> = Promise.resolve();
  constructor(private storage: KeyValueStore, readonly origin: string) {}
  private storageKey(owner: string) {
    return 'dacn2.savings.' + environmentKey(this.origin) + '.' + ledgerId(owner);
  }
  private ordered<T>(action: () => Promise<T>): Promise<T> {
    const next = this.queue.then(action);
    this.queue = next.catch(() => {});
    return next;
  }
  private async readRecord(owner: string): Promise<PendingSavingsWrite | null> {
    try {
      const raw = await this.storage.getItem(this.storageKey(owner));
      if (raw === null) return null;
      const record = JSON.parse(raw) as PendingSavingsWrite;
      if (record.origin !== this.origin || record.owner !== owner || record.method !== 'POST' ||
        typeof record.key !== 'string' || !uuid.test(record.key) || !['pending', 'confirmed', 'conflict'].includes(record.state)) throw new Error();
      const body = JSON.parse(record.body);
      const createGoal = record.path === goalsPath;
      const goalId = createGoal ? undefined : ledgerId(record.path.split('/')[4]);
      if (goalId && record.path !== entriesPath(goalId)) throw new Error();
      const normalized = createGoal
        ? { walletId: ledgerId(body.walletId), ...goalFields(body, undefined, true).value }
        : entryFields(body).value;
      if (!normalized || (createGoal && !('name' in normalized)) || record.body !== JSON.stringify(normalized)) throw new Error();
      if (record.state === 'confirmed') {
        const receipt = record.receipt!;
        ledgerId(receipt.goalId); ledgerId(receipt.walletId);
        if (!createGoal) ledgerId(receipt.entryId);
        if (createGoal ? receipt.entryId !== undefined || receipt.walletId !== body.walletId : receipt.goalId !== goalId) throw new Error();
      } else if (record.receipt) throw new Error();
      return Object.freeze(record);
    } catch {
      throw new ClientError('storage', 'Không đọc được yêu cầu tiết kiệm đã lưu. Cần đối chiếu trước khi gửi mới.');
    }
  }
  read(owner: string) { return this.ordered(() => this.readRecord(owner)); }
  replace(owner: string, expectedKey: string | undefined, next: PendingSavingsWrite | null, check: () => void) {
    return this.ordered(async () => {
      check();
      const current = await this.readRecord(owner);
      check();
      if (current?.key !== expectedKey) throw stale();
      try {
        if (next) await this.storage.setItem(this.storageKey(owner), JSON.stringify(next));
        else await this.storage.deleteItem(this.storageKey(owner));
      } catch {
        throw new ClientError('storage', 'Chưa lưu được trạng thái thao tác tiết kiệm. Hãy đọc lại yêu cầu đã lưu.');
      }
      check();
    });
  }
}
