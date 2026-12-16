import { SafeAreaView } from 'react-native-safe-area-context';
import { View, ScrollView, KeyboardAvoidingView, Platform } from 'react-native';
import { useEffect, useState } from 'react';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useApp } from '../../components/AppProvider';
import { useScopedRead } from '../../components/useLedgerRead';
import { useLedgerRefresh } from '../../components/useLedgerPending';
import { LedgerChoice } from '../../components/LedgerUI';
import { FinanceHeader, FinanceNote } from '../../components/FinanceUI';
import { Notice, viewport } from '../../components/ui';
import { vietnamToday } from '../../transactions/ledger-validation';
import { walletsApi } from '../../wallets/api';
import { walletFilterId, walletFilterOptions } from '../../wallets/wallet-choices';
import { expenseHistoryParams } from '../../transactions/filters';
import { ReadFeedback } from '../../savings/GoalUI';
import { getMonthlyReport } from '../../reports/monthly-api';
import { monthlyView, reportMonth } from '../../reports/monthly-view';
import { ExpenseBreakdown, MonthSelector, MonthTotals } from '../../reports/ReportUI';

export default function MonthlyReport() {
  const { session } = useApp(), params = useLocalSearchParams<{ month?: string }>(), router = useRouter();
  const [month, setMonth] = useState(() => {
    try { return reportMonth(params.month ?? ''); } catch { return vietnamToday().slice(0, 7); }
  });
  const [walletId, setWalletId] = useState('');
  const wallets = useScopedRead('wallets', [true], () => walletsApi(session).listWallets(true));
  const currentWalletId = walletFilterId(wallets.data?.items, walletId, true) ?? '';
  useEffect(() => {
    if (walletId && !currentWalletId) setWalletId('');
  }, [walletId, currentWalletId]);
  const read = useScopedRead('monthly', [month, currentWalletId], () => getMonthlyReport(session, month, currentWalletId));
  const refresh = useLedgerRefresh();
  const scopeLabel = 'Báo cáo ' + month + (currentWalletId ? ' · Ví #' + currentWalletId : ' · Tất cả ví');
  const view = read.data && monthlyView(read.data);
  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <View style={[viewport.column, { paddingHorizontal: 14 }]}>
        <FinanceHeader title="Thống kê" />
      </View>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, { paddingHorizontal: 14, paddingTop: 12, paddingBottom: 24, gap: 12 }]}>
        <MonthSelector month={month} onSelect={setMonth} />
        <ReadFeedback read={wallets} name="danh sách ví">
          {wallets.data && <LedgerChoice label="Phạm vi" icon="wallet" value={currentWalletId}
            options={walletFilterOptions(wallets.data.items, true)}
            onPick={setWalletId} />}
        </ReadFeedback>
        {!!read.error && refresh?.confirmed && refresh.missing.includes(scopeLabel) && <Notice>Đã ghi thay đổi. Báo cáo này còn chờ tải lại.</Notice>}
        <ReadFeedback read={read} name="báo cáo">
          {view && <>
            <MonthTotals summary={view.totals} />
            {view.empty ? <Notice>Tháng này chưa có khoản thu hoặc chi trong phạm vi đã chọn.</Notice>
              : view.categories.length ? <ExpenseBreakdown categories={view.categories} total={view.totals.expense}
                onCategoryPress={category => router.push({ pathname: '/transactions',
                  params: expenseHistoryParams(view.totals.month, category, view.walletId) })} />
                : <Notice>Tháng này chưa có khoản chi trong phạm vi đã chọn.</Notice>}
            <FinanceNote accent>Phân bổ tiết kiệm không tính vào chi tiêu.</FinanceNote>
          </>}
        </ReadFeedback>
      </ScrollView>
    </KeyboardAvoidingView>
  </SafeAreaView>;
}
