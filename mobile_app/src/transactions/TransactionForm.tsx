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
import { BudgetPreview } from '../budgets/BudgetUI';

export type TransactionDraft = Pick<TransactionResponse, 'type' | 'walletId' | 'categoryCode' | 'amount' | 'occurredOn' | 'note'>;

export function TransactionForm({ initial, draft, expenseOnly = false, blocked = false, submit }: {
  initial?: TransactionResponse; blocked?: boolean;
  draft?: TransactionDraft; expenseOnly?: boolean;
  submit: (input: TransactionInput) => Promise<void>;
}) {
  const { session } = useApp();
  const seed = initial ?? draft;
  const [type, setType] = useState(expenseOnly ? 'EXPENSE' : seed?.type ?? 'EXPENSE');
  const [walletId, setWallet] = useState(seed?.walletId ?? ''), [categoryCode, setCategory] = useState(seed?.categoryCode ?? '');
  const [fields, setFields] = useState({ amount: seed?.amount ?? '', occurredOn: seed?.occurredOn ?? vietnamToday(), note: seed?.note ?? '' });
  const [busy, setBusy] = useState(false), [error, setError] = useState<unknown>(), [errors, setErrors] = useState<Record<string, string>>({});
  const locked = useRef(false);
  const wallets = useLedgerRead(useCallback(() => walletsApi(session).listWallets(), [session]));
  const categories = useLedgerRead(useCallback(() => listCategories(session, type), [session, type]));
  const eligible = (wallets.data?.items ?? []).filter(wallet => wallet.closedAt === null);
  const wallet = eligible.find(wallet => wallet.id === walletId);
  const activeCategories = (categories.data?.items ?? []).filter(row => row.type === type);
  useEffect(() => {
    if (!draft && !walletId && eligible.length === 1) setWallet(eligible[0].id);
    if (draft && walletId && wallets.data && !wallet) {
      setWallet('');
      setErrors(current => ({ ...current, walletId: 'Ví cũ đã đóng. Hãy chọn ví đang mở.' }));
    }
  }, [walletId, eligible, draft, wallet, wallets.data]);
  useEffect(() => {
    if (categoryCode && !categories.loading && !categories.error && !activeCategories.some(row => row.code === categoryCode)) {
      setCategory('');
      if (draft) setErrors(current => ({ ...current, categoryCode: 'Danh mục cũ không còn sử dụng. Hãy chọn danh mục khác.' }));
    }
  }, [categoryCode, categories.loading, categories.error, activeCategories, draft]);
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
    {!expenseOnly && <LedgerChips><LedgerChip wide expense label="Chi" icon="arrow-up" selected={type === 'EXPENSE'} disabled={disabled}
      onPress={() => { if (type !== 'EXPENSE') { setCategory(''); setType('EXPENSE'); } }} />
      <LedgerChip wide label="Thu" icon="arrow-down" selected={type === 'INCOME'} disabled={disabled}
        onPress={() => { if (type !== 'INCOME') { setCategory(''); setType('INCOME'); } }} /></LedgerChips>}
    <LedgerFields fields="amount" value={fields} onChange={setFields} disabled={disabled} errors={errors} transactionType={type} />
    <LedgerChoice label="Danh mục" value={categoryCode} options={activeCategories.map(row => ({ value: row.code, label: row.label }))}
      icon={categoryCode === 'FOOD' ? 'food-small' : undefined} error={errors.categoryCode}
      disabled={disabled || categories.loading || !!categories.error} onPick={value => {
        setCategory(value); setErrors(current => ({ ...current, categoryCode: '' }));
      }} />
    <LedgerChoice label="Ví" value={walletId} options={eligible.map(row => ({ value: row.id, label: row.name }))}
      error={errors.walletId} icon="wallet" disabled={disabled || wallets.loading || !!wallets.error} onPick={value => {
        setWallet(value); setErrors(current => ({ ...current, walletId: '' }));
      }} />
    <Available wallet={wallet} />
    <LedgerFields fields="date" value={fields} onChange={value => {
      setFields(value);
      setErrors(current => ({ ...current, occurredOn: '' }));
    }} disabled={disabled} errors={errors} />
    <LedgerFields fields="note" value={fields} onChange={setFields} disabled={disabled} errors={errors} />
    {!initial && type === 'EXPENSE' && <BudgetPreview amount={fields.amount} date={fields.occurredOn} category={categoryCode} />}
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
