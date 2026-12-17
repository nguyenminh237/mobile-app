import { useState } from 'react';
import { Keyboard, Pressable, Text, View } from 'react-native';
import type { Category, VoiceDraft, WalletResponse } from '../api/contracts';
import { FinanceButton, FinanceIcon, FinanceNote, finance, formatDong } from '../components/FinanceUI';
import { FinanceMoneyField, useMoneyInputError } from '../components/FinanceMoneyField';
import { dateLabel, LedgerChoice, LedgerIcon } from '../components/LedgerUI';
import { Available } from '../components/LedgerFields';
import { CalendarDayField } from '../components/CalendarPicker';
import { FormField } from '../components/FormField';
import { colors } from '../components/ui';
import { changeVoiceType, editVoiceDraft, validateVoiceEdit, type VoiceCommand } from './draft-form';
import { BudgetPreview } from '../budgets/BudgetUI';

const types = [
  { value: 'EXPENSE', label: 'Chi' }, { value: 'INCOME', label: 'Thu' }, { value: 'TRANSFER', label: 'Chuyển ví' },
] as const;
const fieldNames: Record<string, string> = {
  actionType: 'loại giao dịch', walletId: 'ví', sourceWalletId: 'ví nguồn', destinationWalletId: 'ví đích',
  amount: 'số tiền', occurredOn: 'ngày', categoryCode: 'danh mục',
};
const warnings: Record<string, string> = {
  'Select an active wallet from your account.': 'Chọn ví đang mở của bạn.',
  'Select a matching active category.': 'Chọn danh mục đang dùng và đúng loại.',
  'Select a valid transaction date.': 'Chọn ngày giao dịch hợp lệ.',
  'Select distinct transfer wallets.': 'Chọn hai ví khác nhau.',
};

