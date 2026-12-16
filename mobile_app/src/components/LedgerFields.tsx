import { useState } from 'react';
import { Text, View, type TextInputProps } from 'react-native';
import { FormField } from './FormField';
import { dateLabel, LedgerIcon, ui } from './LedgerUI';
import { styles } from './ui';
import { FinanceMoneyField, formatDong } from './FinanceUI';
import { CalendarDayField } from './CalendarPicker';
import type { LedgerFieldsValue } from '../transactions/ledger-validation';
import type { WalletResponse } from '../api/contracts';

export { validateFields, type LedgerFieldsValue } from '../transactions/ledger-validation';
export function LedgerDateField({ value, inline, error, editable, onChangeText }: Pick<TextInputProps, 'editable' | 'onChangeText'> & {
  value: string; inline?: boolean; error?: string;
}) {
  const [focused, setFocused] = useState(false);
  return <FormField label={focused && !inline ? 'Ngày (YYYY-MM-DD)' : 'Ngày'}
    labelPlacement={inline ? 'inline' : 'above'} leading={<LedgerIcon name="calendar" />}
    value={!focused && /^\d{4}-\d{2}-\d{2}$/.test(value) ? dateLabel(value) : value}
    placeholder="YYYY-MM-DD" editable={editable} error={error} onChangeText={onChangeText}
    onFocus={() => setFocused(true)} onBlur={() => setFocused(false)} />;
}

export function LedgerFields({ value, onChange, disabled, errors, fields, transactionType }: {
  value: LedgerFieldsValue; onChange: (value: LedgerFieldsValue) => void; disabled: boolean;
  errors: Record<string, string>; fields: 'amount' | 'date' | 'note';
  transactionType?: 'EXPENSE' | 'INCOME';
}) {
  return fields === 'amount' ? <FinanceMoneyField label="Số tiền (VND)" labelPlacement={transactionType ? 'hidden' : 'above'}
    placeholder="0 đ" value={value.amount}
    editable={!disabled} error={errors.amount} onChangeText={amount => onChange({ ...value, amount })}
    containerStyle={{ backgroundColor: transactionType === 'EXPENSE' ? '#fff0ee' : transactionType === 'INCOME' ? '#eaf7ed' : '#dff2ef',
      borderWidth: 0, minHeight: 82, borderRadius: 16 }}
    inputStyle={{ fontSize: value.amount.length > 12 ? 28 : 40, fontWeight: '700', textAlign: 'center' }} />
    : <>
      {fields === 'date' && <CalendarDayField label="Ngày giao dịch" value={value.occurredOn}
        disabled={disabled} error={errors.occurredOn} onChange={occurredOn => onChange({ ...value, occurredOn })} />}
      {fields === 'note' && <FormField label="Ghi chú (không bắt buộc)" multiline value={value.note} editable={!disabled} error={errors.note}
        onChangeText={note => onChange({ ...value, note })} inputStyle={{ minHeight: 72, paddingBottom: 24, textAlignVertical: 'top' }}
        trailing={<Text style={{ position: 'absolute', bottom: 6, right: 12, color: '#667085' }} pointerEvents="none">
          {Array.from(value.note).length}/255
        </Text>} />}
    </>;
}
export function Available({ wallet }: { wallet?: WalletResponse }) {
  return wallet ? <View style={ui.available}><LedgerIcon name="info" /><Text style={[styles.text, { flex: 1, fontSize: 16 }]}>
    Tiền khả dụng: <Text style={{ fontWeight: '700' }}>{formatDong(wallet.available)}</Text></Text></View> : null;
}
