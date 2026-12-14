import type { MonthlyReport } from '../api/contracts';

export function reportMonth(month: string) {
  if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(month) || month.startsWith('0000')) throw new Error('Nhập tháng theo YYYY-MM.');
  return month;
}
export function monthlyView({ month, walletId, income, expense, net, expenseByCategory }: MonthlyReport) {
  return { totals: { month, income, expense, net }, walletId, categories: expenseByCategory, empty: income === '0' && expense === '0' };
}
