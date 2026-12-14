import { SafeAreaView } from 'react-native-safe-area-context';
import { View, ScrollView, KeyboardAvoidingView, Platform } from 'react-native';
import { useNavigation, useRouter } from 'expo-router';
import { useApp } from '../../components/AppProvider';
import { LedgerHeader } from '../../components/LedgerUI';
import { useLedgerPending } from '../../components/useLedgerPending';
import { LedgerPendingAction } from '../../components/LedgerPendingAction';
import { viewport } from '../../components/ui';
import { TransferForm } from '../../transfers/TransferForm';
import { transferPath } from '../../transactions/ledger-creation-store';

export default function NewTransfer() {
  const { ledger, session } = useApp();
  const router = useRouter(), navigation = useNavigation(), pending = useLedgerPending();
  function open() { if (navigation.isFocused()) router.replace('/transfers'); }
  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <View style={[viewport.column, { paddingHorizontal: 14 }]}>
        <LedgerHeader title="Chuyển tiền" />
      </View>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, { paddingHorizontal: 20, paddingTop: 20, paddingBottom: 24, gap: 16 }]}>
        <LedgerPendingAction pending={pending} onDone={pending.record?.path === transferPath ? open : undefined} />
        <TransferForm blocked={pending.loading || !!pending.error || !!pending.record} submit={async input => {
          const epoch = session.epoch;
          await ledger.createTransfer(input);
          if (session.epoch === epoch) open();
        }} />
      </ScrollView>
    </KeyboardAvoidingView>
  </SafeAreaView>;
}
