import { SafeAreaView } from 'react-native-safe-area-context';
import { Fragment, useCallback, useState } from 'react';
import { View, ScrollView, KeyboardAvoidingView, Platform, Text } from 'react-native';
import { useRouter } from 'expo-router';
import type { ActivityResponse, TransferResponse } from '../api/contracts';
import { activityKey, listActivities, type ActivityQuery } from '../activities/api';
import { usePagedList } from '../activities/usePagedList';
import { transfersApi } from '../transfers/api';
import { TransferDetail, walletName } from '../transfers/TransferDetail';
import { walletsApi } from '../wallets/api';
import { formatVnd } from '../wallets/money';
import { useApp } from './AppProvider';
import { LedgerFilters } from './LedgerFilters';
import { LedgerListFeedback } from './LedgerListFeedback';
import { LedgerPendingAction } from './LedgerPendingAction';
import { dateLabel, LedgerChip, LedgerChips, LedgerHeader, LedgerRow, ui } from './LedgerUI';
import { useLedgerPending, useLedgerRefresh } from './useLedgerPending';
import { useLedgerRead } from './useLedgerRead';
import { Button, viewport } from './ui';

type Row =
  | { kind: 'TRANSFER'; record: TransferResponse }
  | Exclude<ActivityResponse, { kind: 'TRANSFER' }>;
export function TransferHistory({ combined }: { combined: boolean }) {
  const { session } = useApp(), router = useRouter();
  const revision = useLedgerRefresh()?.revision;
  const [query, setQuery] = useState<ActivityQuery>({});
  const [selected, select] = useState<{ id: string; revision?: number }>();
  const clearWalletFilter = useCallback(() => {
    select(undefined);
    setQuery(current => ({ ...current, walletId: undefined }));
  }, []);
  const wallets = useLedgerRead(useCallback(() => walletsApi(session).listWallets(true), [session, revision]));
  const names = wallets.data?.items ?? [];
  const read = useCallback(async (page: number) => {
    if (combined) return listActivities(session, { ...query, page, size: 20 });
    const { kind: _kind, ...filter } = query;
    const result = await transfersApi(session).listTransfers({ ...filter, page, size: 20 });
    return { ...result, items: result.items.map(record => ({ kind: 'TRANSFER' as const, record })) };
  }, [session, query, combined]);
  const list = usePagedList<Row>(combined ? 'Hoạt động' : 'Chuyển ví', Object.values(query).some(Boolean) ? JSON.stringify(query) : '', read, activityKey);
  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <View style={[viewport.column, { paddingHorizontal: 14 }]}>
        <LedgerHeader title={combined ? 'Lịch sử tổng hợp' : 'Lịch chuyển ví'} add={() => router.push('/transfers/new')} />
      </View>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, { paddingHorizontal: 14, paddingTop: 12, paddingBottom: 24, gap: 12 }]}>
        {combined && <LedgerChips>{([['Tất cả', undefined], ['Thu', 'INCOME'], ['Chi', 'EXPENSE'], ['Chuyển ví', 'TRANSFER']] as const)
          .map(([label, kind]) => <LedgerChip key={label} label={label} selected={query.kind === kind}
            onPress={() => { select(undefined); setQuery({ ...query, kind }); }} />)}</LedgerChips>}
        <LedgerFilters value={query} onWalletUnavailable={clearWalletFilter}
          onApply={value => { select(undefined); setQuery({ ...value, kind: query.kind }); }} />
        {!!wallets.error && <Button secondary title="Tải lại tên ví" onPress={() => { void wallets.reload(); }} />}
        <LedgerPendingAction pending={useLedgerPending()} />
        {list.items.map((row, index) => <Fragment key={activityKey(row)}>
          {list.items[index - 1]?.record.occurredOn !== row.record.occurredOn && <Text style={ui.day}>{dateLabel(row.record.occurredOn)}</Text>}
          {row.kind === 'TRANSFER' ? <>
            <LedgerRow title={row.record.note || 'Chuyển ví'} subtitle={walletName(names, row.record.sourceWalletId) + ' → ' + walletName(names, row.record.destinationWalletId)}
              amount={formatVnd(row.record.amount)} onPress={() => select(selected?.id === row.record.id ? undefined : { id: row.record.id, revision })} />
            {selected?.id === row.record.id && selected.revision === revision && <TransferDetail record={row.record} wallets={names} />}
          </> : <LedgerRow title={row.record.note || row.record.categoryLabel} subtitle={row.record.categoryLabel + ' · ' + row.record.walletName}
            amount={(row.kind === 'EXPENSE' ? '−' : '+') + formatVnd(row.record.amount)} expense={row.kind === 'EXPENSE'}
            onPress={() => router.push({ pathname: '/transactions/[id]', params: { id: row.record.id } })} />}
        </Fragment>)}
        <LedgerListFeedback state={list} />
      </ScrollView>
    </KeyboardAvoidingView>
  </SafeAreaView>;
}
