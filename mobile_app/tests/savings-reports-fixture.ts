import type { Goal, GoalEntry, MonthlyReport, OverviewResponse, WalletResponse } from '../src/api/contracts';
import { dateTime, row } from './ledger-fixture';
import { wallet } from './helpers';
export { deferred, json, MemoryStore, apiError, tokens } from './helpers';
export { ledgerSession, uuid, page } from './ledger-fixture';

export const owner = '1', otherOwner = '2';
export const origin = 'http://localhost:18083', otherOrigin = 'http://localhost:18084';
export const month = '2024-02', otherMonth = '2024-03';
export const regular = wallet('1');
export const saving: WalletResponse = { ...wallet('9007199254740993'), kind: 'SAVINGS', name: 'Ví tiết kiệm', openingBalance: '100000', balance: '100000', available: '100000' };
export const closed: WalletResponse = { ...saving, id: '9007199254740994', closedAt: dateTime, balance: '0', available: '0' };
export const goal: Goal = {
  id: '9007199254740995', walletId: saving.id, walletName: saving.name, name: 'Máy tính',
  targetAmount: '100000', currentAmount: '0', remainingAmount: '100000', availableInWallet: '100000',
  deadline: '2099-12-31', status: 'ACTIVE', progressPercent: 0, archivedAt: null, version: 0,
  createdAt: dateTime, updatedAt: dateTime,
};
export const entry: GoalEntry = {
  id: '9007199254740996', goalId: goal.id, walletId: saving.id, amount: '30000', type: 'ALLOCATE',
  note: 'Tiền dành riêng', createdAt: dateTime,
};
export const report: MonthlyReport = { month, walletId: null, income: '0', expense: '9007199254740999',
  net: '-9007199254740999', expenseByCategory: [{ categoryCode: 'FOOD', label: 'Ăn uống (cũ)', amount: '3002399751580333', percentage: 33.33 }] };
export const overview: OverviewResponse = {
  totals: { balance: '9007199254740999', allocated: '30000', available: '9007199254710999', currency: 'VND' },
  wallets: [regular, saving, closed], monthSummary: report,
  recentTransactions: [{ ...row, id: closed.id, occurredOn: otherMonth + '-01' }, row, { ...row, id: saving.id }],
};
