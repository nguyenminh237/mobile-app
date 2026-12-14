import type { TransactionInput, TransferInput } from '../api/contracts';
import { ClientError, stale } from '../api/errors';
import type { Session } from '../auth/session';
import { transfersApi } from '../transfers/api';
import { transactionsApi } from './api';
import { LedgerCreationStore, transactionPath, transferPath, type CreationPath, type LedgerCreationRecord } from './ledger-creation-store';
import { ledgerId, normalizeTransaction, normalizeTransfer } from './ledger-validation';

export type LedgerContext = { owner: string; epoch: number };
export function ledgerContext(session: Session): LedgerContext {
  const user = session.state.user;
  if (session.state.phase !== 'ready' || !user) throw stale();
  return { owner: ledgerId(user.id), epoch: session.epoch };
}
export function assertLedgerContext(session: Session, context: LedgerContext) {
  session.assert(context.epoch);
  if (session.state.user?.id !== context.owner) throw stale();
}
export class LedgerCreation {
  private flight?: { epoch: number; signature: string; intent?: symbol; promise: Promise<string | undefined> };
  constructor(private session: Session, readonly store: LedgerCreationStore, private uuid: () => string,
    private synchronize: (record: LedgerCreationRecord) => Promise<void>, private changed: () => void = () => {}) {}
  createTransaction(input: Omit<TransactionInput, 'source'>) {
    return this.start(transactionPath, () => normalizeTransaction(input));
  }
  createVoiceTransaction(input: Omit<TransactionInput, 'source'>, intent?: symbol) {
    return this.start(transactionPath, () => normalizeTransaction(input, 'VOICE'), intent);
  }
  createTransfer(input: TransferInput, intent?: symbol) {
    return this.start(transferPath, () => normalizeTransfer(input), intent);
  }
  private start(path: CreationPath, normalize: () => TransactionInput | TransferInput, intent?: symbol) {
    let body: string;
    try { body = JSON.stringify(normalize()); } catch (error) { return Promise.reject(error); }
    return this.run(path + '\n' + body, intent, async (context, check) => {
      if (await this.store.read(context.owner)) throw new ClientError('storage', 'Hãy xử lý yêu cầu đã lưu trước khi tạo mới.');
      check();
      const record: LedgerCreationRecord = { schemaVersion: 1, environment: this.store.environment, ownerId: context.owner,
        key: this.uuid(), method: 'POST', path, body, state: 'pending' };
      await this.store.replace(context.owner, undefined, record, check);
      this.changed();
      return this.send(record, check);
    });
  }
  retry() {
    return this.run('retry', undefined, async (context, check) => {
      const record = await this.store.read(context.owner);
      check();
      if (!record) return;
      if (record.state === 'conflict') throw new ClientError('storage', 'Khóa yêu cầu bị xung đột. Cần đối chiếu giao dịch gốc.');
      return record.state === 'confirmed' ? this.finish(record, check) : this.send(record, check);
    });
  }
  private run(signature: string, intent: symbol | undefined,
    action: (context: LedgerContext, check: () => void) => Promise<string | undefined>) {
    const context = ledgerContext(this.session);
    if (this.flight?.epoch === context.epoch) {
      if (this.flight.signature === signature && this.flight.intent === intent) return this.flight.promise;
      return Promise.reject(new ClientError('storage', 'Đang xử lý một yêu cầu khác. Hãy xem yêu cầu đang chờ.'));
    }
    const check = () => assertLedgerContext(this.session, context);
    // Reserve the slot before storage or transport can start.
    const promise = Promise.resolve().then(() => action(context, check));
    this.flight = { epoch: context.epoch, signature, intent, promise };
    void promise.finally(() => {
      if (this.flight?.promise === promise) { this.flight = undefined; this.changed(); }
    }).catch(() => {});
    return promise;
  }
  private async send(record: LedgerCreationRecord, check: () => void) {
    let id: string;
    check();
    try {
      const value = record.path === transactionPath ? await transactionsApi(this.session).createTransaction(record)
        : await transfersApi(this.session).createTransfer(record);
      id = value.id;
    } catch (error) {
      check();
      if (error instanceof ClientError && error.kind === 'api') {
        if (error.code === 'IDEMPOTENCY_KEY_REUSED') {
          await this.store.replace(record.ownerId, record.key, { ...record, state: 'conflict' }, check);
        } else if ([400, 403, 404, 409, 422].includes(error.status)) {
          await this.store.replace(record.ownerId, record.key, null, check);
        }
      }
      throw error;
    }
    check();
    const confirmed: LedgerCreationRecord = { ...record, state: 'confirmed', recordId: id };
    await this.store.replace(record.ownerId, record.key, confirmed, check);
    this.changed();
    return this.finish(confirmed, check);
  }
  private async finish(record: LedgerCreationRecord, check: () => void) {
    check();
    await this.synchronize(record);
    await this.store.replace(record.ownerId, record.key, null, check);
    return record.recordId;
  }
}
