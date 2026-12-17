import type { TransactionInput, TransactionResponse, TransferInput } from '../api/contracts';
import { ClientError } from '../api/errors';
import type { Session } from '../auth/session';
import { listActivities } from '../activities/api';
import { getOverview } from '../activities/overview-api';
import { transfersApi } from '../transfers/api';
import { walletsApi } from '../wallets/api';
import { transactionsApi } from './api';
import { assertLedgerContext, ledgerContext } from './ledger-creation';
import { transactionPath, type LedgerCreationRecord } from './ledger-creation-store';
import type { QueryKey, ScopedReads } from '../api/scoped-read';
import { goalsApi } from '../savings/goals-api';
import type { SavingsReceipt } from '../savings/savings-write-store';

export type RefreshScope = {
  walletIds: string[];
  months: string[];
  transactionId?: string;
  kind: 'transaction' | 'transfer' | 'wallet' | 'savings';
  goalId?: string;
  reportPairs?: readonly { month: string; walletId: string }[];
};
export function refreshesQuery(scope: RefreshScope, key: QueryKey, active = false) {
  const [first, second] = key.params;
  switch (key.kind) {
    case 'overview': case 'wallets': return true;
    case 'wallet': return scope.walletIds.includes(String(first));
    case 'goals': return scope.kind !== 'wallet';
    case 'goal': return first === scope.goalId || scope.walletIds.includes(String(second)) ||
      (scope.kind !== 'wallet' && !second);
    case 'goal-history': return first === scope.goalId;
    case 'budgets': return scope.kind === 'transaction' && scope.months.includes(String(first));
    case 'monthly': {
      if (scope.kind === 'transfer') return active || scope.months.includes(String(first)) &&
        (!second || scope.walletIds.includes(String(second)));
      if (scope.kind !== 'transaction') return false;
      return !scope.reportPairs || scope.reportPairs.some(pair => pair.month === first && (!second || pair.walletId === second));
    }
    default: return false;
  }
}

