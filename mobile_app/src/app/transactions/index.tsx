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
import { FinanceIcon, FinanceTabs, finance, formatDong } from '../../components/FinanceUI';
import { MonthSelector } from '../../reports/ReportUI';
import { historyFilters, monthRange, type HistoryParams } from '../../transactions/filters';
import { listHistoryCategories } from '../../transactions/categories-api';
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
  const categories = useScopedRead('history-categories', [], () => listHistoryCategories(session));
  const categoryOptions = (categories.data?.items ?? []).filter(item => !query.type || item.type === query.type)
    .map(item => ({ value: item.code, label: item.label }));
  if (query.categoryCode && !categoryOptions.some(option => option.value === query.categoryCode)) {
    categoryOptions.unshift({ value: query.categoryCode,
      label: (query.categoryCode === params.categoryCode ? params.categoryLabel : undefined) ?? query.categoryCode });
  }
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
  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <View style={[viewport.column, layout.header]}>
        <Text accessibilityRole="header" style={layout.title}>Giao dịch</Text>
        <Pressable accessibilityRole="button" accessibilityLabel="Thêm giao dịch" style={ui.add}
          onPress={() => router.push('/transactions/new')}><LedgerIcon name="plus" /></Pressable>
      </View>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, layout.content]}>
        <View style={[finance.card, layout.controls]}>
          <FormField label="Tìm theo ghi chú" labelPlacement="hidden" placeholder="Tìm theo ghi chú" value={search} autoCorrect={false} returnKeyType="search"
            containerStyle={{ backgroundColor: '#f3f5f6', borderWidth: 0 }} inputStyle={{ fontSize: 16 }}
            onChangeText={value => setSearch(Array.from(value).slice(0, 255).join(''))} onSubmitEditing={() => setKeyword(search.trim())}
            trailing={search ? <Pressable accessibilityRole="button" accessibilityLabel="Xóa tìm kiếm" style={layout.link}
              onPress={() => { setSearch(''); setKeyword(''); }}><Text style={layout.linkText}>Xóa</Text></Pressable> : undefined} />
          <MonthSelector compact month={month} onSelect={selectMonth} onClear={() => selectMonth('')}
            emptyLabel={query.from || query.to ? 'Khoảng ngày tùy chọn' : 'Tất cả thời gian'} />
          <LedgerFilters value={query} onWalletUnavailable={clearWalletFilter} includeClosed month={month}
            onReset={() => { setMonth(''); setQuery({}); }} onApply={value => {
              if (value.from || value.to) setMonth('');
              const category = categories.data?.items.find(item => item.code === value.categoryCode);
              const categoryCode = category && query.type && category.type !== query.type ? undefined : value.categoryCode || undefined;
              setQuery({ ...value, type: query.type, categoryCode });
            }} leading={<LedgerChips>{([['Tất cả', undefined], ['Thu', 'INCOME'], ['Chi', 'EXPENSE']] as const).map(([label, type]) =>
              <LedgerChip key={label} label={label} selected={query.type === type} onPress={() => selectType(type)} />)}</LedgerChips>}
            categoryOptions={categoryOptions} categoryDisabled={!categories.data}
            categoryFeedback={categories.error ? <><Notice error>Chưa tải được danh mục.</Notice>
              <Button secondary title="Tải lại danh mục" onPress={() => void categories.reload()} /></>
              : categories.loading ? <Text style={finance.caption}>Đang tải danh mục…</Text>
              : categories.data?.activeOnly ? <Text style={finance.caption}>Đang hiển thị các danh mục đang dùng.</Text> : undefined} />
        </View>
        <LedgerPendingAction pending={pending} />
        <View style={[finance.row, layout.listHeading]}>
          <Text accessibilityRole="header" style={[finance.body, { fontWeight: '700' }]}>Lịch sử thu chi</Text>
          <Pressable accessibilityRole="button" onPress={() => router.push('/activities')} style={[finance.row, layout.link]}>
            <Text style={layout.linkText}>Lịch sử tổng hợp</Text><FinanceIcon name="section-next" />
          </Pressable>
        </View>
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
  content: { paddingHorizontal: 14, paddingTop: 8, paddingBottom: 20, gap: 12 },
  controls: { padding: 12, gap: 8 },
  listHeading: { justifyContent: 'space-between', flexWrap: 'wrap', rowGap: 0 },
  link: { minHeight: 44, justifyContent: 'center', gap: 4 },
  linkText: { fontSize: 14, fontWeight: '700', color: '#00796f' },
  rows: { gap: 1 },
});
