import { SafeAreaView } from 'react-native-safe-area-context';
import { View, ScrollView, Keyboard, KeyboardAvoidingView, Platform } from 'react-native';
import { useCallback, useEffect, useRef, useState } from 'react';
import { useFocusEffect, useNavigation, useRouter } from 'expo-router';
import * as Crypto from 'expo-crypto';
import { useApp } from '../../components/AppProvider';
import { useScopedRead } from '../../components/useLedgerRead';
import { FinanceActionBar, FinanceButton, FinanceHeader } from '../../components/FinanceUI';
import { useMoneyInputError } from '../../components/FinanceMoneyField';
import { Notice, viewport } from '../../components/ui';
import { errorMessage, fieldErrors } from '../../api/errors';
import { walletsApi } from '../../wallets/api';
import { GoalForm, type GoalDraft } from '../../savings/GoalForm';
import { goalFields, walletFromReceipt } from '../../savings/goal-form';
import { ReadFeedback } from '../../savings/GoalUI';
import { SavingsPendingAction, useSavingsPending } from '../../savings/SavingsPendingAction';

export default function NewGoal() {
  const { session, savings, walletReturn } = useApp(), epoch = session.epoch;
  const router = useRouter(), navigation = useNavigation();
  const wallets = useScopedRead('wallets', [false], () => walletsApi(session).listWallets());
  const pending = useSavingsPending();
  const [draft, setDraft] = useState<GoalDraft>({ walletId: '', name: '', targetAmount: '', deadline: '' });
  const amountInput = useMoneyInputError(draft.targetAmount);
  const [errors, setErrors] = useState<Record<string, string>>({}), [error, setError] = useState<unknown>();
  const [busy, setBusy] = useState(false), [returned, setReturned] = useState<string>();
  const [token] = useState(() => Crypto.randomUUID());
  const lock = useRef(false);
  useFocusEffect(useCallback(() => {
    const walletId = walletReturn.take(token, epoch);
    if (walletId) setReturned(walletId);
  }, [walletReturn, token, epoch]));
  useEffect(() => {
    if (!returned || !wallets.data) return;
    const walletId = walletFromReceipt(returned, wallets.data.items);
    setDraft(draft => ({ ...draft, walletId: walletId ?? '' }));
    if (!walletId) setErrors(old => ({ ...old, walletId: 'Ví vừa tạo không còn là ví tiết kiệm đang mở. Hãy chọn ví khác.' }));
    setReturned(undefined);
  }, [returned, wallets.data]);
  const done = (id: string) => {
    if (session.epoch === epoch && navigation.isFocused()) router.replace({ pathname: '/goals/[id]', params: { id } });
  };
  async function submit() {
    if (lock.current || pending.record || pending.loading || pending.error || !wallets.data || amountInput.inputError) return;
    const { value, errors } = goalFields(draft);
    const walletId = walletFromReceipt(draft.walletId, wallets.data.items);
    if (!walletId) errors.walletId = 'Chọn một ví tiết kiệm đang mở.';
    setErrors(errors); setError(undefined);
    if (!value || !walletId) return;
    lock.current = true; setBusy(true);
    Keyboard.dismiss();
    try {
      const receipt = await savings.createGoal({ walletId, ...value });
      if (receipt) done(receipt.goalId);
    } catch (failure) {
      if (session.epoch === epoch) {
        setError(failure); setErrors(fieldErrors(failure));
        void wallets.reload();
      }
    } finally { lock.current = false; setBusy(false); }
  }
  const disabled = busy || !!pending.record || pending.loading || !!pending.error;
  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <View style={[viewport.column, { paddingHorizontal: 14 }]}>
        <FinanceHeader center title="Tạo mục tiêu" />
      </View>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, { paddingHorizontal: 20, paddingTop: 22, paddingBottom: 16, gap: 16 }]}>
        <SavingsPendingAction pending={pending} onDone={receipt => done(receipt.goalId)} />
        {!!error && <Notice error>{errorMessage(error)}</Notice>}
        <ReadFeedback read={wallets} name="danh sách ví" />
        <GoalForm draft={draft} update={value => { setDraft(value); setErrors({}); }} errors={errors} disabled={disabled} amountInput={amountInput}
          wallets={wallets.data?.items ?? []} addWallet={() => {
            walletReturn.begin(token, epoch);
            router.push({ pathname: '/wallet-add', params: { goalDraft: token } });
          }} />
      </ScrollView>
      <FinanceActionBar>
        <FinanceButton title="Tạo mục tiêu" busy={busy} disabled={disabled || !wallets.data || !!returned || !!amountInput.inputError}
          onPress={() => { void submit(); }} />
      </FinanceActionBar>
    </KeyboardAvoidingView>
  </SafeAreaView>;
}
