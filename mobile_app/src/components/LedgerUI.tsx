import { useState, type ReactNode } from 'react';
import { Pressable, Text, View, StyleSheet } from 'react-native';
import { Image } from 'expo-image';
import { useRouter } from 'expo-router';
import { colors, Notice, styles } from './ui';

const icons = {
  'arrow-up': [require('../../assets/ledger/arrow-up.svg'), 24],
  'arrow-down': [require('../../assets/ledger/arrow-down.svg'), 24],
  'back': [require('../../assets/ledger/back.svg'), 24],
  'calendar': [require('../../assets/ledger/calendar.svg'), 24],
  'wallet': [require('../../assets/ledger/wallet.svg'), 24],
  'info': [require('../../assets/ledger/info.svg'), 22],
  'food-small': [require('../../assets/ledger/food-small.svg'), 22],
  'chevron': [require('../../assets/ledger/chevron.svg'), 20],
  'chevron-row': [require('../../assets/ledger/chevron-row.svg'), 18],
  'chevron-down': [require('../../assets/ledger/chevron-down.svg'), 20],
  'filter': [require('../../assets/ledger/filter.svg'), 20],
  'plus': [require('../../assets/ledger/plus.svg'), 28],
  'food': [require('../../assets/ledger/food.svg'), 28],
  'coffee': [require('../../assets/ledger/coffee.svg'), 28],
  'shopping': [require('../../assets/ledger/shopping.svg'), 28],
  'income': [require('../../assets/ledger/income.svg'), 28],
  'food-detail': [require('../../assets/ledger/food-detail.svg'), 34],
  'calendar-detail': [require('../../assets/ledger/calendar-detail.svg'), 22],
  'wallet-detail': [require('../../assets/ledger/wallet-detail.svg'), 22],
  'note': [require('../../assets/ledger/note.svg'), 22],
  'mic': [require('../../assets/ledger/mic.svg'), 22],
  'edit': [require('../../assets/ledger/edit.svg'), 24],
  'delete': [require('../../assets/ledger/delete.svg'), 24],
} as const;
export type LedgerGlyph = keyof typeof icons;
export function LedgerIcon({ name }: { name: LedgerGlyph }) {
  const [source, size] = icons[name];
  return <Image source={source} style={{ width: size, height: size }} contentFit="contain" accessible={false} />;
}
export function LedgerHeader({ title, add }: { title: string; add?: () => void }) {
  const router = useRouter();
  return <View style={ui.header}>
    <Pressable accessibilityRole="button" accessibilityLabel="Quay lại" hitSlop={10}
      onPress={() => router.canGoBack() ? router.back() : router.replace('/overview')}><LedgerIcon name="back" /></Pressable>
    <Text accessibilityRole="header" style={ui.title}>{title}</Text>
    {add && <Pressable accessibilityRole="button" accessibilityLabel="Thêm" style={ui.add} onPress={add}><LedgerIcon name="plus" /></Pressable>}
  </View>;
}
type LedgerOption = { value: string; label: string; disabled?: boolean };

