import { Fragment, useCallback, useEffect, useState } from 'react';
import { KeyboardAvoidingView, Platform, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { useLocalSearchParams, useRouter } from 'expo-router';
import type { TransactionResponse, TransactionType } from '../../api/contracts';
import { usePagedList } from '../../activities/usePagedList';
import { useApp } from '../../components/AppProvider';
import { FormField } from '../../components/FormField';
import { LedgerFilters } from '../../components/LedgerFilters';
import { LedgerListFeedback } from '../../components/LedgerListFeedback';
import { LedgerPendingAction } from '../../components/LedgerPendingAction';
import { dateLabel, LedgerChip, LedgerChips, LedgerIcon, LedgerRow, ui } from '../../components/LedgerUI';
import { useLedgerPending } from '../../components/useLedgerPending';
import { Button, colors, Notice, viewport } from '../../components/ui';
import { useScopedRead } from '../../components/useLedgerRead';
import { FinanceTabs, formatDong } from '../../components/FinanceUI';
import { MonthSelector } from '../../reports/ReportUI';
import { historyFilters, monthRange, type HistoryParams } from '../../transactions/filters';
import { listCategories } from '../../transactions/categories-api';
import { transactionsApi, type TransactionQuery } from '../../transactions/api';

const key = (row: TransactionResponse) => row.id;
export default function Transactions() {
  const params = useLocalSearchParams<HistoryParams>();
  return <TransactionsScreen key={JSON.stringify(params)} params={params} />;
}

function TransactionsScreen({ params }: { params: HistoryParams }) {
  const { session } = useApp(), router = useRouter();
  const [initial] = useState(() => historyFilters(params));
  const [month, setMonth] = useState(initial.month);
  const pending = useLedgerPending();
  const [query, setQuery] = useState<TransactionQuery>(initial.filters);
  const [search, setSearch] = useState(''), [keyword, setKeyword] = useState('');
  const categories = useScopedRead('history-categories', [], () => listCategories(session, undefined, true));
  const categoryOptions = (categories.data?.items ?? []).filter(item => !query.type || item.type === query.type)
    .map(item => ({ value: item.code, label: item.label }));
  const categoryLabel = categories.data?.items.find(item => item.code === query.categoryCode)?.label ??
    (query.categoryCode === params.categoryCode ? params.categoryLabel : undefined);
  useEffect(() => {
    const timer = setTimeout(() => setKeyword(search.trim()), 300);
    return () => clearTimeout(timer);
  }, [search]);
  const clearWalletFilter = useCallback(() => setQuery(current => ({ ...current, walletId: undefined })), []);
  const read = useCallback((page: number) => transactionsApi(session).listTransactions({
    ...query, ...(month ? monthRange(month) : undefined), q: keyword || undefined, page, size: 20,
  }), [session, query, month, keyword]);
  const list = usePagedList('Thu chi', JSON.stringify([month, query, keyword]), read, key);
  function selectMonth(value: string) {
    setMonth(value);
    setQuery(old => ({ ...old, from: undefined, to: undefined }));
  }
  function selectType(type?: TransactionType) {
    setQuery(current => {
      const categoryType = categories.data?.items.find(item => item.code === current.categoryCode)?.type ?? current.type;
      return { ...current, type, categoryCode: type && categoryType !== type ? undefined : current.categoryCode };
    });
  }
  const range = [query.from ? `Từ ${dateLabel(query.from)}` : '', query.to ? `Đến ${dateLabel(query.to)}` : ''].filter(Boolean).join(' · ');
  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <View style={[viewport.column, layout.header]}>
        <Text accessibilityRole="header" style={layout.title}>Giao dịch</Text>
        <Pressable accessibilityRole="button" accessibilityLabel="Thêm giao dịch" style={ui.add}
          onPress={() => router.push('/transactions/new')}><LedgerIcon name="plus" /></Pressable>
      </View>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, layout.content]}>
        <FormField label="Tìm theo ghi chú" placeholder="Ví dụ, cà phê" value={search} autoCorrect={false} returnKeyType="search"
          onChangeText={value => setSearch(Array.from(value).slice(0, 255).join(''))} onSubmitEditing={() => setKeyword(search.trim())}
          trailing={search ? <Pressable accessibilityRole="button" accessibilityLabel="Xóa tìm kiếm" hitSlop={8}
            onPress={() => { setSearch(''); setKeyword(''); }}><Text style={{ color: colors.primary }}>Xóa</Text></Pressable> : undefined} />
        <MonthSelector month={month} onSelect={selectMonth} onClear={() => selectMonth('')}
          emptyLabel={query.from || query.to ? 'Khoảng ngày tùy chọn' : 'Tất cả thời gian'} />
        {range && <Text style={ui.day}>{range}</Text>}
        {categoryLabel && <Text style={ui.day}>{categoryLabel}</Text>}
        <LedgerFilters value={query} onWalletUnavailable={clearWalletFilter} includeClosed month={month}
          onReset={() => setQuery({})} onApply={value => {
          if (value.from || value.to) setMonth('');
          const category = categories.data?.items.find(item => item.code === value.categoryCode);
          const categoryCode = category && query.type && category.type !== query.type ? undefined : value.categoryCode || undefined;
          setQuery({ ...value, type: query.type, categoryCode });
        }} leading={<LedgerChips>{([['Tất cả', undefined], ['Thu', 'INCOME'], ['Chi', 'EXPENSE']] as const).map(([label, type]) =>
          <LedgerChip key={label} label={label} selected={query.type === type}
            onPress={() => selectType(type)} />)}</LedgerChips>}
          categoryOptions={categories.data ? categoryOptions : undefined} categoryFeedback={categories.error ? <><Notice error>Chưa tải được danh mục.</Notice>
            <Button secondary title="Tải lại danh mục" onPress={() => void categories.reload()} /></> : undefined} />
        <LedgerPendingAction pending={pending} />
        <View style={layout.rows}>
          {list.items.map((row, index) => <Fragment key={row.id}>
            {list.items[index - 1]?.occurredOn !== row.occurredOn && <Text style={ui.day}>{dateLabel(row.occurredOn)}</Text>}
            <LedgerRow title={row.note || row.categoryLabel} subtitle={`${row.categoryLabel} · ${row.walletName}`}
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
