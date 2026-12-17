import { useState } from 'react';
import { Pressable, Text, View } from 'react-native';
import { FormField } from '../components/FormField';
import { LedgerChoice, dateLabel } from '../components/LedgerUI';
import { FinanceIcon, FinanceIllustration, FinanceNote, finance } from '../components/FinanceUI';
import { FinanceMoneyField, type useMoneyInputError } from '../components/FinanceMoneyField';
import { Notice, colors } from '../components/ui';
import type { WalletResponse } from '../api/contracts';
import { goalWallets, type GoalFields } from './goal-form';

export type GoalDraft = GoalFields & { walletId: string };
export function GoalForm({ draft, update, errors, wallets, addWallet, fixedWallet, disabled, amountInput }: {
  draft: GoalDraft; update: (draft: GoalDraft) => void; errors: Record<string, string>; wallets: WalletResponse[];
  addWallet?: () => void; fixedWallet?: string; disabled: boolean; amountInput: ReturnType<typeof useMoneyInputError>;
}) {
  const savings = goalWallets(wallets);
  const updateField = (name: keyof GoalDraft) => (value: string) => update({ ...draft, [name]: value });
  const fieldStyle = { borderRadius: 10, borderWidth: 1, paddingHorizontal: 16 };
  const [dateFocused, setDateFocused] = useState(false);
  const displayDate = !dateFocused && /^\d{4}-\d{2}-\d{2}$/.test(draft.deadline) ? dateLabel(draft.deadline) : draft.deadline;
  return <View style={{ gap: 18, paddingHorizontal: 6 }}>
    {addWallet && <View style={{ alignSelf: 'center', paddingVertical: 8 }}><FinanceIllustration kind="travel" /></View>}
    <FormField label="Tên mục tiêu" autoCapitalize="sentences" placeholder="Ví dụ: Du lịch Đà Nẵng" value={draft.name}
      onChangeText={updateField('name')} containerStyle={fieldStyle} error={errors.name} editable={!disabled} />
    <FinanceMoneyField label="Số tiền mục tiêu (VND)" value={draft.targetAmount} amountInput={amountInput}
      onChangeText={updateField('targetAmount')} containerStyle={fieldStyle} error={errors.targetAmount} editable={!disabled} />
    <FormField label="Hạn hoàn thành" placeholder="YYYY-MM-DD" value={displayDate}
      onFocus={() => setDateFocused(true)} onBlur={() => setDateFocused(false)}
      onChangeText={updateField('deadline')} containerStyle={fieldStyle} trailing={<FinanceIcon name="calendar" />}
      error={errors.deadline} editable={!disabled} />
    {addWallet && <>
      <LedgerChoice label="Ví tiết kiệm" value={savings.some(w => w.id === draft.walletId) ? draft.walletId : ''}
        options={savings.map(w => ({ value: w.id, label: w.name }))} icon="wallet"
        onPick={updateField('walletId')} error={errors.walletId} disabled={disabled} />
      {!savings.length && <Notice>Chưa có ví tiết kiệm đang mở.</Notice>}
      <Pressable accessibilityRole="button" accessibilityState={{ disabled }} disabled={disabled} onPress={addWallet}
        style={{ alignSelf: 'flex-start', paddingVertical: 6, opacity: disabled ? 0.5 : 1, marginTop: -12 }}>
        <Text style={[finance.body, { color: colors.primary, fontWeight: '700' }]}>Thêm ví</Text>
      </Pressable>
      <FinanceNote>Bạn có thể phân bổ tiền sau khi tạo mục tiêu.</FinanceNote>
    </>}
    {fixedWallet && <Text style={finance.body}>Ví tiết kiệm · {fixedWallet}</Text>}
  </View>;
}
