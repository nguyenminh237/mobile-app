import { calendarDate, ledgerId } from './ledger-validation';

export type LedgerFilters = { walletId?: string; from?: string; to?: string };

export function monthRange(month: string) {
  const [year, number] = month.split('-').map(Number);
  const end = new Date(0);
  end.setUTCFullYear(year, number, 0);
  return { from: month + '-01', to: month + '-' + end.getUTCDate() };
}
export function normalizeFilters<T extends LedgerFilters>(input: T): T {
  const from = input.from?.trim(), to = input.to?.trim();
  if (from) calendarDate(from);
  if (to) calendarDate(to);
  if (from && to && from > to) throw new Error('Ngày bắt đầu phải trước hoặc bằng ngày kết thúc.');
  return { ...input, walletId: input.walletId ? ledgerId(input.walletId) : undefined, from: from || undefined, to: to || undefined };
}
