import type { VoiceDraft } from '../api/contracts';
import { calendarDate, ledgerAmount, ledgerId, ledgerNote } from '../transactions/ledger-validation';

const uuid = /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i;
const category = /^[A-Z][A-Z0-9_]{0,31}$/;
const record = (value: unknown): value is Record<string, unknown> =>
  !!value && typeof value === 'object' && !Array.isArray(value);
const strings = (value: unknown): value is string[] => Array.isArray(value) && value.every(item => typeof item === 'string');

export function readVoiceDraft(value: unknown): VoiceDraft {
  const invalid = () => new Error('Phản hồi bản nháp không hợp lệ.');
  if (!record(value) || typeof value.draftId !== 'string' || !uuid.test(value.draftId) ||
    typeof value.transcript !== 'string' || !strings(value.warnings) || !strings(value.missingFields) ||
    (value.status !== 'READY' && value.status !== 'NEEDS_INPUT' && value.status !== 'UNSUPPORTED')) throw invalid();
  const ready = value.status === 'READY';
  if (ready && value.missingFields.length) throw invalid();
  if (value.actionType === 'UNKNOWN') {
    if (ready || value.transaction !== null || value.transfer !== null) throw invalid();
  } else {
    const transfer = value.actionType === 'TRANSFER';
    if (!transfer && value.actionType !== 'INCOME' && value.actionType !== 'EXPENSE') throw invalid();
    const fields = transfer ? value.transfer : value.transaction;
    if (!record(fields) || (transfer ? value.transaction : value.transfer) !== null) throw invalid();
    const required = transfer ? ['sourceWalletId', 'destinationWalletId', 'amount', 'occurredOn']
      : ['walletId', 'categoryCode', 'amount', 'occurredOn'];
    for (const field of required) {
      const entry = fields[field];
      if (entry === null && !ready) continue;
      if (typeof entry !== 'string') throw invalid();
      if (field === 'amount') ledgerAmount(entry);
      else if (field === 'occurredOn') calendarDate(entry);
      else if (field === 'categoryCode') { if (!category.test(entry)) throw invalid(); }
      else ledgerId(entry);
    }
    if (fields.note !== null) {
      if (typeof fields.note !== 'string') throw invalid();
      ledgerNote(fields.note);
    }
  }
  return value as VoiceDraft;
}
