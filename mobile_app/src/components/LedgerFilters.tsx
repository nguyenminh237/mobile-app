import { useCallback, useState, type ReactNode } from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import { errorMessage } from '../api/errors';
import { useApp } from './AppProvider';
import { FormField } from './FormField';
import { LedgerChoice, LedgerIcon } from './LedgerUI';
import { useLedgerRead } from './useLedgerRead';
import { Button, colors, Notice } from './ui';
import { walletsApi } from '../wallets/api';
import { normalizeFilters, type LedgerFilters as Values } from '../transactions/filters';

export function LedgerFilters({ onApply, extra, value, onReset, leading }: {
  onApply: (filter: Values) => void; extra?: ReactNode; value: Values; onReset?: () => void; leading?: ReactNode;
}) {
  const [open, setOpen] = useState(false), [input, setInput] = useState<Values>(value);
  const [error, setError] = useState('');
  const { session } = useApp();
  const wallets = useLedgerRead(useCallback(() => walletsApi(session).listWallets(true), [session]));
  return <>
    <View style={layout.controls}>
      {leading}
      <Pressable accessibilityRole="button" accessibilityLabel="Bộ lọc" accessibilityState={{ expanded: open }}
        style={[layout.trigger, open && { backgroundColor: colors.tint }]} onPress={() => {
          if (!open) { setInput(value); setError(''); }
          setOpen(!open);
        }}>
        <LedgerIcon name="filter" /><Text style={{ color: colors.ink, fontSize: 16 }}>Bộ lọc</Text>
      </Pressable>
    </View>
    {open && <View style={layout.panel}>
      <LedgerChoice label="Ví" value={input.walletId ?? ''}
        options={[{ value: '', label: 'Tất cả ví' }, ...(wallets.data?.items ?? []).map(wallet => ({
          value: wallet.id, label: wallet.name + (wallet.closedAt ? ' (đã đóng)' : ''),
        }))]} onPick={walletId => setInput({ ...input, walletId })} />
      {!!wallets.error && <><Notice error>{errorMessage(wallets.error)}</Notice><Button secondary title="Tải lại danh sách ví" onPress={() => { void wallets.reload(); }} /></>}
      <FormField label="Từ ngày (YYYY-MM-DD)" leading={<LedgerIcon name="calendar" />} value={input.from ?? ''}
        onChangeText={from => setInput({ ...input, from })} />
      <FormField label="Đến ngày (YYYY-MM-DD)" value={input.to ?? ''} onChangeText={to => setInput({ ...input, to })} />
      {extra}
      <Notice error>{error}</Notice>
      <Button title="Áp dụng bộ lọc" onPress={() => {
        try { onApply(normalizeFilters(input)); setError(''); setOpen(false); }
        catch (error) { setError((error as Error).message); }
      }} />
      <Button secondary title="Xóa bộ lọc" onPress={() => { setInput({}); setError(''); if (onReset) onReset(); else onApply({}); setOpen(false); }} />
    </View>}
  </>;
}

const layout = StyleSheet.create({
  controls: { flexDirection: 'row', flexWrap: 'wrap', gap: 8, alignItems: 'center', justifyContent: 'space-between' },
  trigger: { minHeight: 42, marginLeft: 'auto', alignItems: 'center', flexDirection: 'row', gap: 6,
    paddingHorizontal: 12, borderRadius: 12, borderWidth: 1, borderColor: colors.border },
  panel: { gap: 12, borderWidth: 1, borderColor: colors.border, borderRadius: 14, padding: 12 },
});
