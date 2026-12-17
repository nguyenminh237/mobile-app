import type { WalletResponse } from '../api/contracts';

export function openWallets(wallets: readonly WalletResponse[]) {
  return wallets.filter(wallet => wallet.closedAt === null);
}

export function walletFilterOptions(wallets: readonly WalletResponse[] = [], includeClosed = false) {
  const eligible = includeClosed ? wallets : openWallets(wallets);
  return [{ value: '', label: 'Tất cả ví' }, ...eligible.map(wallet => ({
    value: wallet.id, label: wallet.name + (wallet.closedAt ? ' (đã đóng)' : ''),
  }))];
}

export function walletFilterId(wallets: readonly WalletResponse[] | undefined, walletId: string | undefined, includeClosed = false) {
  // A list that is loading is different from a loaded list without the selected wallet.
  return walletId && (!wallets || wallets.some(wallet => wallet.id === walletId && (includeClosed || wallet.closedAt === null)))
    ? walletId : undefined;
}
