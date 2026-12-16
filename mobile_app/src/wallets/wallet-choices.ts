import type { WalletResponse } from '../api/contracts';

export function openWallets(wallets: readonly WalletResponse[]) {
  return wallets.filter(wallet => wallet.closedAt === null);
}

export function walletFilterOptions(wallets: readonly WalletResponse[] = []) {
  return [{ value: '', label: 'Tất cả ví' }, ...openWallets(wallets).map(wallet => ({
    value: wallet.id, label: wallet.name,
  }))];
}

export function activeWalletFilter(wallets: readonly WalletResponse[] | undefined, walletId: string | undefined) {
  // A list that is loading is different from a loaded list without the selected wallet.
  return walletId && (!wallets || wallets.some(wallet => wallet.id === walletId && wallet.closedAt === null))
    ? walletId : undefined;
}
