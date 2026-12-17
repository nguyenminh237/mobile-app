import { SafeAreaView } from 'react-native-safe-area-context';
import { View, ScrollView, Keyboard, KeyboardAvoidingView, Platform } from 'react-native';
import { useEffect, useMemo, useRef, useState } from 'react';
import { useLocalSearchParams, useNavigation, useRouter } from 'expo-router';
import { useApp } from '../../../components/AppProvider';
import { FinanceHeader } from '../../../components/FinanceUI';
import { useMoneyInputError } from '../../../components/FinanceMoneyField';
import { Button, Notice, viewport } from '../../../components/ui';
import { useGoal } from '../../../savings/useGoal';
import { GoalForm, type GoalDraft } from '../../../savings/GoalForm';
import { GoalChange, type GoalChangeResult } from '../../../savings/change-goal';
import { GoalChangeReview } from '../../../savings/GoalChangeReview';
import { goalFields } from '../../../savings/goal-form';
import { goalActions } from '../../../savings/goal-entry-form';
import { ReadFeedback } from '../../../savings/GoalUI';
import { SavingsPendingAction, useSavingsPending } from '../../../savings/SavingsPendingAction';
import { errorMessage, fieldErrors } from '../../../api/errors';
import type { Goal, WalletResponse } from '../../../api/contracts';

export default function EditGoal() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const { session, ledgerRefresh } = useApp(), epoch = session.epoch;
  const router = useRouter(), navigation = useNavigation();
  const { goal, wallet } = useGoal(id);
  const pending = useSavingsPending();
  const [draft, setDraft] = useState<GoalDraft>(), [base, setBase] = useState<Goal>();
  const amountInput = useMoneyInputError(draft?.targetAmount ?? '');
  const [errors, setErrors] = useState<Record<string, string>>({}), [error, setError] = useState<unknown>();
  const [result, setResult] = useState<GoalChangeResult>(), [busy, setBusy] = useState(false);
  const sequence = useRef(0), lock = useRef(false);
  const change = useMemo(() => new GoalChange(session, current =>
    ledgerRefresh.forSavings('goal-edit:' + epoch + ':' + id + ':' + current.version + ':' + ++sequence.current, { goalId: id, walletId: current.walletId })),
  [session, ledgerRefresh, epoch, id]);
  useEffect(() => {
    if (!goal.data || draft) return;
    const { walletId, name, targetAmount, deadline } = goal.data;
    setDraft({ walletId, name, targetAmount, deadline }); setBase(goal.data);
  }, [goal.data, draft]);

  async function apply(action: () => Promise<GoalChangeResult>) {
    if (lock.current) return;
    lock.current = true; setBusy(true); setError(undefined);
    try {
      const outcome = await action();
      if (session.epoch !== epoch) return;
      setResult(outcome);
      if (outcome.state === 'saved' && !outcome.readError && navigation.isFocused()) router.dismissTo({ pathname: '/goals/[id]', params: { id } });
    } catch (failure) {
      if (session.epoch === epoch) { setError(failure); setErrors(fieldErrors(failure)); }
    } finally { lock.current = false; setBusy(false); }
  }
  function submit(snapshot: Goal, source: WalletResponse) {
    if (!draft || amountInput.inputError) return;
    const checked = goalFields(draft);
    setErrors(checked.errors);
    if (checked.value) {
      const desired = { type: 'update', ...checked.value } as const;
      Keyboard.dismiss();
      void apply(() => change.write(snapshot, source, desired));
    }
  }
  const editable = !!goal.data && !!wallet.data && goalActions(goal.data, wallet.data).edit;
  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <View style={[viewport.column, { paddingHorizontal: 14 }]}>
        <FinanceHeader center title="Sửa mục tiêu" />
      </View>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, { paddingHorizontal: 20, paddingTop: 20, paddingBottom: 24, gap: 16 }]}>
        <SavingsPendingAction pending={pending} needsRefresh={result?.state === 'saved' && !!result.readError} />
        {!!error && <Notice error>{errorMessage(error)}</Notice>}
        {result?.state === 'saved' ? <><Notice>Đã cập nhật mục tiêu.</Notice>
          <Button secondary title="Về chi tiết" onPress={() => router.dismissTo({ pathname: '/goals/[id]', params: { id } })} /></>
          : result ? <GoalChangeReview result={result} busy={busy}
          retry={() => { void apply(() => change.reconcile(result.intent)); }}
          confirm={() => {
            if (result.state === 'review') void apply(() => change.write(result.current, result.wallet, result.intent.desired));
          }}
          cancel={() => {
            if (result.state !== 'reconciling') setBase(result.current);
            setResult(undefined); void goal.reload(); void wallet.reload();
          }} /> : <>
            <ReadFeedback read={goal} name="mục tiêu" /><ReadFeedback read={wallet} name="ví" />
            {draft && <GoalForm draft={draft} update={value => { setDraft(value); setErrors({}); }} errors={errors} amountInput={amountInput}
              wallets={[]} fixedWallet={goal.data?.walletName} disabled={busy || !editable} />}
            {goal.data && wallet.data && !editable && <Notice>Mục tiêu hoặc ví hiện tại không cho phép chỉnh sửa.</Notice>}
            <Button title="Lưu thay đổi" busy={busy}
              disabled={!draft || !base || !editable || !!pending.record || pending.loading || !!pending.error || !!amountInput.inputError}
              onPress={() => { if (base && wallet.data) submit(base, wallet.data); }} />
          </>}
      </ScrollView>
    </KeyboardAvoidingView>
  </SafeAreaView>;
}
