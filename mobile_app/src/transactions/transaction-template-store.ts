import { ClientError, stale } from '../api/errors';
import type { Session } from '../auth/session';
import type { KeyValueStore } from '../auth/session-store';
import { ledgerId, normalizeTransactionTemplate, type TransactionTemplateFields } from './ledger-validation';

export type TransactionTemplate = ReturnType<typeof normalizeTransactionTemplate> & { id: string };
const removedTemplate = 'null';

export class TransactionTemplateStore {
  private queue: Promise<unknown> = Promise.resolve();

  constructor(private storage: KeyValueStore, private environment: string,
    private session: Pick<Session, 'state' | 'epoch' | 'assert'>) {}

  private scoped<T>(action: (prefix: string, check: () => void) => Promise<T>) {
    const { state, epoch } = this.session;
    if (state.phase !== 'ready' || !state.user) return Promise.reject(stale());
    const owner = state.user.id;
    const check = () => this.session.assert(epoch);
    const next = this.queue.then(async () => {
      check();
      const result = await action(`dacn2.transaction-templates.v1.${this.environment}.${ledgerId(owner)}.`, check);
      check();
      return result;
    });
    this.queue = next.catch(() => {});
    return next;
  }

  private async read(prefix: string, check: () => void) {
    const templates: TransactionTemplate[] = [];
    // One entry per template keeps SecureStore values small and lets an append use a single write.
    for (let index = 1; ; index++) {
      const id = String(index);
      let raw: string | null;
      try {
        raw = await this.storage.getItem(prefix + id);
        if (raw !== null && raw !== removedTemplate) {
          templates.push({ id, ...normalizeTransactionTemplate(JSON.parse(raw)) });
        }
      } catch {
        throw new ClientError('storage', 'Không đọc được mẫu giao dịch đã lưu.');
      }
      check();
      if (raw === null) return { templates, nextId: id };
    }
  }

  list() {
    return this.scoped(async (prefix, check) => (await this.read(prefix, check)).templates.reverse());
  }

  save(input: TransactionTemplateFields) {
    return this.scoped(async (prefix, check) => {
      const template = normalizeTransactionTemplate(input);
      const raw = JSON.stringify(template);
      const { templates, nextId } = await this.read(prefix, check);
      if (templates.some(({ id: _id, ...fields }) => JSON.stringify(fields) === raw)) return;
      try {
        await this.storage.setItem(prefix + nextId, raw);
      } catch {
        throw new ClientError('storage', 'Chưa lưu được mẫu giao dịch. Vui lòng thử lại.');
      }
    });
  }

  remove(id: string) {
    return this.scoped(async (prefix, check) => {
      const key = prefix + ledgerId(id);
      try {
        const raw = await this.storage.getItem(key);
        check();
        if (raw === null || raw === removedTemplate) return;
        // Replace the data in one write and keep the slot so later IDs remain reachable.
        await this.storage.setItem(key, removedTemplate);
      } catch {
        check();
        throw new ClientError('storage', 'Chưa xóa được mẫu giao dịch. Vui lòng thử lại.');
      }
    });
  }
}
