import type { operations, TransactionPage, TransactionResponse, TransactionUpdateInput } from '../api/contracts';
import type { Session } from '../auth/session';
import { withQuery } from '../api/query';
import { ClientError } from '../api/errors';
import { transactionPath, type LedgerCreationRecord } from './ledger-creation-store';
import { ledgerId } from './ledger-validation';

export type TransactionQuery = NonNullable<operations['listTransactions']['parameters']['query']>;
function receipt(data: TransactionResponse, expected: Partial<TransactionResponse>): TransactionResponse {
  try {
    ledgerId(data.id);
    if (!Number.isSafeInteger(data.version) || data.version < 0 ||
      typeof data.walletName !== 'string' || typeof data.categoryLabel !== 'string' ||
      !Number.isFinite(Date.parse(data.createdAt)) || !Number.isFinite(Date.parse(data.updatedAt)) ||
      Object.entries(expected).some(([key, value]) => (data[key as keyof TransactionResponse] ?? null) !== value)) throw new Error();
    return data;
  } catch {
    throw new ClientError('transport', 'Biên nhận thu/chi chưa hợp lệ.');
  }
}
export function transactionsApi(session: Session) {
  return {
    async createTransaction(record: LedgerCreationRecord) {
      if (record.path !== transactionPath) throw new Error('Sai loại yêu cầu.');
      const value = await session.request<TransactionResponse>({ operation: 'createTransaction', method: record.method,
        path: record.path, body: record.body, headers: { 'Idempotency-Key': record.key }, expectedStatus: 201 });
      return receipt(value, JSON.parse(record.body));
    },
    listTransactions: (query: TransactionQuery = {}) => session.request<TransactionPage>({
      operation: 'listTransactions', method: 'GET', path: withQuery(transactionPath, query), expectedStatus: 200 }),
    getTransaction: (id: string) => session.request<TransactionResponse>({
      operation: 'getTransaction', method: 'GET', path: transactionPath + '/' + ledgerId(id), expectedStatus: 200 }),
    async updateTransaction(snapshot: TransactionResponse, input: Omit<TransactionUpdateInput, 'version'>) {
      const value = await session.request<TransactionResponse>({ operation: 'updateTransaction', method: 'PATCH',
        path: transactionPath + '/' + ledgerId(snapshot.id),
        body: JSON.stringify({ ...input, version: snapshot.version }), expectedStatus: 200 });
      return receipt(value, { ...input, id: snapshot.id, source: snapshot.source });
    },
    deleteTransaction: (snapshot: TransactionResponse) => session.request<void>({
      operation: 'deleteTransaction', method: 'DELETE', expectedStatus: 204,
      path: withQuery(transactionPath + '/' + ledgerId(snapshot.id), { version: snapshot.version }) }),
  };
}
