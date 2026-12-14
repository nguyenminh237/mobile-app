import type { GoalInput, WalletResponse } from '../api/contracts';
import { calendarDate, ledgerAmount, vietnamToday } from '../transactions/ledger-validation';

export type GoalFields = Omit<GoalInput, 'walletId'>;
const deadlineEnd = '2100-12-31';
export function goalFields(input: GoalFields, now = new Date(), stored = false) {
  const errors: Record<string, string> = {};
  const name = input.name.trim(), targetAmount = input.targetAmount.trim().replace(/^0+(?=\d)/, '');
  const deadline = input.deadline.trim();
  if (!name || Array.from(name).length > 100) errors.name = 'Nhập tên mục tiêu từ 1 đến 100 ký tự.';
  try { ledgerAmount(targetAmount); }
  catch { errors.targetAmount = 'Nhập số tiền đích nguyên dương, tối đa 15 chữ số.'; }
  try {
    calendarDate(deadline, new Date(deadlineEnd + 'T00:00:00Z'));
    if (!stored && deadline < vietnamToday(now)) throw new Error();
  } catch { errors.deadline = 'Nhập hạn YYYY-MM-DD từ hôm nay tại Việt Nam đến 2100-12-31.'; }
  return { errors, value: Object.keys(errors).length ? undefined : { name, targetAmount, deadline } };
}
export const activeSavings = (wallet: WalletResponse) => wallet.kind === 'SAVINGS' && wallet.closedAt === null;
export const goalWallets = (wallets: readonly WalletResponse[]) => wallets.filter(activeSavings);
export function walletFromReceipt(id: string | undefined, wallets: readonly WalletResponse[]) {
  return goalWallets(wallets).find(wallet => wallet.id === id)?.id;
}

export class WalletReturn {
  private draft?: { token: string; epoch: number; walletId?: string };
  begin(token: string, epoch: number) { this.draft = { token, epoch }; }
  clear() { this.draft = undefined; }
  matches(token: string, epoch: number) {
    return this.draft?.token === token && this.draft.epoch === epoch;
  }
  complete(token: string, epoch: number, walletId: string) {
    if (this.matches(token, epoch)) this.draft!.walletId = walletId;
  }
  take(token: string, epoch: number) {
    if (!this.matches(token, epoch)) return;
    const id = this.draft!.walletId;
    this.clear();
    return id;
  }
}
