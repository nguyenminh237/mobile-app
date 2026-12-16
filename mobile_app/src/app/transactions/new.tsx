import { SafeAreaView } from 'react-native-safe-area-context';
import { View, ScrollView, KeyboardAvoidingView, Platform } from 'react-native';
import { useCallback, useState } from 'react';
import { useLocalSearchParams, useNavigation, useRouter } from 'expo-router';
import { useApp } from '../../components/AppProvider';
import { LedgerHeader } from '../../components/LedgerUI';
import { useLedgerPending } from '../../components/useLedgerPending';
import { LedgerPendingAction } from '../../components/LedgerPendingAction';
import { Button, Notice, viewport } from '../../components/ui';
import { TransactionForm } from '../../transactions/TransactionForm';
import { transactionPath } from '../../transactions/ledger-creation-store';
import { useLedgerRead } from '../../components/useLedgerRead';
import { transactionsApi } from '../../transactions/api';
import { vietnamToday } from '../../transactions/ledger-validation';
import { errorMessage } from '../../api/errors';

export default function NewTransaction() {
  const { fromId } = useLocalSearchParams<{ fromId?: string }>();
  return <NewTransactionScreen key={fromId ?? 'new'} fromId={fromId} />;
}

function NewTransactionScreen({ fromId }: { fromId?: string }) {
  const { ledger, session } = useApp();
  const router = useRouter(), navigation = useNavigation(), pending = useLedgerPending();
  const [done, setDone] = useState(false);
  const source = useLedgerRead(useCallback(async () => fromId ? transactionsApi(session).getTransaction(fromId) : undefined, [session, fromId]));
  function open(id?: string) {
    if (id && navigation.isFocused()) router.replace({ pathname: '/transactions/[id]', params: { id } });
  }
  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <View style={[viewport.column, { paddingHorizontal: 14 }]}>
        <LedgerHeader title={fromId ? 'Ghi lại giao dịch' : 'Thêm giao dịch'} />
      </View>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, { paddingHorizontal: 14, paddingTop: 18, paddingBottom: 18, gap: 14, flexGrow: 1 }]}>
        <LedgerPendingAction pending={pending} onDone={pending.record?.path === transactionPath ? open : undefined} />
        {done && <Notice>Đã lưu giao dịch.</Notice>}
        {fromId && !source.data ? source.error ? <><Notice error>{errorMessage(source.error)}</Notice>
          <Button secondary title="Tải lại giao dịch gốc" onPress={() => void source.reload()} /></> : <Notice>Đang tải giao dịch gốc…</Notice>
          : <TransactionForm draft={source.data && { ...source.data, occurredOn: vietnamToday() }}
          blocked={done || pending.loading || !!pending.error || !!pending.record} submit={async input => {
          const epoch = session.epoch;
          const id = await ledger.createTransaction(input);
          if (session.epoch === epoch) { setDone(true); open(id); }
        }} />}
      </ScrollView>
    </KeyboardAvoidingView>
  </SafeAreaView>;
}
