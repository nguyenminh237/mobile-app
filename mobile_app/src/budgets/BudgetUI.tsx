import { Pressable, Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import type { MonthlyBudget } from '../api/contracts';
import { useApp } from '../components/AppProvider';
import { FinanceButton, FinanceNote, finance, formatDong, negative, positive } from '../components/FinanceUI';
import { useScopedRead } from '../components/useLedgerRead';
import { ReadFeedback } from '../savings/GoalUI';
import { calendarDate, ledgerAmount } from '../transactions/ledger-validation';
import { expenseHistoryParams } from '../transactions/filters';
import { budgetsApi } from './api';

export function useBudgets(month: string) {
  const { session } = useApp();
  return useScopedRead('budgets', [month], () => budgetsApi(session).list(month), !!month);
}

export function budgetBalance(remaining: bigint) {
  return remaining < 0n ? `Vượt ${formatDong((-remaining).toString())}` : `Còn ${formatDong(remaining.toString())}`;
}

export function BudgetRow({ budget, month }: { budget: MonthlyBudget; month: string }) {
  const router = useRouter(), balance = BigInt(budget.remaining);
  return <Pressable accessibilityRole="button" style={[finance.card, { padding: 12, gap: 4 }]}
    onPress={() => router.push({ pathname: '/transactions', params: expenseHistoryParams(month,
      { categoryCode: budget.categoryCode, label: budget.categoryLabel }) })}>
    <View style={finance.row}>
      <Text style={[finance.body, { flex: 1, fontWeight: '700' }]}>{budget.categoryLabel}</Text>
      <Text style={[finance.body, { color: balance < 0n ? negative : positive }]}>{budgetBalance(balance)}</Text>
    </View>
    <Text style={finance.caption}>Đã chi {formatDong(budget.spent)} / {formatDong(budget.limit)}</Text>
  </Pressable>;
}

export function BudgetOverview({ month }: { month: string }) {
  const router = useRouter(), read = useBudgets(month);
  return <View style={{ gap: 8 }}>
    <Text accessibilityRole="header" style={finance.title}>Ngân sách tháng</Text>
    <ReadFeedback read={read} name="ngân sách">
      {read.data?.items.slice(0, 3).map(budget => <BudgetRow key={budget.categoryCode} budget={budget} month={month} />)}
    </ReadFeedback>
    <FinanceButton compact variant="outline" title={read.data?.items.length === 0 ? 'Đặt ngân sách' : 'Quản lý ngân sách'}
      onPress={() => router.push({ pathname: '/budgets', params: { month } })} />
  </View>;
}

export function BudgetPreview({ amount, date, category }: { amount: string; date: string; category: string }) {
  let month = '', value = 0n;
  try {
    value = BigInt(ledgerAmount(amount.trim().replace(/^0+(?=\d)/, '')));
    month = calendarDate(date.trim()).slice(0, 7);
  } catch { /* A projection is only available for a valid draft. */ }
  const read = useBudgets(category ? month : '');
  const budget = read.data?.items.find(item => item.categoryCode === category);
  return budget && !read.loading && !read.error
    ? <FinanceNote>Sau khoản chi này, ngân sách {budget.categoryLabel} {budgetBalance(BigInt(budget.remaining) - value).toLowerCase()}.</FinanceNote>
    : null;
}
