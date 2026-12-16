import { Fragment, useCallback, useState } from 'react';
import { KeyboardAvoidingView, Platform, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { useLocalSearchParams, useRouter } from 'expo-router';
import type { TransactionResponse } from '../../api/contracts';
import { usePagedList } from '../../activities/usePagedList';
import { useApp } from '../../components/AppProvider';
import { FormField } from '../../components/FormField';
import { LedgerFilters } from '../../components/LedgerFilters';
import { LedgerListFeedback } from '../../components/LedgerListFeedback';
import { LedgerPendingAction } from '../../components/LedgerPendingAction';
import { dateLabel, LedgerChip, LedgerChips, LedgerIcon, LedgerRow, ui } from '../../components/LedgerUI';
import { useLedgerPending } from '../../components/useLedgerPending';
import { colors, viewport } from '../../components/ui';
import { FinanceTabs, formatDong } from '../../components/FinanceUI';
import { MonthSelector } from '../../reports/ReportUI';
import { reportMonth } from '../../reports/monthly-view';
import { monthRange } from '../../transactions/filters';
import { vietnamToday } from '../../transactions/ledger-validation';
import { transactionsApi, type TransactionQuery } from '../../transactions/api';

const key = (row: TransactionResponse) => row.id;
export default function Transactions() {
  const params = useLocalSearchParams<{ month?: string; budgetCategory?: string; budgetLabel?: string }>();
  return <TransactionsScreen key={JSON.stringify(params)} params={params} />;
}

function TransactionsScreen({ params }: { params: { month?: string; budgetCategory?: string; budgetLabel?: string } }) {
  const { session } = useApp(), router = useRouter();
  const [month, setMonth] = useState(() => {
    try { return reportMonth(params.month ?? ''); } catch { return vietnamToday().slice(0, 7); }
  });
  const pending = useLedgerPending();
  const budgetCategory = /^[A-Z][A-Z0-9_]{0,31}$/.test(params.budgetCategory ?? '') ? params.budgetCategory : undefined;
  const [query, setQuery] = useState<TransactionQuery>(() => budgetCategory ? { type: 'EXPENSE', categoryCode: budgetCategory } : {});
  const [category, setCategory] = useState(budgetCategory ?? '');
  const clearWalletFilter = useCallback(() => setQuery(current => ({ ...current, walletId: undefined })), []);
  const read = useCallback((page: number) => transactionsApi(session).listTransactions({
    ...query, ...(month ? monthRange(month) : undefined), page, size: 20,
  }), [session, query, month]);
  const list = usePagedList('Thu chi', JSON.stringify([month, query]), read, key);
  function selectMonth(value: string) {
    setMonth(value);
    setQuery(old => ({ ...old, from: undefined, to: undefined }));
  }
  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <View style={[viewport.column, layout.header]}>
        <Text accessibilityRole="header" style={layout.title}>Giao dịch</Text>
        <Pressable accessibilityRole="button" accessibilityLabel="Thêm giao dịch" style={ui.add}
          onPress={() => router.push('/transactions/new')}><LedgerIcon name="plus" /></Pressable>
      </View>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, layout.content]}>
        <MonthSelector month={month} onSelect={selectMonth} onClear={() => selectMonth('')}
          emptyLabel={query.from || query.to ? 'Khoảng ngày tùy chọn' : 'Tất cả thời gian'} />
        {budgetCategory && query.categoryCode === budgetCategory && <Text style={ui.day}>{params.budgetLabel || budgetCategory}</Text>}
        <LedgerFilters value={query} onWalletUnavailable={clearWalletFilter}
          onReset={() => { setCategory(''); setQuery({}); }} onApply={value => {
          if (value.from || value.to) setMonth('');
          setQuery({ ...value, type: query.type, categoryCode: category.trim().toUpperCase() || undefined });
        }} leading={<LedgerChips>{([['Tất cả', undefined], ['Thu', 'INCOME'], ['Chi', 'EXPENSE']] as const).map(([label, type]) =>
          <LedgerChip key={label} label={label} selected={query.type === type}
            onPress={() => setQuery(old => ({ ...old, type }))} />)}</LedgerChips>}
          extra={<FormField label="Mã danh mục (kể cả mã cũ)" value={category} autoCapitalize="characters" onChangeText={setCategory} />} />
        <LedgerPendingAction pending={pending} />
        <View style={layout.rows}>
          {list.items.map((row, index) => <Fragment key={row.id}>
            {list.items[index - 1]?.occurredOn !== row.occurredOn && <Text style={ui.day}>{dateLabel(row.occurredOn)}</Text>}
            <LedgerRow title={row.note || row.categoryLabel} subtitle={row.categoryLabel}
              amount={(row.type === 'EXPENSE' ? '−' : '+') + formatDong(row.amount)} expense={row.type === 'EXPENSE'}
              last={list.items[index + 1]?.occurredOn !== row.occurredOn}
              icon={row.categoryCode === 'FOOD' ? (row.note?.toLowerCase().includes('cà phê') ? 'coffee' : 'food') :
                row.categoryCode === 'SHOPPING' ? 'shopping' : row.type === 'INCOME' ? 'income' : 'note'}
              onPress={() => router.push({ pathname: '/transactions/[id]', params: { id: row.id } })} />
          </Fragment>)}
          <LedgerListFeedback state={list} />
        </View>
      </ScrollView>
      <FinanceTabs selected="/transactions" />
    </KeyboardAvoidingView>
  </SafeAreaView>;
}

const layout = StyleSheet.create({
  header: { alignItems: 'center', flexDirection: 'row', paddingHorizontal: 18, minHeight: 64 },
  title: { color: colors.ink, flex: 1, fontSize: 34, lineHeight: 42, fontWeight: '700' },
  content: { paddingHorizontal: 14, paddingTop: 13, paddingBottom: 16, gap: 20 },
  rows: { gap: 1 },
});
