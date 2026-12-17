import { reportMonth } from '../reports/monthly-view';
import type { TransactionQuery } from './api';
import { calendarDate, ledgerId, vietnamToday } from './ledger-validation';

export type LedgerFilters = { walletId?: string; from?: string; to?: string };

export type HistoryParams = { month?: string; allTime?: string; walletId?: string; categoryCode?: string; categoryLabel?: string };

export function expenseHistoryParams(month: string, category: { categoryCode: string; label: string }, walletId?: string | null): HistoryParams {
  return { month, categoryCode: category.categoryCode, categoryLabel: category.label, walletId: walletId || undefined };
}

export function historyFilters(params: HistoryParams, today = vietnamToday()): { month: string; filters: TransactionQuery } {
  let month = today.slice(0, 7), walletId: string | undefined;
  if (params.allTime === 'true') month = '';
  else if (typeof params.month === 'string') {
    try { month = reportMonth(params.month); } catch { /* Use the current month for an invalid route parameter. */ }
  }
  if (params.walletId) {
    try { walletId = ledgerId(params.walletId); } catch { /* Ignore a malformed wallet identifier. */ }
  }
  const categoryCode = typeof params.categoryCode === 'string' && params.categoryCode.length > 0 && Array.from(params.categoryCode).length <= 40
    ? params.categoryCode : undefined;
  return { month, filters: { walletId, categoryCode, type: categoryCode ? 'EXPENSE' : undefined } };
}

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
