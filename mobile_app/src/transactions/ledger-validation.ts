import type { TransactionInput, TransferInput, WalletResponse } from '../api/contracts';

export const ledgerFields = {
  amount: 'Nhập số nguyên VND từ 1 đến 999.999.999.999.999.',
  occurredOn: 'Nhập ngày hợp lệ (YYYY-MM-DD), từ 1900-01-01 đến hôm nay tại Việt Nam.',
  note: 'Ghi chú tối đa 255 ký tự.',
};
export function ledgerId(value: unknown): string {
  if (typeof value !== 'string' || !/^[1-9][0-9]{0,18}$/.test(value) || BigInt(value) > 9223372036854775807n) {
    throw new Error('ID không hợp lệ.');
  }
  return value;
}
export function ledgerAmount(value: unknown): string {
  if (typeof value !== 'string' || !/^[1-9][0-9]{0,14}$/.test(value)) throw new Error(ledgerFields.amount);
  return value;
}
export function vietnamToday(now = new Date()): string {
  return new Date(now.getTime() + 7 * 60 * 60 * 1000).toISOString().slice(0, 10);
}
export function calendarDate(value: string, now = new Date()): string {
  const parsed = new Date(value + 'T00:00:00Z');
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value) || !Number.isFinite(parsed.getTime()) ||
    parsed.toISOString().slice(0, 10) !== value || value < '1900-01-01' || value > vietnamToday(now)) {
    throw new Error(ledgerFields.occurredOn);
  }
  return value;
}
export function ledgerNote(value: string): string | null {
  if (Array.from(value).length > 255) throw new Error(ledgerFields.note);
  return value.trim() || null;
}
function normalizeAmount(value: string) {
  return ledgerAmount(value.trim().replace(/^0+(?=\d)/, ''));
}
export function normalizeFields(input: { amount: string; occurredOn: string; note?: string | null }) {
  return { amount: normalizeAmount(input.amount),
    occurredOn: calendarDate(input.occurredOn.trim()), note: ledgerNote(input.note ?? '') };
}
export function availableError(amount: string, wallet: WalletResponse | undefined) {
  if (!wallet || wallet.closedAt !== null) return 'Chọn ví đang mở.';
  if (BigInt(amount) > BigInt(wallet.available)) return 'Số tiền vượt khả dụng.';
  return undefined;
}
export type LedgerFieldsValue = { amount: string; occurredOn: string; note: string };
export function validateFields(input: LedgerFieldsValue, wallet?: WalletResponse, checkBalance = false) {
  const errors: Record<string, string> = {};
  try {
    const amount = normalizeAmount(input.amount);
    if (checkBalance) {
      const error = availableError(amount, wallet);
      if (error) errors.amount = error;
    }
  } catch (error) { errors.amount = (error as Error).message; }
  try { calendarDate(input.occurredOn.trim()); } catch (error) { errors.occurredOn = (error as Error).message; }
  try { ledgerNote(input.note); } catch (error) { errors.note = (error as Error).message; }
  return errors;
}
export type TransactionTemplateFields = Omit<TransactionInput, 'source' | 'occurredOn'>;

function transactionTarget(input: TransactionTemplateFields) {
  if (input.type !== 'INCOME' && input.type !== 'EXPENSE') throw new Error('Chọn Thu hoặc Chi.');
  if (typeof input.categoryCode !== 'string' || !/^[A-Z][A-Z0-9_]{0,31}$/.test(input.categoryCode)) throw new Error('Chọn danh mục.');
  return { walletId: ledgerId(input.walletId), type: input.type, categoryCode: input.categoryCode };
}
export function normalizeTransactionTemplate(input: TransactionTemplateFields) {
  return { ...transactionTarget(input), amount: normalizeAmount(input.amount), note: ledgerNote(input.note ?? '') };
}
export function normalizeTransaction(input: Omit<TransactionInput, 'source'>, source: 'MANUAL' | 'VOICE' = 'MANUAL'): TransactionInput {
  return { ...transactionTarget(input), ...normalizeFields(input), source };
}
export function normalizeTransfer(input: TransferInput): TransferInput {
  const sourceWalletId = ledgerId(input.sourceWalletId), destinationWalletId = ledgerId(input.destinationWalletId);
  if (sourceWalletId === destinationWalletId) throw new Error('Ví nguồn và ví đích phải khác nhau.');
  return { sourceWalletId, destinationWalletId, ...normalizeFields(input) };
}