export function LedgerChoice({ label, value, options, onPick, disabled, error, icon, leading, renderOptionAction }: {
  label: string; value: string; options: readonly LedgerOption[];
  onPick: (value: string) => void; disabled?: boolean; error?: string; icon?: LedgerGlyph; leading?: ReactNode;
  renderOptionAction?: (option: LedgerOption) => ReactNode;
}) {
  const [open, setOpen] = useState(false);
  const selected = options.find(option => option.value === value)?.label ?? value;
  return <View style={{ gap: 4 }}>
    {!leading && <Text style={{ color: colors.ink }}>{label}</Text>}
    <Pressable accessibilityRole="button" accessibilityLabel={selected ? `${label}, ${selected}` : label} accessibilityState={{ expanded: open && !disabled, disabled }}
      disabled={disabled} style={ui.selector} onPress={() => setOpen(value => !value)}>
      {leading && <>{leading}<Text style={ui.inlineLabel}>{label}</Text></>}
      {icon && <LedgerIcon name={icon} />}
      <Text style={[styles.text, { flex: 1 }]}>{selected || 'Chọn ' + label.toLowerCase()}</Text>
      <LedgerIcon name={open ? "chevron-down" : "chevron"} />
    </Pressable>
    {open && !disabled && options.map(option => <View key={option.value} style={renderOptionAction && ui.optionRow}>
      <Pressable accessibilityRole="radio" accessibilityState={{ checked: option.value === value, disabled: option.disabled }} disabled={option.disabled}
        style={[ui.selector, renderOptionAction && { flex: 1 }, option.value === value && { backgroundColor: colors.tint }]}
        onPress={() => { onPick(option.value); setOpen(false); }}>
        <Text style={[styles.text, renderOptionAction && { flexShrink: 1 }, option.disabled && { color: colors.muted }]}>{option.label}</Text>
      </Pressable>
      {renderOptionAction?.(option)}
    </View>)}
    <Notice error>{error}</Notice>
  </View>;
}
export function LedgerChips({ children }: { children: ReactNode }) {
  return <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>{children}</View>;
}
export function LedgerChip({ label, selected, onPress, icon, wide, expense, disabled }: {
  label: string; selected?: boolean; onPress: () => void; icon?: LedgerGlyph; wide?: boolean; expense?: boolean; disabled?: boolean;
}) {
  return <Pressable accessibilityRole="button" accessibilityState={{ selected, disabled }} disabled={disabled} onPress={onPress}
    style={[ui.chip, wide && { flex: 1, borderRadius: 12, minHeight: 48 }, selected && { backgroundColor: expense ? '#ef332f' : colors.primary }]}>
    {icon && <LedgerIcon name={icon} />}
    <Text style={{ fontSize: 16, fontWeight: selected ? '700' : '400', color: selected ? 'white' : colors.ink }}>{label}</Text>
  </Pressable>;
}
export function LedgerRow({ title, subtitle, amount, onPress, icon, expense, last }: {
  title: string; subtitle: string; amount: string; onPress: () => void; icon?: LedgerGlyph; expense?: boolean; last?: boolean;
}) {
  return <Pressable accessibilityRole="button" onPress={onPress} style={[ui.row, last && { borderBottomWidth: 0 }]}>
    {icon && <View style={[ui.badge, { backgroundColor: expense ? '#fff0ee' : '#eaf7ed' }]}><LedgerIcon name={icon} /></View>}
    <View style={{ flex: 1 }}><Text style={[styles.text, { fontWeight: '700' }]} numberOfLines={1}>{title}</Text>
      <Text style={{ color: colors.ink }} numberOfLines={2}>{subtitle}</Text></View>
    <Text style={[ui.amount, { color: expense ? '#db392b' : '#006c3a' }]} numberOfLines={2}>{amount}</Text>
    <LedgerIcon name="chevron-row" />
  </Pressable>;
}
export function dateLabel(date: string) { return date.split('-').reverse().join('/'); }
export function transactionSourceLabel(source: 'MANUAL' | 'VOICE') { return source === 'VOICE' ? 'Giọng nói' : 'Nhập tay'; }
export const ui = StyleSheet.create({
  header: { flexDirection: 'row', gap: 40, minHeight: 58, alignItems: 'center', paddingHorizontal: 10 },
  title: { flex: 1, fontSize: 24, lineHeight: 30, fontWeight: '700', color: colors.ink },
  add: { minWidth: 46, minHeight: 46, alignItems: 'center', justifyContent: 'center', borderRadius: 14, backgroundColor: colors.primary },
  selector: { minHeight: 49, borderWidth: 1, borderColor: colors.border, borderRadius: 12, paddingHorizontal: 14, paddingVertical: 8, flexDirection: 'row', gap: 10, alignItems: 'center' },
  optionRow: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  inlineLabel: { color: colors.ink, fontSize: 16, minWidth: 80 },
  chip: { paddingHorizontal: 16, minHeight: 42, borderRadius: 22, backgroundColor: '#f0f7f7', flexDirection: 'row', gap: 8, alignItems: 'center', justifyContent: 'center' },
  row: { minHeight: 74, flexDirection: 'row', alignItems: 'center', gap: 12, paddingHorizontal: 4, paddingVertical: 10, borderBottomWidth: 1, borderColor: '#e8ebef' },
  amount: { fontSize: 17, fontWeight: '700', maxWidth: '49%', textAlign: 'right' },
  badge: { width: 50, height: 50, borderRadius: 16, alignItems: 'center', justifyContent: 'center' },
  day: { color: colors.ink, backgroundColor: '#eef0f2', padding: 8, borderRadius: 10 },
  available: { backgroundColor: '#dff1ee', padding: 12, borderRadius: 12, flexDirection: 'row', gap: 8, alignItems: 'center' },
});
