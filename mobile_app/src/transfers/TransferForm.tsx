import { useCallback, useRef, useState, type ReactNode } from 'react';
import { useRouter } from 'expo-router';
import { ActivityIndicator, Keyboard, Platform, ScrollView, Text } from 'react-native';
import { ClientError, errorMessage, fieldErrors } from '../api/errors';
import type { TransferInput } from '../api/contracts';
import { useApp } from '../components/AppProvider';
import { FinanceActionBar } from '../components/FinanceUI';
import { useMoneyInputError } from '../components/FinanceMoneyField';
import { Available, LedgerFields, validateFields } from '../components/LedgerFields';
import { LedgerChoice } from '../components/LedgerUI';
import { useLedgerRead } from '../components/useLedgerRead';
import { Button, Notice, styles, viewport } from '../components/ui';
import { normalizeTransfer, vietnamToday } from '../transactions/ledger-validation';
import { walletsApi } from '../wallets/api';

export function TransferForm({ before, blocked, submit }: { before: ReactNode; blocked: boolean; submit: (input: TransferInput) => Promise<void> }) {
  const { session } = useApp(), router = useRouter();
  const wallets = useLedgerRead(useCallback(() => walletsApi(session).listWallets(), [session]));
  const [source, setSource] = useState(''), [destination, setDestination] = useState('');
  const [fields, setFields] = useState({ amount: '', occurredOn: vietnamToday(), note: '' });
  const amountInput = useMoneyInputError(fields.amount);
  const [errors, setErrors] = useState<Record<string, string>>({}), [error, setError] = useState<unknown>();
  const [busy, setBusy] = useState(false), locked = useRef(false);
  const eligible = (wallets.data?.items ?? []).filter(wallet => wallet.closedAt === null);
  const from = eligible.find(wallet => wallet.id === source), to = eligible.find(wallet => wallet.id === destination);
  const options = eligible.map(wallet => ({ value: wallet.id, label: wallet.name }));
  const disabled = busy || blocked || wallets.loading;
  async function save() {
    if (locked.current || disabled || eligible.length < 2 || amountInput.inputError) return;
    const validation = validateFields(fields, from, true);
    if (!from) validation.sourceWalletId = 'Chọn ví nguồn đang mở.';
    if (!to || source === destination) validation.destinationWalletId = 'Chọn ví đích khác ví nguồn.';
    setErrors(validation);
    setError(undefined);
    if (Object.keys(validation).length) return;
    locked.current = true;
    setBusy(true);
    Keyboard.dismiss();
    try { await submit(normalizeTransfer({ sourceWalletId: source, destinationWalletId: destination, ...fields })); }
    catch (error) {
      setError(error);
      setErrors(fieldErrors(error));
      if (error instanceof ClientError && [404, 409, 422].includes(error.status)) void wallets.reload();
    } finally { locked.current = false; setBusy(false); }
  }
  const showForm = !wallets.error && eligible.length >= 2;
  const form = <>
    <LedgerChoice label="Ví nguồn" value={source} options={options} icon="wallet" disabled={disabled} error={errors.sourceWalletId}
      onPick={id => { setSource(id); if (id === destination) setDestination(''); }} />
    <LedgerChoice label="Ví đích" value={destination} options={options.filter(row => row.value !== source)} icon="wallet"
      disabled={disabled} error={errors.destinationWalletId} onPick={setDestination} />
    {from && to && <Text style={styles.text}>{from.name} → {to.name}</Text>}
    <Available wallet={from} />
    <LedgerFields fields="amount" value={fields} onChange={value => {
      setFields(value);
      setErrors(current => current.amount ? { ...current, amount: '' } : current);
    }} disabled={disabled} errors={errors} amountInput={amountInput} />
    <LedgerFields fields="date" value={fields} onChange={setFields} disabled={disabled} errors={errors} />
    <LedgerFields fields="note" value={fields} onChange={setFields} disabled={disabled} errors={errors} />
    {!!error && !blocked && <Notice error>{errorMessage(error)}</Notice>}
  </>;
  return <>
    <ScrollView keyboardShouldPersistTaps="handled" keyboardDismissMode={Platform.OS === 'ios' ? 'interactive' : 'on-drag'}
      contentContainerStyle={[viewport.column, { paddingHorizontal: 20, paddingTop: 20, paddingBottom: 24, gap: 16 }]}>
      {before}
      {wallets.loading && !wallets.data ? <ActivityIndicator accessibilityLabel="Đang tải ví" />
        : wallets.error ? <><Notice error>{errorMessage(wallets.error)}</Notice><Button title="Tải lại ví" onPress={() => { void wallets.reload(); }} /></>
          : showForm ? form : <><Notice>Cần hai ví đang mở để chuyển tiền.</Notice>
            <Button title="Thêm ví" onPress={() => router.push('/wallet-add')} />
            <Button title="Tải lại ví" secondary onPress={() => { void wallets.reload(); }} /></>}
    </ScrollView>
    {showForm && <FinanceActionBar inset={20}>
      <Button title="Chuyển tiền" busy={busy} disabled={disabled || !!amountInput.inputError} onPress={() => { void save(); }} />
    </FinanceActionBar>}
  </>;
}
