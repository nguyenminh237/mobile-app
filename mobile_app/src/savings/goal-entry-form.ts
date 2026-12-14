import type { Goal, GoalEntryInput, WalletResponse } from '../api/contracts';
import { ledgerAmount, ledgerFields, ledgerNote } from '../transactions/ledger-validation';
import { activeSavings } from './goal-form';

export function goalActions(goal: Goal, wallet: WalletResponse) {
  const same = wallet.id === goal.walletId;
  const open = same && activeSavings(wallet);
  const active = goal.archivedAt === null;
  return { edit: active && open, allocate: active && open, release: active && open && goal.currentAmount !== '0',
    archive: active && same && goal.currentAmount === '0', restore: !active && open };
}

export function entryFields(input: GoalEntryInput) {
  const errors: Record<string, string> = {};
  const amount = input.amount.trim().replace(/^0+(?=\d)/, '');
  let note: string | null = null;
  try { ledgerAmount(amount); } catch { errors.amount = ledgerFields.amount; }
  try { note = ledgerNote(input.note ?? ''); } catch { errors.note = ledgerFields.note; }
  if (input.type !== 'ALLOCATE' && input.type !== 'RELEASE') errors.type = 'Chọn phân bổ hoặc rút.';
  return { errors, value: Object.keys(errors).length ? undefined : { type: input.type, amount, note } };
}

export function entryPreview(goal: Goal, wallet: WalletResponse, input: GoalEntryInput) {
  const available = BigInt(wallet.available), current = BigInt(goal.currentAmount), amount = BigInt(input.amount);
  const allocation = input.type === 'ALLOCATE';
  if (allocation ? amount > available : amount > current) return undefined;
  const delta = allocation ? amount : -amount;
  return { goal: (current + delta).toString(), available: (available - delta).toString(), balance: wallet.balance };
}
