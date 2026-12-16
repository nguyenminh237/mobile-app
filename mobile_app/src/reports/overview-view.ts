import type { OverviewResponse } from '../api/contracts';
import { openWallets } from '../wallets/wallet-choices';

export function overviewView({ totals, wallets, monthSummary, recentTransactions }: OverviewResponse) {
  const currentWallets = openWallets(wallets);
  const currentIds = new Set(currentWallets.map(wallet => wallet.id));
  return {
    totals, wallets: currentWallets, monthSummary,
    recentTransactions: recentTransactions.slice(0, 5).map(row => ({
      ...row, walletName: currentIds.has(row.walletId) ? row.walletName : undefined,
    })),
  };
}
