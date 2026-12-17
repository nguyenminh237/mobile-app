import { SafeAreaView } from 'react-native-safe-area-context';
import { useState } from 'react';
import { ScrollView, Pressable, StyleSheet, Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { LinearGradient } from 'expo-linear-gradient';
import { useApp } from '../components/AppProvider';
import { useScopedRead } from '../components/useLedgerRead';
import { LedgerPendingAction } from '../components/LedgerPendingAction';
import { useLedgerPending, useLedgerRefresh } from '../components/useLedgerPending';
import { SavingsPendingAction, useSavingsPending } from '../savings/SavingsPendingAction';
import { dateLabel } from '../components/LedgerUI';
import { Notice, viewport, colors } from '../components/ui';
import { FinanceButton, FinanceIcon, FinanceTabs, finance, formatDong, goalIllustration, negative, positive } from '../components/FinanceUI';
import { ReadFeedback } from '../savings/GoalUI';
import { goalsApi } from '../savings/goals-api';
import { vietnamToday } from '../transactions/ledger-validation';
import { getOverview } from '../activities/overview-api';
import { overviewView } from '../reports/overview-view';
import { MonthSelector, MonthTotals } from '../reports/ReportUI';
import { BudgetOverview } from '../budgets/BudgetUI';
import { useRecurring } from '../recurring/useRecurring';

const progressFormat = new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 });
const dateFormat = new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh', day: 'numeric', month: 'long', year: 'numeric' });