function scopedLabel(key: QueryKey) {
  const [first, second] = key.params;
  switch (key.kind) {
    case 'wallets': return first ? 'Danh sách ví (gồm ví đóng)' : 'Ví';
    case 'wallet': return 'Ví #' + first;
    case 'goals': return 'Mục tiêu' + (first ? ' (gồm lưu trữ)' : '');
    case 'goal': return 'Mục tiêu #' + first;
    case 'goal-history': return 'Lịch sử mục tiêu #' + first;
    case 'monthly': return 'Báo cáo ' + first + (second ? ' · Ví #' + second : ' · Tất cả ví');
    case 'budgets': return 'Ngân sách ' + first;
    default: return 'Tổng quan ' + first;
  }
}
type Read = () => Promise<unknown>;
export type RefreshSnapshot = {
  epoch: number;
  revision: number;
  busy: boolean;
  missing: readonly string[];
  values: Readonly<Record<string, unknown>>;
  confirmed: boolean;
};
export class LedgerRefresh {
  private listeners = new Set<() => void>();
  private current?: { keys: Set<string>; reads: Map<string, Read>; epoch: number; promise?: Promise<void> };
  private active = new Map<string, { label: string; read: Read }>();
  private state: RefreshSnapshot = { epoch: -1, revision: 0, busy: false, missing: [], values: {}, confirmed: false };
  month?: string;
  constructor(private session: Session, private scoped?: ScopedReads) {}
  reset() {
    this.current = undefined;
    this.active.clear();
    this.month = undefined;
    this.publish({ epoch: -1, revision: this.state.revision, busy: false, missing: [], values: {}, confirmed: false });
  }
  subscribe = (listener: () => void) => {
    this.listeners.add(listener);
    return () => { this.listeners.delete(listener); };
  };
  snapshot = () => this.state;
  private publish(value: RefreshSnapshot) {
    this.state = value;
    this.listeners.forEach(listener => listener());
  }
  watch(key: string, label: string, read: Read) {
    const entry = { label, read };
    this.active.set(key, entry);
    return () => { if (this.active.get(key) === entry) this.active.delete(key); };
  }
  forCreation = (record: LedgerCreationRecord) => {
    const body = JSON.parse(record.body) as TransactionInput | TransferInput;
    const walletIds = 'walletId' in body ? [body.walletId] : [body.sourceWalletId, body.destinationWalletId];
    const month = body.occurredOn.slice(0, 7);
    return this.refresh(record.key, {
      walletIds, months: [month], transactionId: record.path === transactionPath ? record.recordId : undefined,
      kind: record.path === transactionPath ? 'transaction' : 'transfer',
      reportPairs: 'walletId' in body ? [{ month, walletId: body.walletId }] : undefined,
    });
  };
  forSavings = (key: string, { goalId, walletId }: SavingsReceipt) => {
    const api = goalsApi(this.session);
    return this.refresh(key, { kind: 'savings', goalId, walletIds: [walletId], months: [] }, true,
      new Map<string, Read>([
        ['Mục tiêu', () => api.listGoals()],
        ['Mục tiêu (gồm lưu trữ)', () => api.listGoals(true)],
        ['Mục tiêu #' + goalId, () => api.getGoal(goalId)],
        ['Lịch sử mục tiêu #' + goalId, () => api.listGoalEntries(goalId)],
      ]));
  };
  refresh(key: string, scope: RefreshScope, confirmed = true, required: ReadonlyMap<string, Read> = new Map()) {
    const context = ledgerContext(this.session);
    const previous = this.current?.epoch === context.epoch ? this.current : undefined;
    if (previous?.keys.has(key)) return this.retry();
    const wallets = walletsApi(this.session), transactions = transactionsApi(this.session);
    const reads = new Map<string, Read>([['Ví', () => wallets.listWallets()]]);
    for (const id of new Set(scope.walletIds)) reads.set('Ví #' + id, () => wallets.getWallet(id));
    for (const month of new Set([...scope.months, ...(this.month ? [this.month] : [])])) {
      reads.set('Tổng quan ' + month, () => getOverview(this.session, month));
    }
    if (scope.transactionId) {
      const id = scope.transactionId;
      reads.set('Chi tiết #' + id, async () => {
        try { return await transactions.getTransaction(id); }
        catch (error) { if (error instanceof ClientError && error.status === 404) return null; throw error; }
      });
    }
    if (scope.kind === 'transaction') reads.set('Thu chi', () => transactions.listTransactions({ page: 0, size: 20 }));
    if (scope.kind === 'transfer') reads.set('Chuyển ví', async () => {
      const result = await transfersApi(this.session).listTransfers({ page: 0, size: 20 });
      return { ...result, items: result.items.map(record => ({ kind: 'TRANSFER' as const, record })) };
    });
    if (scope.kind === 'transaction' || scope.kind === 'transfer') reads.set('Hoạt động', () => listActivities(this.session, { page: 0, size: 20 }));
    const labels = new Set(reads.keys());
    for (const [key, entry] of this.active) {
      if (labels.has(entry.label)) {
        reads.delete(entry.label);
        reads.set(key, entry.read);
      }
    }
    for (const [label, read] of required) reads.set(label, read);
    for (const entry of this.scoped?.invalidate((query, active) =>
      query.owner === context.owner && query.epoch === context.epoch && refreshesQuery(scope, query, active)) ?? []) {
      // The first scoped GET already started. Subsequent attempts perform a new GET.
      let initial: Promise<unknown> | undefined = entry.promise;
      void initial.catch(() => {});
      reads.set(scopedLabel(entry.key), () => {
        const promise = initial;
        initial = undefined;
        return promise ?? entry.retry();
      });
    }
    const merged = new Map([...previous?.reads ?? [], ...reads]);
    this.current = { keys: new Set([...previous?.reads.size ? previous.keys : [], key]), reads: merged, epoch: context.epoch };
    this.publish({ epoch: context.epoch, revision: this.state.revision + 1, busy: true, missing: [...merged.keys()],
      values: {}, confirmed: confirmed || !!(previous?.reads.size && this.state.confirmed) });
    return this.retry();
  }
  retryScoped = (key: QueryKey, read: Read) => {
    const label = scopedLabel(key);
    if (this.session.state.user?.id !== key.owner || this.current?.epoch !== key.epoch || !this.current.reads.has(label)) return;
    if (!this.current.promise) this.current.reads.set(label, read);
    return this.retryOnly([label]);
  };
  retry = (): Promise<void> => this.retryOnly();
  private retryOnly(selected?: readonly string[]): Promise<void> {
    const context = ledgerContext(this.session);
    const current = this.current;
    if (!current || current.epoch !== context.epoch || current.reads.size === 0) return Promise.resolve();
    if (current.promise) return current.promise;
    const { reads } = current;
    const entries = [...reads].filter(([key]) => !selected || selected.includes(key));
    const promise = Promise.resolve().then(async () => {
      const values = { ...this.state.values };
      await Promise.all(entries.map(async ([key, read]) => {
        try {
          const value = await read();
          assertLedgerContext(this.session, context);
          if (this.current !== current) return;
          values[key] = value;
          reads.delete(key);
        } catch { /* preserve the exact read for retry */ }
      }));
      assertLedgerContext(this.session, context);
      if (this.current !== current) return this.retryOnly(selected);
      this.publish({ ...this.state, busy: false, missing: [...reads.keys()], values });
      if (entries.some(([key]) => reads.has(key))) throw new ClientError('transport', 'Còn dữ liệu cần tải lại.');
    });
    current.promise = promise;
    this.publish({ ...this.state, busy: true });
    void promise.finally(() => { current.promise = undefined; }).catch(() => {});
    return promise;
  }
}
export function transactionRefreshScope(before: TransactionResponse | undefined, after?: TransactionResponse, includeDetail = true): RefreshScope {
  const snapshots = [before, after].filter(record => record !== undefined);
  const pairs = snapshots.map(record => ({ month: record.occurredOn.slice(0, 7), walletId: record.walletId }));
  return {
    kind: 'transaction',
    walletIds: pairs.map(pair => pair.walletId),
    months: pairs.map(pair => pair.month),
    reportPairs: before ? pairs : undefined,
    transactionId: includeDetail ? (before ?? after)?.id : undefined,
  };
}
