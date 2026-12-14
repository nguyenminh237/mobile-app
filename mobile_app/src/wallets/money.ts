export function formatVnd(value: string): string {
  return BigInt(value).toString().replace(/\B(?=(\d{3})+(?!\d))/g, '.') + ' VND';
}
export function totalBalance(items: readonly { balance: string }[]): string {
  return items.reduce((total, wallet) => total + BigInt(wallet.balance), 0n).toString();
}