export function VoiceDraftForm({ draft, wallets, categories, blocked, busy, onConfirm, onRecordAgain, onCancel }: {
  draft: VoiceDraft; wallets: readonly WalletResponse[]; categories: readonly Category[];
  blocked: boolean; busy: boolean; onConfirm: (command: VoiceCommand) => void; onRecordAgain: () => void; onCancel: () => void;
}) {
  const original = editVoiceDraft(draft);
  const [edit, setEdit] = useState(original);
  const amountInput = useMoneyInputError(edit?.amount ?? '');
  const action = types.find(type => type.value === draft.actionType)?.label ?? 'Chưa rõ loại';
  const status = draft.status === 'READY' ? 'Đủ thông tin' : draft.status === 'NEEDS_INPUT' ? 'Cần bổ sung' : 'Chưa hỗ trợ';
  const heard = draft.transaction ?? draft.transfer;
  const walletLabel = (id: string | null) => id && (wallets.find(wallet => wallet.id === id)?.name ?? '#' + id);
  const initialValues = heard && [heard.amount && formatDong(heard.amount), heard.occurredOn && dateLabel(heard.occurredOn),
    'walletId' in heard ? [walletLabel(heard.walletId), categories.find(category => category.code === heard.categoryCode)?.label ?? heard.categoryCode].filter(Boolean).join(' · ')
      : [walletLabel(heard.sourceWalletId), walletLabel(heard.destinationWalletId)].filter(Boolean).join(' → '), heard.note].filter(Boolean).join(' · ');
  const options = wallets.filter(wallet => wallet.closedAt === null).map(wallet => ({ value: wallet.id, label: wallet.name }));
  const ready = edit && validateVoiceEdit(edit, wallets, categories);
  const errors = ready?.errors ?? {};
  return <>
    <View style={[finance.note, { backgroundColor: '#dff2ee', alignItems: 'flex-start' }]}>
      <FinanceIcon name="voice-mic" />
      <View style={{ flex: 1, gap: 4 }}>
        <Text style={finance.body}>Nội dung nhận diện</Text>
        <Text style={[finance.body, { fontWeight: '700' }]}>{draft.transcript || 'Không nghe rõ lời nói.'}</Text>
        <Text style={finance.caption}>{action} · {status}</Text>
        {!!initialValues && <Text style={finance.caption}>Gợi ý ban đầu · {initialValues}</Text>}
      </View>
    </View>
    {(draft.missingFields.length > 0 || draft.warnings.length > 0) && <View accessibilityLiveRegion="polite"
      style={{ flexDirection: 'row', padding: 14, backgroundColor: '#fff2d5', borderRadius: 12, gap: 12 }}>
      <FinanceIcon name="voice-warning" />
      <View style={{ flex: 1, gap: 4 }}>
        {draft.missingFields.length > 0 && <Text style={[finance.body, { color: '#684000', fontWeight: '700' }]}>
          {draft.missingFields.length === 1 && draft.missingFields[0] === 'amount' ? 'Chưa xác định được số tiền'
            : 'Cần bổ sung ' + draft.missingFields.map(field => fieldNames[field] ?? 'thông tin').join(', ')}
        </Text>}
        {draft.warnings.map((warning, index) => <Text key={index} style={finance.body}>{warnings[warning] ?? warning}</Text>)}
      </View>
    </View>}
    {edit && ready ? <>
      <LedgerChoice label="Loại" value={edit.type} options={types} disabled={busy} leading={<FinanceIcon name="voice-type" />}
        onPick={value => setEdit(changeVoiceType(edit, value as typeof edit.type))} />
      <FinanceMoneyField label="Số tiền" labelPlacement="inline" leading={<FinanceIcon name="voice-amount" />} amountInput={amountInput}
        placeholder="Nhập số tiền" value={edit.amount} editable={!busy} error={!edit.amount ? 'Vui lòng nhập số tiền lớn hơn 0.' : errors.amount}
        onChangeText={amount => setEdit({ ...edit, amount })} containerStyle={{ gap: 8 }}
        inputStyle={{ fontWeight: '700', fontSize: edit.amount.length > 12 ? 16 : 20 }} />
      {edit.type !== 'TRANSFER' && <LedgerChoice label="Danh mục" value={edit.categoryCode} options={categories.filter(row => row.type === edit.type)
        .map(row => ({ value: row.code, label: row.label }))} error={errors.categoryCode} disabled={busy}
        leading={<FinanceIcon name="voice-category" />} icon={edit.categoryCode === 'FOOD' ? 'food-small' : undefined}
        onPick={categoryCode => setEdit({ ...edit, categoryCode })} />}
      <CalendarDayField label="Ngày giao dịch" value={edit.occurredOn} disabled={busy} error={errors.occurredOn}
        onChange={occurredOn => setEdit({ ...edit, occurredOn })} />
      {edit.type === 'TRANSFER' ? <>
        <LedgerChoice label="Ví nguồn" value={edit.sourceWalletId} options={options} icon="wallet" error={errors.sourceWalletId}
          disabled={busy} onPick={sourceWalletId => setEdit({ ...edit, sourceWalletId })} />
        <LedgerChoice label="Ví đích" value={edit.destinationWalletId} options={options.filter(option => option.value !== edit.sourceWalletId)}
          icon="wallet" error={errors.destinationWalletId} disabled={busy}
          onPick={destinationWalletId => setEdit({ ...edit, destinationWalletId })} />
        <Text style={[finance.caption, { color: colors.ink }]}>
          {walletLabel(edit.sourceWalletId) || 'Ví nguồn'} → {walletLabel(edit.destinationWalletId) || 'Ví đích'}
        </Text>
      </> : <LedgerChoice label="Ví" value={edit.walletId} options={options} leading={<LedgerIcon name="wallet" />}
        error={errors.walletId} disabled={busy} onPick={walletId => setEdit({ ...edit, walletId })} />}
      {edit.type !== 'INCOME' && <Available wallet={ready.from} />}
      {edit.type === 'EXPENSE' && !amountInput.inputError && <BudgetPreview amount={edit.amount} date={edit.occurredOn} category={edit.categoryCode} />}
      <FormField label="Ghi chú" labelPlacement="inline" leading={<LedgerIcon name="note" />} multiline value={edit.note}
        editable={!busy} error={errors.note} onChangeText={note => setEdit({ ...edit, note })} inputStyle={{ fontSize: 18 }} />
      {draft.status === 'READY' && <FinanceNote>Kiểm tra thông tin trước khi lưu.</FinanceNote>}
    </> : <FinanceNote>Hãy ghi lại một giao dịch hoặc chuyển sang nhập tay.</FinanceNote>}
    <View style={{ gap: 12, marginTop: 'auto' }}>
      {ready && <FinanceButton title="Xác nhận và lưu" busy={busy} disabled={blocked || !ready.command || !!amountInput.inputError}
        onPress={() => {
          if (!blocked && !busy && !amountInput.inputError && ready.command) {
            Keyboard.dismiss();
            onConfirm(ready.command);
          }
        }} />}
      {draft.status === 'READY'
        ? <>
          <FinanceButton title="Hủy" variant="outline" disabled={busy} onPress={onCancel} />
          <Pressable accessibilityRole="button" accessibilityState={{ disabled: busy }} disabled={busy} onPress={onRecordAgain}
            style={{ minHeight: 44, alignItems: 'center', justifyContent: 'center' }}>
            <Text style={{ color: colors.primary, fontWeight: '700' }}>Ghi âm lại</Text>
          </Pressable>
        </>
        : <FinanceButton title="Ghi âm lại" variant="outline" icon="voice-record-again" disabled={busy} onPress={onRecordAgain} />}
    </View>
  </>;
}
