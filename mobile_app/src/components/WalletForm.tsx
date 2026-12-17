import { SafeAreaView } from 'react-native-safe-area-context';
import { useRef, useState } from 'react';
import { Keyboard, ScrollView, KeyboardAvoidingView, Platform, Pressable, Text, View } from 'react-native';
import { useApp } from './AppProvider';
import { FormField } from './FormField';
import { PendingAction } from './PendingAction';
import { usePending } from './usePending';
import { Button, Hero, Icon, Notice, viewport, colors, styles } from './ui';
import { FinanceActionBar } from './FinanceUI';
import { FinanceMoneyField, useMoneyInputError } from './FinanceMoneyField';
import { errorMessage, fieldErrors, ClientError } from '../api/errors';
import type { WalletKind } from '../api/contracts';
import { normalizeWallet } from '../wallets/validation';
export function WalletForm({ first, initialKind = 'REGULAR', onBack, onDone }: {
  first?: boolean; initialKind?: WalletKind; onBack: () => void; onDone?: (id?: string) => void;
}) {
  const { creation, session, changed } = useApp(), pending = usePending();
  const [name, setName] = useState(''), [kind, setKind] = useState<WalletKind>(initialKind), [openingBalance, setBalance] = useState('');
  const amountInput = useMoneyInputError(openingBalance);
  const [busy, setBusy] = useState(false), [errors, setErrors] = useState<Record<string, string>>({}), [message, setMessage] = useState('');
  const locked = useRef(false);
  async function submit() {
    if (locked.current || pending.loading || pending.value || pending.error || amountInput.inputError) return;
    const input = { name, kind, openingBalance };
    try { normalizeWallet(input); } catch (e) { setErrors((e as { fields: Record<string, string> }).fields); return; }
    locked.current = true; setBusy(true); setErrors({}); setMessage('');
    Keyboard.dismiss();
    try {
      const id = await creation.create(input);
      onDone?.(id);
    }
    catch (e) { setMessage(errorMessage(e)); setErrors(e instanceof ClientError && e.code === 'CONCURRENT_MODIFICATION' ? { name: e.message } : fieldErrors(e)); }
    finally { locked.current = false; setBusy(false); changed(); pending.reload(); }
  }
  const blocked = busy || pending.loading || !!pending.value || !!pending.error;
  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, { paddingHorizontal: first ? 24 : 20, paddingTop: 10, paddingBottom: 12, gap: first ? 12 : 16 }]}>
        <Pressable accessibilityRole="button" accessibilityLabel={first ? "Quay lại hệ thống" : "Quay lại"} onPress={onBack} style={{ minHeight: 32, justifyContent: 'center' }}><Icon name="back" /></Pressable>
        {first
          ? <Hero kind="wallet" title="Thiết lập ví" subtitle="Bắt đầu theo dõi tiền của bạn" />
          : <Text accessibilityRole="header" style={[styles.heading, { textAlign: 'left' }]}>Thêm ví</Text>}
        {pending.value && <PendingAction pending={pending.value} onDone={id => { pending.reload(); onDone?.(id); }} />}
        <Notice error>{pending.error ? errorMessage(pending.error) : message}</Notice>
        {!!pending.error && <Button title="Đọc lại thao tác đã lưu" onPress={pending.reload} />}
        <FormField label="Tên ví" icon="wallet" placeholder="Ví của tôi" value={name} onChangeText={setName} error={errors.name}
          editable={!blocked} autoCapitalize="sentences" containerStyle={{ backgroundColor: '#f3f5f6' }} />
        <Text style={{ color: colors.ink, fontSize: 16 }}>Loại ví</Text><View style={{ flexDirection: 'row', gap: 12 }}>
          {(['REGULAR', 'SAVINGS'] as const).map(value => <Pressable key={value} accessibilityRole="radio" accessibilityState={{ checked: kind === value, disabled: blocked }} disabled={blocked} onPress={() => setKind(value)}
            style={{ flex: 1, borderWidth: 1.5, borderColor: kind === value ? colors.primary : colors.border, backgroundColor: kind === value ? colors.tint : 'white', padding: 14, borderRadius: 12 }}><Text style={{ color: colors.ink }}>{value === 'REGULAR' ? 'Ví thường' : 'Ví tiết kiệm'}</Text></Pressable>)}
        </View>
        <View style={{ gap: 4 }}>
          <Text style={{ color: colors.ink, fontSize: 16 }}>Đơn vị tiền tệ</Text>
          <View style={{ borderWidth: 1, borderColor: colors.border, borderRadius: 12, paddingHorizontal: 16,
            flexDirection: 'row', gap: 16, alignItems: 'center', minHeight: 48 }}>
            <Icon name="coins" /><Text style={styles.text}>VND</Text>
          </View>
        </View>
        <FinanceMoneyField label="Số dư ban đầu" icon="coins" value={openingBalance} amountInput={amountInput}
          onChangeText={value => {
            setBalance(value);
            setErrors(current => current.openingBalance ? { ...current, openingBalance: '' } : current);
          }} error={errors.openingBalance} editable={!blocked} inputStyle={{ fontWeight: '700' }} />
        {first && <View style={{ flexDirection: 'row', gap: 12 }}>
          <Icon name="info" /><Text style={[styles.text, { flex: 1, fontSize: 16 }]}>Nhập số tiền bạn đang có. Số dư ban đầu chỉ được thiết lập một lần.</Text>
        </View>}
      </ScrollView>
      <FinanceActionBar inset={first ? 24 : 20}>
        <Button title={first ? 'Bắt đầu' : 'Tạo ví'} busy={busy} disabled={blocked || !!amountInput.inputError} onPress={() => { void submit(); }} />
        {first && <Pressable accessibilityRole="button" style={{ minHeight: 44, alignItems: 'center', justifyContent: 'center' }}
          onPress={() => { void session.logout(); }}><Text style={[styles.link, { fontSize: 16 }]}>Đăng xuất</Text></Pressable>}
      </FinanceActionBar>
    </KeyboardAvoidingView>
  </SafeAreaView>;
}
