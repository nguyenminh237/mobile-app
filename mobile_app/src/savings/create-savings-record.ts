import type { GoalEntryInput, GoalInput } from '../api/contracts';
import { ClientError } from '../api/errors';
import type { Session } from '../auth/session';
import { assertLedgerContext, ledgerContext, type LedgerContext } from '../transactions/ledger-creation';
import { ledgerId } from '../transactions/ledger-validation';
import { entryFields } from './goal-entry-form';
import { goalFields } from './goal-form';
import { entriesPath, goalsApi, goalsPath } from './goals-api';
import { type PendingSavingsWrite, type SavingsReceipt, SavingsWriteStore } from './savings-write-store';

function fieldsError(errors: Record<string, string>) {
  return new ClientError('api', 'Kiểm tra các trường đã nhập.', 400, {
    code: 'INVALID_REQUEST', message: 'Kiểm tra các trường đã nhập.', traceId: '',
    fieldErrors: Object.entries(errors).map(([field, message]) => ({ field, code: 'INVALID_REQUEST', message })),
  });
}

export class SavingsCreation {
  private flight?: { epoch: number; promise: Promise<SavingsReceipt | undefined> };
  constructor(private session: Session, readonly store: SavingsWriteStore, private uuid: () => string,
    private synchronize: (record: PendingSavingsWrite) => Promise<void>, private changed: () => void = () => {}) {}
  createGoal(input: GoalInput) {
    return this.start(goalsPath, () => {
      const { value, errors } = goalFields(input);
      if (!value) throw fieldsError(errors);
      return { walletId: ledgerId(input.walletId), ...value };
    });
  }
  createEntry(goalId: string, input: GoalEntryInput) {
    return this.start(entriesPath(goalId), () => {
      const { value, errors } = entryFields(input);
      if (!value) throw fieldsError(errors);
      return value;
    });
  }
  private start(path: string, normalize: () => GoalInput | GoalEntryInput) {
    return this.run(async (context, check) => {
      const body = JSON.stringify(normalize());
      if (await this.store.read(context.owner)) throw new ClientError('storage', 'Hãy xử lý yêu cầu tiết kiệm đã lưu trước khi gửi mới.');
      check();
      const record: PendingSavingsWrite = { origin: this.store.origin, owner: context.owner, key: this.uuid(),
        method: 'POST', path, body, state: 'pending' };
      await this.store.replace(context.owner, undefined, record, check);
      return this.send(record, check);
    });
  }
  retry() {
    return this.run(async (context, check) => {
      const record = await this.store.read(context.owner);
      check();
      if (!record) return;
      if (record.state === 'conflict') throw new ClientError('storage', 'Khóa yêu cầu bị xung đột. Cần đối chiếu yêu cầu gốc.');
      return record.state === 'confirmed' ? this.finish(record, check) : this.send(record, check);
    });
  }
  private run(action: (context: LedgerContext, check: () => void) => Promise<SavingsReceipt | undefined>) {
    const context = ledgerContext(this.session);
    if (this.flight?.epoch === context.epoch) return this.flight.promise;
    const check = () => assertLedgerContext(this.session, context);
    const promise = Promise.resolve().then(() => action(context, check));
    this.flight = { epoch: context.epoch, promise };
    void promise.finally(() => {
      if (this.flight?.promise === promise) { this.flight = undefined; this.changed(); }
    }).catch(() => {});
    return promise;
  }
  private async send(record: PendingSavingsWrite, check: () => void) {
    const api = goalsApi(this.session);
    let receipt: SavingsReceipt;
    check();
    try {
      if (record.path === goalsPath) {
        const goal = await api.createGoal(record);
        if (goal.walletId !== JSON.parse(record.body).walletId) throw new Error('Ví trong biên nhận không khớp.');
        receipt = { goalId: ledgerId(goal.id), walletId: ledgerId(goal.walletId) };
      } else {
        const entry = await api.createGoalEntry(record);
        if (record.path !== entriesPath(entry.goalId)) throw new Error('Mục tiêu trong biên nhận không khớp.');
        receipt = { goalId: ledgerId(entry.goalId), walletId: ledgerId(entry.walletId), entryId: ledgerId(entry.id) };
      }
    } catch (error) {
      check();
      if (error instanceof ClientError && error.kind === 'api') {
        if (error.code === 'IDEMPOTENCY_KEY_REUSED') {
          await this.store.replace(record.owner, record.key, { ...record, state: 'conflict' }, check);
        } else if ([400, 403, 404, 409, 422].includes(error.status)) {
          await this.store.replace(record.owner, record.key, null, check);
        }
      }
      throw error;
    }
    check();
    const confirmed = { ...record, state: 'confirmed', receipt } as const;
    await this.store.replace(record.owner, record.key, confirmed, check);
    this.changed();
    return this.finish(confirmed, check);
  }
  private async finish(record: PendingSavingsWrite, check: () => void) {
    check();
    await this.synchronize(record);
    await this.store.replace(record.owner, record.key, null, check);
    return record.receipt;
  }
}