export default function Overview() {
  const { session, state } = useApp(), router = useRouter();
  const [month, setMonth] = useState(() => vietnamToday().slice(0, 7));
  const [showNotifications, setShowNotifications] = useState(false);
  const pending = useLedgerPending(), savingsPending = useSavingsPending(), refresh = useLedgerRefresh();
  const read = useScopedRead('overview', [month], () => getOverview(session, month));
  const goals = useScopedRead('goals', [false], () => goalsApi(session).listGoals());
  const recurring = useRecurring();
  const dueCount = recurring.data?.occurrences.filter(item => item.due).length ?? 0;
  const view = read.data && overviewView(read.data);
  const goal = goals.data?.items[0];
  return <SafeAreaView style={viewport.surface}>
    <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, layout.content]}>
      <View style={[finance.row, { minHeight: 50, gap: 14 }]}>
        <View style={{ width: 50, height: 50, borderRadius: 25, backgroundColor: '#def2ef', alignItems: 'center', justifyContent: 'center' }}>
          <FinanceIcon name="profile" />
        </View>
        <View style={{ flex: 1 }}>
          <Text accessibilityRole="header" style={[finance.title, { fontSize: 21 }]}>Xin chào, {state.user?.displayName}</Text>
          <Text style={finance.caption}>{dateFormat.format(new Date())}</Text>
        </View>
        <Pressable accessibilityRole="button" accessibilityLabel="Thông báo" accessibilityState={{ expanded: showNotifications }}
          style={finance.headerAction} onPress={() => setShowNotifications(value => !value)}><FinanceIcon name="notification" /></Pressable>
      </View>
      {showNotifications && <View style={[finance.card, { padding: 14, gap: 10 }]}>
        <Text accessibilityRole="header" style={finance.title}>Thông báo</Text>
        <LedgerPendingAction pending={pending} />
        <SavingsPendingAction pending={savingsPending} />
        {pending.loading || savingsPending.loading ? <Notice>Đang đọc yêu cầu đã lưu…</Notice>
          : !pending.record && !pending.error && !savingsPending.record && !savingsPending.error && !refresh?.missing.length
            ? <Text style={finance.body}>Chưa có thông báo giao dịch.</Text> : null}
      </View>}
      <ReadFeedback read={read} name="tổng quan">
        {view && <LinearGradient colors={['#008f83', '#00796f']} start={{ x: 0, y: 0 }} end={{ x: 1, y: 0 }}
          style={{ borderRadius: 16, gap: 10, paddingHorizontal: 20, paddingVertical: 12 }}>
          <View style={[finance.row, layout.sectionHeading]}>
            <Text style={layout.balanceLabel}>Số dư hiện tại</Text>
            <Pressable accessibilityRole="button" onPress={() => router.dismissTo('/wallets')} style={layout.link}>
              <Text style={[layout.linkText, { color: 'white' }]}>Xem các ví</Text>
            </Pressable>
          </View>
          <Text style={{ color: 'white', fontWeight: '700', fontSize: 34 }}>{formatDong(view.totals.balance)}</Text>
          <View style={{ borderTopWidth: 1, borderTopColor: 'rgba(255,255,255,0.42)', paddingTop: 10, flexDirection: 'row' }}>
            {([{ label: 'Đã phân bổ', value: view.totals.allocated, icon: 'layers' },
              { label: 'Khả dụng', value: view.totals.available, icon: 'balance-coins' }] as const).map((item, index) =>
              <View key={item.label} style={[finance.row, { flex: 1, borderLeftWidth: index ? 1 : 0, paddingLeft: index ? 12 : 0,
                paddingRight: 8, borderColor: 'rgba(255,255,255,0.42)' }]}>
                <FinanceIcon name={item.icon} /><View style={{ flex: 1 }}>
                  <Text style={{ color: 'white', fontSize: 14 }}>{item.label}</Text>
                  <Text style={{ color: 'white', fontSize: 18, fontWeight: '700' }}>{formatDong(item.value)}</Text>
                </View>
              </View>)}
          </View>
        </LinearGradient>}
      </ReadFeedback>
      <View style={{ gap: 8 }}>
        <FinanceButton compact icon="plus" title="Thêm giao dịch" onPress={() => router.push('/transactions/new')} />
        <View style={layout.quickActions}>
          <FinanceButton compact wide variant="tint" icon="voice-mic" title="Giọng nói" onPress={() => router.push('/voice')} />
          <FinanceButton compact wide variant="tint" icon="preview-wallet" title="Chuyển ví" onPress={() => router.push('/transfers/new')} />
        </View>
      </View>
      <View style={[finance.card, layout.section]}>
        <View style={[finance.row, layout.sectionHeading]}>
          <Text accessibilityRole="header" style={layout.sectionTitle}>Thu chi theo tháng</Text>
          <Pressable accessibilityRole="button" onPress={() => router.push({ pathname: '/reports', params: { month } })}
            style={[finance.row, layout.link]}>
            <Text style={layout.linkText}>Báo cáo</Text><FinanceIcon name="section-next" />
          </Pressable>
        </View>
        <MonthSelector compact month={month} onSelect={setMonth} />
        {view && <MonthTotals dashboard summary={view.monthSummary} />}
      </View>
      {view && <View style={[finance.card, layout.section]}>
        <View style={[finance.row, layout.sectionHeading]}>
          <Text accessibilityRole="header" style={layout.sectionTitle}>Giao dịch gần đây</Text>
          <Pressable accessibilityRole="button" onPress={() => router.push({ pathname: '/transactions', params: { allTime: 'true' } })}
            style={[finance.row, layout.link]}>
            <Text style={layout.linkText}>Xem tất cả</Text><FinanceIcon name="section-next" />
          </Pressable>
        </View>
        {!view.recentTransactions.length && <Text style={finance.caption}>Chưa có khoản thu hoặc chi.</Text>}
        {view.recentTransactions.slice(0, 3).map(row => {
          const expense = row.type === 'EXPENSE';
          return <Pressable key={row.id} accessibilityRole="button" style={[finance.row, layout.transaction]}
            onPress={() => router.push({ pathname: '/transactions/[id]', params: { id: row.id } })}>
            <View style={{ width: 48, height: 44, borderRadius: 12, backgroundColor: expense ? '#ffefed' : '#e8f5eb', alignItems: 'center', justifyContent: 'center' }}>
              <FinanceIcon name={expense ? row.categoryCode === 'FOOD' ? 'food' : 'down' : 'briefcase'} />
            </View>
            <View style={{ flex: 1 }}><Text style={finance.body} numberOfLines={2}>{row.note || row.categoryLabel}</Text>
              <Text style={finance.caption} numberOfLines={2}>{[dateLabel(row.occurredOn), row.walletName].filter(Boolean).join(' · ')}</Text></View>
            <Text style={[finance.body, layout.transactionAmount, { color: expense ? negative : positive }]}>{(expense ? '−' : '+') + formatDong(row.amount)}</Text>
          </Pressable>;
        })}
      </View>}
      <BudgetOverview month={month} />
      <FinanceButton compact variant="outline" title={dueCount ? `Khoản chi định kỳ · ${dueCount} đến hạn` : 'Khoản chi định kỳ'}
        onPress={() => router.push('/recurring')} />
      {goal && <Pressable accessibilityRole="button" accessibilityLabel={'Xem ' + goal.name}
        onPress={() => router.push({ pathname: '/goals/[id]', params: { id: goal.id } })}
        style={[finance.card, finance.row, { padding: 12 }]}>
        <View style={{ width: 50, height: 48, borderRadius: 13, backgroundColor: '#def2ef', alignItems: 'center', justifyContent: 'center' }}>
          <FinanceIcon name={goalIllustration(goal.name) === 'laptop' ? 'overview-laptop' : 'piggy-active'} />
        </View>
        <View style={{ flex: 1, gap: 5 }}>
          <View style={finance.row}><Text style={[finance.body, { flex: 1, fontWeight: '700' }]}>{goal.name}</Text><FinanceIcon name="overview-next" /></View>
          <View style={finance.row}>
            <Text style={[finance.caption, { flex: 1, color: colors.ink }]}>{formatDong(goal.currentAmount)} / {formatDong(goal.targetAmount)}</Text>
            <Text style={finance.caption}>{progressFormat.format(goal.progressPercent)}%</Text>
          </View>
          <View style={{ height: 10, borderRadius: 5, backgroundColor: '#e6eaed' }}>
            <View style={{ height: 10, borderRadius: 5, width: (Math.min(100, goal.progressPercent) + '%') as `${number}%`, backgroundColor: colors.primary }} />
          </View>
        </View>
      </Pressable>}
    </ScrollView>
    <FinanceTabs selected="/overview" />
  </SafeAreaView>;
}

const layout = StyleSheet.create({
  content: { paddingHorizontal: 14, paddingTop: 6, paddingBottom: 24, gap: 14 },
  section: { paddingHorizontal: 12, paddingVertical: 8, gap: 6 },
  sectionHeading: { justifyContent: 'space-between', flexWrap: 'wrap', rowGap: 0 },
  sectionTitle: { color: colors.ink, fontSize: 18, fontWeight: '700' },
  balanceLabel: { color: 'white', fontSize: 16, fontWeight: '700' },
  link: { minHeight: 44, justifyContent: 'center', gap: 4 },
  linkText: { color: '#00796f', fontSize: 14, fontWeight: '700' },
  quickActions: { flexDirection: 'row', gap: 8 },
  transaction: { gap: 10, minHeight: 58, borderTopWidth: 1, borderColor: colors.border, paddingVertical: 7 },
  transactionAmount: { maxWidth: '44%', fontWeight: '700', textAlign: 'right' },
});
