import type { OverviewResponse } from '../api/contracts';

export function overviewView({ totals, wallets, monthSummary, recentTransactions }: OverviewResponse) {
  return { totals, wallets, monthSummary, recentTransactions: recentTransactions.slice(0, 5) };
}
