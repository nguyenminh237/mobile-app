import { useEffect, useState, type ReactNode } from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import { errorMessage } from '../api/errors';
import { useApp } from './AppProvider';
import { CalendarDayField } from './CalendarPicker';
import { dateLabel, LedgerChoice, LedgerIcon } from './LedgerUI';
import { useScopedRead } from './useLedgerRead';
import { Button, colors, Notice } from './ui';
import { walletsApi } from '../wallets/api';
import { walletFilterId, walletFilterOptions } from '../wallets/wallet-choices';
import { normalizeFilters, type LedgerFilters as DateWalletFilters } from '../transactions/filters';

type Values = DateWalletFilters & { categoryCode?: string };

export function LedgerFilters({ onApply, value, onReset, leading, onWalletUnavailable,
  includeClosed = false, month, categoryOptions, categoryDisabled, categoryFeedback }: {
  onApply: (filter: Values) => void; value: Values; onReset?: () => void; leading?: ReactNode;
  onWalletUnavailable: () => void;
  includeClosed?: boolean; month?: string;
  categoryOptions?: readonly { value: string; label: string }[]; categoryDisabled?: boolean; categoryFeedback?: ReactNode;
}) {
  const [open, setOpen] = useState(false), [input, setInput] = useState<Values>(value);
  const [error, setError] = useState('');
  const { session } = useApp();
  const wallets = useScopedRead('wallets', [includeClosed], () => walletsApi(session).listWallets(includeClosed));
  const draftWalletId = walletFilterId(wallets.data?.items, input.walletId, includeClosed);
  const appliedWalletId = walletFilterId(wallets.data?.items, value.walletId, includeClosed);
  const walletOptions = walletFilterOptions(wallets.data?.items, includeClosed);
  const appliedWallet = walletOptions.find(option => option.value && option.value === appliedWalletId);
  const appliedCategory = categoryOptions?.find(option => option.value === value.categoryCode);
  const dateRange = [value.from && `Từ ${dateLabel(value.from)}`, value.to && `Đến ${dateLabel(value.to)}`].filter(Boolean).join(' · ');
  const applied = [appliedWallet?.label, appliedCategory?.label, dateRange].filter(Boolean);
  const selectedCategory = categoryOptions?.some(option => option.value === input.categoryCode) ? input.categoryCode : '';
  useEffect(() => {
    if (value.walletId && !appliedWalletId) onWalletUnavailable();
  }, [value.walletId, appliedWalletId, onWalletUnavailable]);
  return <>
    <View style={layout.controls}>
      {leading}
      <Pressable accessibilityRole="button" accessibilityLabel="Bộ lọc" accessibilityState={{ expanded: open }}
        style={[layout.trigger, (open || applied.length > 0) && { backgroundColor: colors.tint }]} onPress={() => {
          if (!open) { setInput(value); setError(''); }
          setOpen(!open);
        }}>
        <LedgerIcon name="filter" /><Text style={{ color: colors.ink, fontSize: 16 }}>Bộ lọc</Text>
      </Pressable>
    </View>
    {!open && applied.length > 0 && <View style={layout.applied}>
      {appliedWallet && <Text style={layout.tag}>Ví · {appliedWallet.label}</Text>}
      {appliedCategory && <Text style={layout.tag}>Danh mục · {appliedCategory.label}</Text>}
      {!!dateRange && <Text style={layout.tag}>{dateRange}</Text>}
    </View>}
    {open && <View style={layout.panel}>
      <LedgerChoice label="Ví" value={wallets.data ? draftWalletId ?? '' : ''}
        options={walletOptions}
        disabled={!wallets.data} onPick={walletId => setInput({ ...input, walletId })} />
      {!!wallets.error && <><Notice error>{errorMessage(wallets.error)}</Notice><Button secondary title="Tải lại danh sách ví" onPress={() => { void wallets.reload(); }} /></>}
      {categoryOptions && <LedgerChoice label="Danh mục" value={selectedCategory ?? ''} disabled={categoryDisabled}
        options={[{ value: '', label: 'Tất cả danh mục' }, ...categoryOptions]} onPick={categoryCode => setInput({ ...input, categoryCode })} />}
      {categoryFeedback}
      <CalendarDayField label="Từ ngày" value={input.from} anchor={input.to?.slice(0, 7) || month}
        onChange={from => setInput({ ...input, from })} onClear={() => setInput({ ...input, from: undefined })} />
      <CalendarDayField label="Đến ngày" value={input.to} anchor={input.from?.slice(0, 7) || month}
        onChange={to => setInput({ ...input, to })} onClear={() => setInput({ ...input, to: undefined })} />
      <Notice error>{error}</Notice>
      <Button title="Áp dụng bộ lọc" disabled={!!draftWalletId && !wallets.data} onPress={() => {
        try { onApply(normalizeFilters({ ...input, walletId: draftWalletId })); setError(''); setOpen(false); }
        catch (error) { setError((error as Error).message); }
      }} />
      <Button secondary title="Xóa bộ lọc" onPress={() => { setInput({}); setError(''); if (onReset) onReset(); else onApply({}); setOpen(false); }} />
    </View>}
  </>;
}

const layout = StyleSheet.create({
  controls: { flexDirection: 'row', flexWrap: 'wrap', gap: 8, alignItems: 'center', justifyContent: 'space-between' },
  trigger: { minHeight: 44, marginLeft: 'auto', alignItems: 'center', flexDirection: 'row', gap: 6,
    paddingHorizontal: 12, borderRadius: 12, borderWidth: 1, borderColor: colors.border },
  applied: { flexDirection: 'row', flexWrap: 'wrap', gap: 6 },
  tag: { backgroundColor: '#eef2f3', color: colors.ink, paddingVertical: 5, paddingHorizontal: 9, borderRadius: 8 },
  panel: { gap: 10, borderWidth: 1, borderColor: colors.border, borderRadius: 14, padding: 12, backgroundColor: colors.background },
});
