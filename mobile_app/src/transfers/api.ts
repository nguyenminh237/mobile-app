import type { operations, TransferPage, TransferResponse } from '../api/contracts';
import type { Session } from '../auth/session';
import { withQuery } from '../api/query';
import { ClientError } from '../api/errors';
import { transferPath, type LedgerCreationRecord } from '../transactions/ledger-creation-store';
import { ledgerId } from '../transactions/ledger-validation';

export type TransferQuery = NonNullable<operations['listTransfers']['parameters']['query']>;
export function transfersApi(session: Session) {
  return {
    async createTransfer(record: LedgerCreationRecord) {
      if (record.path !== transferPath) throw new Error('Sai loại yêu cầu.');
      const value = await session.request<TransferResponse>({ operation: 'createTransfer', method: record.method,
        path: record.path, body: record.body, headers: { 'Idempotency-Key': record.key }, expectedStatus: 201 });
      try {
        ledgerId(value.id);
        if (!Number.isFinite(Date.parse(value.createdAt)) || Object.entries(JSON.parse(record.body)).some(
          ([key, item]) => (value[key as keyof TransferResponse] ?? null) !== item)) throw new Error();
        return value;
      } catch { throw new ClientError('transport', 'Biên nhận chuyển ví chưa hợp lệ.'); }
    },
    listTransfers: (query: TransferQuery = {}) => session.request<TransferPage>({
      operation: 'listTransfers', method: 'GET', path: withQuery(transferPath, query), expectedStatus: 200 }),
  };
}
