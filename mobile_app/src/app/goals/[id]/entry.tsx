import { SafeAreaView } from 'react-native-safe-area-context';
import { useRef, useState } from 'react';
import { ScrollView, Keyboard, KeyboardAvoidingView, Platform, Pressable, Text, View } from 'react-native';
import { useLocalSearchParams, useNavigation, useRouter } from 'expo-router';
import { useApp } from '../../../components/AppProvider';
import { FinanceActionBar, FinanceButton, FinanceHeader, FinanceIcon, FinanceIllustration, FinanceNote, finance, formatDong, goalIllustration } from '../../../components/FinanceUI';
import { FinanceMoneyField, useMoneyInputError } from '../../../components/FinanceMoneyField';
import { FormField } from '../../../components/FormField';
import { Notice, viewport, colors } from '../../../components/ui';
import type { GoalEntryInput } from '../../../api/contracts';
import { ClientError, errorMessage, fieldErrors } from '../../../api/errors';
import { useGoal } from '../../../savings/useGoal';
import { ReadFeedback } from '../../../savings/GoalUI';
import { entryFields, entryPreview, goalActions } from '../../../savings/goal-entry-form';
import { SavingsPendingAction, useSavingsPending } from '../../../savings/SavingsPendingAction';

export default function GoalEntry() {
  const { id, type: kind } = useLocalSearchParams<{ id: string; type?: string }>();
  const type = kind === 'RELEASE' ? 'RELEASE' : 'ALLOCATE';
  const title = type === 'ALLOCATE' ? 'Phân bổ tiền' : 'Rút về khả dụng';
  const { session, savings } = useApp(), epoch = session.epoch;
  const router = useRouter(), navigation = useNavigation();
  const { goal, wallet } = useGoal(id), pending = useSavingsPending();
  const [amount, setAmount] = useState(''), [note, setNote] = useState('');
  const amountInput = useMoneyInputError(amount);
  const [showNote, setShowNote] = useState(false);
  const [confirm, setConfirm] = useState<GoalEntryInput>(), [busy, setBusy] = useState(false);
  const [errors, setErrors] = useState<Record<string, string>>({}), [error, setError] = useState<string>();
  const lock = useRef(false);
  const snapshot = goal.data, source = wallet.data;
  const actions = snapshot && source && goalActions(snapshot, source);
  const eligible = type === 'ALLOCATE' ? actions?.allocate : actions?.release;
  const disabled = busy || !!pending.record || pending.loading || !!pending.error;
  const entered = amountInput.inputError ? undefined : entryFields({ type, amount, note }).value;
  const previewInput = confirm ?? entered;
  const preview = previewInput && snapshot && source && eligible ? entryPreview(snapshot, source, previewInput) : undefined;
  function done(goalId: string) {
    if (session.epoch === epoch && navigation.isFocused()) router.dismissTo({ pathname: '/goals/[id]', params: { id: goalId } });
  }
  function review() {
    if (amountInput.inputError) return;
    setError(undefined);
    const { value, errors } = entryFields({ type, amount, note });
    setErrors(errors);
    if (!value || !snapshot || !source || !eligible) return;
    if (!entryPreview(snapshot, source, value)) {
      setErrors({ amount: type === 'ALLOCATE' ? 'Số tiền vượt khả dụng của ví.' : 'Số tiền vượt mức đã phân bổ cho mục tiêu.' });
      void goal.reload(); void wallet.reload();
      return;
    }
    Keyboard.dismiss();
    setConfirm(value);
  }
  async function submit() {
    if (!confirm || !eligible || !preview || lock.current || disabled) return;
    lock.current = true; setBusy(true); setError(undefined);
    try {
      const receipt = await savings.createEntry(id, confirm);
      if (receipt) done(receipt.goalId);
    } catch (failure) {
      if (session.epoch !== epoch) return;
      setError(failure instanceof ClientError && failure.code === 'INSUFFICIENT_AVAILABLE_BALANCE'
        ? (type === 'ALLOCATE' ? 'Ví không còn đủ khả dụng.' : 'Số tiền rút vượt khoản đã phân bổ cho mục tiêu.')
        : errorMessage(failure));
      setErrors(fieldErrors(failure)); setConfirm(undefined);
      if (failure instanceof ClientError && failure.kind === 'api') { void goal.reload(); void wallet.reload(); }
    } finally { lock.current = false; setBusy(false); }
  }

  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <View style={[viewport.column, { paddingHorizontal: 14 }]}>
        <FinanceHeader center title={title} />
      </View>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, { paddingHorizontal: 14, paddingTop: 22, paddingBottom: 16, gap: 18 }]}>
        <SavingsPendingAction pending={pending} onDone={receipt => done(receipt.goalId)} />
        <Notice error>{error}</Notice>
        <ReadFeedback read={goal} name="mục tiêu">
          {snapshot && <Pressable accessibilityRole="button" accessibilityLabel={'Xem mục tiêu ' + snapshot.name}
            disabled={busy} onPress={() => done(snapshot.id)} style={[finance.card, finance.row, { backgroundColor: '#f1f4f5',
              minHeight: 99, paddingHorizontal: 18, paddingVertical: 10, gap: 17, borderColor: '#e8ebef' }]}>
            <FinanceIllustration kind={goalIllustration(snapshot.name)} />
            <View style={{ flex: 1, gap: 3 }}><Text style={finance.text}>Mục tiêu</Text>
              <Text style={finance.title}>{snapshot.name}</Text><Text style={finance.caption}>{snapshot.walletName} · Đã phân bổ {formatDong(snapshot.currentAmount)}</Text>
            </View><FinanceIcon name="entry-next" />
          </Pressable>}
        </ReadFeedback>
        <FinanceMoneyField label={type === 'ALLOCATE' ? 'Số tiền phân bổ' : 'Số tiền rút'} value={amount} amountInput={amountInput}
          onChangeText={value => {
            setAmount(value);
            setErrors(current => current.amount ? { ...current, amount: '' } : current);
          }} error={errors.amount} editable={!disabled && !confirm && !!eligible}
          containerStyle={{ minHeight: 62, borderWidth: 1, borderRadius: 10 }}
          inputStyle={{ fontSize: amount.length > 12 ? 23 : 32, fontWeight: '700', textAlign: 'center' }} />
        <ReadFeedback read={wallet} name="ví">
          {source && <View style={[finance.row, { minHeight: 26 }]}><FinanceIcon name="entry-wallet" />
            <Text style={finance.text}>Tiền khả dụng: {formatDong(source.available)}</Text></View>}
        </ReadFeedback>
        {source && snapshot && !eligible && <Notice>Mục tiêu hoặc ví hiện tại không cho phép thao tác này.</Notice>}
        <View style={{ overflow: 'hidden', borderRadius: 13, backgroundColor: '#edf6f4' }}>
          <Text style={[finance.title, { backgroundColor: '#e3f3ef', paddingHorizontal: 17, paddingVertical: 12 }]}>
            {type === 'ALLOCATE' ? 'Sau phân bổ' : 'Sau khi rút'}
          </Text>
          {preview ? <View style={{ paddingHorizontal: 17 }}>
            {([{ label: 'Mục tiêu', amount: preview.goal, icon: 'target' },
              { label: 'Khả dụng', amount: preview.available, icon: 'preview-wallet' },
              { label: 'Số dư ví', amount: preview.balance, icon: 'preview-coins' }] as const).map((item, index) =>
              <View key={item.label} style={[finance.row, { paddingVertical: 9, minHeight: 48, gap: 13,
                borderTopWidth: index ? 1 : 0, borderColor: '#dfece9' }]}>
                <FinanceIcon name={item.icon} /><Text style={[finance.text, { flex: 1 }]}>{item.label}</Text>
                <Text style={[finance.title, { fontSize: 20 }]}>{formatDong(item.amount)}</Text>
              </View>)}
          </View> : <Text style={[finance.body, { padding: 15 }]}>{confirm ? 'Hãy đối chiếu lại khoản tiền theo số liệu hiện tại.' : 'Nhập số tiền hợp lệ để xem số dư dự kiến.'}</Text>}
        </View>
        {showNote || note || errors.note ? <FormField label="Ghi chú (tùy chọn)" value={note} onChangeText={setNote} error={errors.note}
          editable={!disabled && !confirm && !!eligible} /> : <Pressable accessibilityRole="button" disabled={disabled || !!confirm || !eligible}
            onPress={() => setShowNote(true)} style={{ alignSelf: 'flex-start', paddingVertical: 4 }}>
          <Text style={[finance.body, { color: colors.primary, fontWeight: '700' }]}>Thêm ghi chú</Text>
        </Pressable>}
        <FinanceNote>{type === 'ALLOCATE' ? 'Phân bổ không làm tăng chi tiêu.' : 'Rút tiền chỉ trả lại phần khả dụng của ví gốc.'}</FinanceNote>
      </ScrollView>
      <FinanceActionBar>
        {confirm ? <>
          <FinanceButton title={(type === 'ALLOCATE' ? 'Phân bổ ' : 'Rút ') + formatDong(confirm.amount)}
            busy={busy} disabled={disabled || !eligible || !preview} onPress={() => { void submit(); }} />
          <FinanceButton variant="outline" compact disabled={busy} title="Quay lại chỉnh sửa" onPress={() => setConfirm(undefined)} />
        </> : <FinanceButton title={type === 'ALLOCATE' ? 'Xác nhận phân bổ' : 'Xác nhận rút'}
          disabled={disabled || !eligible || !!amountInput.inputError} onPress={review} />}
      </FinanceActionBar>
    </KeyboardAvoidingView>
  </SafeAreaView>;
}
