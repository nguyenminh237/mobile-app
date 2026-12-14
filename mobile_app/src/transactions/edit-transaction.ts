import type { TransactionResponse, TransactionUpdateInput, WalletResponse } from '../api/contracts';
import { ClientError, stale } from '../api/errors';
import type { Session } from '../auth/session';
import { walletsApi } from '../wallets/api';
import { transactionsApi } from './api';
import { assertLedgerContext, ledgerContext } from './ledger-creation';
import { LedgerRefresh, transactionRefreshScope } from './ledger-refresh';

export type EditInput = Omit<TransactionUpdateInput, 'version'>;
type Outcome =
  | { state: 'saved'; deleted: boolean; current: TransactionResponse | null; readError?: unknown }
  | { state: 'review' | 'rejected'; current: TransactionResponse | null; wallets: WalletResponse[]; error: unknown };
export class TransactionEdit {
  private writing = false;
  private sequence = 0;
  constructor(private session: Session, private refresh: LedgerRefresh) {}
  async reconcile(snapshot: TransactionResponse, target: string, error: unknown): Promise<Outcome> {
    const context = ledgerContext(this.session);
    const api = transactionsApi(this.session);
    const current = await api.getTransaction(snapshot.id).catch(error => {
      if (error instanceof ClientError && error.status === 404) return null;
      throw error;
    });
    const ids = new Set([snapshot.walletId, target, ...(current ? [current.walletId] : [])]);
    const wallets = await Promise.all([...ids].map(id => walletsApi(this.session).getWallet(id)));
    assertLedgerContext(this.session, context);
    const review = !(error instanceof ClientError) || error.kind !== 'api' || error.status >= 500 ||
      error.code === 'STALE_RESOURCE' || error.status === 404;
    if (review) {
      await this.refresh.refresh('reconcile:' + context.epoch + ':' + ++this.sequence,
        transactionRefreshScope(snapshot, current ?? undefined, false), false).catch(() => {});
      assertLedgerContext(this.session, context);
    }
    return { state: review ? 'review' : 'rejected', current, wallets, error };
  }
  async write(snapshot: TransactionResponse, input?: EditInput): Promise<Outcome> {
    const context = ledgerContext(this.session);
    if (this.writing) throw stale();
    this.writing = true;
    try {
      const api = transactionsApi(this.session);
      let result: TransactionResponse | null;
      try {
        if (input) result = await api.updateTransaction(snapshot, input);
        else { await api.deleteTransaction(snapshot); result = null; }
      } catch (error) {
        assertLedgerContext(this.session, context);
        return await this.reconcile(snapshot, input?.walletId ?? snapshot.walletId, error);
      }
      assertLedgerContext(this.session, context);
      const scope = transactionRefreshScope(snapshot, result ?? undefined, !!result);
      let readError: unknown;
      try { await this.refresh.refresh('edit:' + context.epoch + ':' + ++this.sequence, scope); }
      catch (error) { readError = error; }
      assertLedgerContext(this.session, context);
      const values = this.refresh.snapshot().values;
      const detailKey = 'Chi tiết #' + snapshot.id;
      const current = detailKey in values ? values[detailKey] as TransactionResponse | null : result;
      return { state: 'saved', deleted: input === undefined, current, readError };
    } finally { this.writing = false; }
  }
}
