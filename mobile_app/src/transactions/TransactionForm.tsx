import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, View } from 'react-native';
import type { TransactionInput, TransactionResponse } from '../api/contracts';
import { ClientError, errorMessage, fieldErrors } from '../api/errors';
import { useApp } from '../components/AppProvider';
import { Available, LedgerFields, validateFields } from '../components/LedgerFields';
import { LedgerChip, LedgerChips, LedgerChoice } from '../components/LedgerUI';
import { useLedgerRead } from '../components/useLedgerRead';
import { Button, Notice } from '../components/ui';
import { walletsApi } from '../wallets/api';
import { listCategories } from './categories-api';
import { normalizeTransaction, vietnamToday } from './ledger-validation';

export function TransactionForm({ initial, blocked = false, submit }: {
  initial?: TransactionResponse; blocked?: boolean;
  submit: (input: TransactionInput) => Promise<void>;
}) {
  const { session } = useApp();
  const [type, setType] = useState(initial?.type ?? 'EXPENSE');
  const [walletId, setWallet] = useState(initial?.walletId ?? ''), [categoryCode, setCategory] = useState(initial?.categoryCode ?? '');
  const [fields, setFields] = useState({ amount: initial?.amount ?? '', occurredOn: initial?.occurredOn ?? vietnamToday(), note: initial?.note ?? '' });
  const [busy, setBusy] = useState(false), [error, setError] = useState<unknown>(), [errors, setErrors] = useState<Record<string, string>>({});
  const locked = useRef(false);
  const wallets = useLedgerRead(useCallback(() => walletsApi(session).listWallets(), [session]));
  const categories = useLedgerRead(useCallback(() => listCategories(session, type), [session, type]));
  const eligible = (wallets.data?.items ?? []).filter(wallet => wallet.closedAt === null);
  const wallet = eligible.find(wallet => wallet.id === walletId);
  const activeCategories = (categories.data?.items ?? []).filter(row => row.type === type);
  useEffect(() => {
    if (!walletId && eligible.length === 1) setWallet(eligible[0].id);
  }, [walletId, eligible]);
  useEffect(() => {
    if (categoryCode && !categories.loading && !categories.error && !activeCategories.some(row => row.code === categoryCode)) setCategory('');
  }, [categoryCode, categories.loading, categories.error, activeCategories]);
  async function save() {
    if (locked.current || blocked || categories.loading || wallets.loading) return;
    const validation = validateFields(fields, wallet, !initial && type === 'EXPENSE');
    if (!wallet) validation.walletId = 'Chọn ví đang mở.';
    if (!activeCategories.some(row => row.code === categoryCode)) validation.categoryCode = 'Chọn danh mục phù hợp.';
    setErrors(validation);
    setError(undefined);
    if (Object.keys(validation).length) return;
    locked.current = true;
    setBusy(true);
    try { await submit(normalizeTransaction({ type, categoryCode, walletId, ...fields })); }
    catch (error) {
      setError(error);
      setErrors(fieldErrors(error));
      if (error instanceof ClientError && [404, 409, 422].includes(error.status)) void wallets.reload();
    } finally { locked.current = false; setBusy(false); }
  }
  const disabled = busy || blocked;
  return <>
    <LedgerChips><LedgerChip wide expense label="Chi" icon="arrow-up" selected={type === 'EXPENSE'} disabled={disabled}
      onPress={() => { if (type !== 'EXPENSE') { setCategory(''); setType('EXPENSE'); } }} />
      <LedgerChip wide label="Thu" icon="arrow-down" selected={type === 'INCOME'} disabled={disabled}
        onPress={() => { if (type !== 'INCOME') { setCategory(''); setType('INCOME'); } }} /></LedgerChips>
    <LedgerFields fields="amount" value={fields} onChange={setFields} disabled={disabled} errors={errors} transactionType={type} />
    <LedgerChoice label="Danh mục" value={categoryCode} options={activeCategories.map(row => ({ value: row.code, label: row.label }))}
      icon={categoryCode === 'FOOD' ? 'food-small' : undefined} error={errors.categoryCode}
      disabled={disabled || categories.loading || !!categories.error} onPick={setCategory} />
    <LedgerFields fields="date" value={fields} onChange={setFields} disabled={disabled} errors={errors} />
    <LedgerChoice label="Ví" value={walletId} options={eligible.map(row => ({ value: row.id, label: row.name }))}
      error={errors.walletId} icon="wallet" disabled={disabled || wallets.loading || !!wallets.error} onPick={setWallet} />
    <LedgerFields fields="note" value={fields} onChange={setFields} disabled={disabled} errors={errors} />
    <Available wallet={wallet} />
    {(wallets.loading || categories.loading) && <ActivityIndicator accessibilityLabel="Đang tải ví và danh mục" />}
    {!!wallets.error && <><Notice error>{errorMessage(wallets.error)}</Notice><Button secondary title="Tải lại ví" onPress={() => { void wallets.reload(); }} /></>}
    {!!categories.error && <><Notice error>{errorMessage(categories.error)}</Notice><Button secondary title="Tải lại danh mục" onPress={() => { void categories.reload(); }} /></>}
    {!!error && !blocked && <Notice error>{errorMessage(error)}</Notice>}
    <View style={!initial && { marginTop: 'auto' }}>
      <Button title={initial ? 'Lưu thay đổi' : 'Lưu giao dịch'} busy={busy}
        disabled={disabled || wallets.loading || categories.loading || !!wallets.error || !!categories.error} onPress={() => { void save(); }} />
    </View>
  </>;
}
