import { SafeAreaView } from 'react-native-safe-area-context';
import { View, KeyboardAvoidingView, Platform } from 'react-native';
import { useCallback, useLayoutEffect, useState } from 'react';
import { useNavigation, useRouter, type NativeStackNavigationProp } from 'expo-router';
import { useApp } from '../../components/AppProvider';
import { LedgerHeader } from '../../components/LedgerUI';
import { useLedgerPending } from '../../components/useLedgerPending';
import { LedgerPendingAction } from '../../components/LedgerPendingAction';
import { Button, Notice, viewport } from '../../components/ui';
import { TransactionForm } from '../../transactions/TransactionForm';
import { transactionPath } from '../../transactions/ledger-creation-store';
import { useLedgerRead } from '../../components/useLedgerRead';
import { errorMessage } from '../../api/errors';

export default function NewTransaction() {
  const { ledger, session, transactionTemplates } = useApp();
  const router = useRouter(), pending = useLedgerPending();
  const navigation = useNavigation<NativeStackNavigationProp<{ 'transactions/new': undefined }>>();
  const [done, setDone] = useState(false);
  const [appeared, setAppeared] = useState(false), [touched, setTouched] = useState(false);
  const templates = useLedgerRead(useCallback(() => transactionTemplates.list(), [transactionTemplates]));
  useLayoutEffect(() => {
    if (Platform.OS === 'web') return;
    function ready() { if (navigation.isFocused()) setAppeared(true); }
    const unsubscribe = navigation.addListener('transitionEnd', ({ data }) => { if (!data.closing) ready(); });
    // Initial routes and transitions disabled by the OS may not deliver an appearance event.
    const fallback = setTimeout(ready, 450);
    return () => { unsubscribe(); clearTimeout(fallback); };
  }, [navigation]);
  function open(id?: string) {
    if (id && navigation.isFocused()) router.replace({ pathname: '/transactions/[id]', params: { id } });
  }
  const feedback = <>
    <LedgerPendingAction pending={pending} onDone={pending.record?.path === transactionPath ? open : undefined} />
    {done && <Notice>Đã lưu giao dịch.</Notice>}
    {!!templates.error && <><Notice error>{errorMessage(templates.error)}</Notice>
      <Button secondary title="Tải lại mẫu giao dịch" onPress={() => void templates.reload()} /></>}
  </>;
  return <SafeAreaView style={viewport.surface} onTouchStart={() => setTouched(true)}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <View style={[viewport.column, { paddingHorizontal: 14 }]}>
        <LedgerHeader title="Thêm giao dịch" />
      </View>
      <TransactionForm templates={{
        items: templates.data ?? [],
        save: async input => {
          await transactionTemplates.save(input);
          void templates.reload();
        },
        remove: async id => {
          await transactionTemplates.remove(id);
          await templates.reload();
        },
      }}
        screen={{ before: feedback, focusAmount: appeared && !touched }}
        blocked={done || pending.loading || !!pending.error || !!pending.record} submit={async input => {
          const epoch = session.epoch;
          const id = await ledger.createTransaction(input);
          if (session.epoch === epoch) { setDone(true); open(id); }
        }} />
    </KeyboardAvoidingView>
  </SafeAreaView>;
}
