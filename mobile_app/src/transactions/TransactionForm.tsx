import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import { ActivityIndicator, Keyboard, Modal, Platform, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import type { TransactionInput, TransactionResponse } from '../api/contracts';
import { ClientError, errorMessage, fieldErrors } from '../api/errors';
import { useApp } from '../components/AppProvider';
import { useMoneyInputError } from '../components/FinanceMoneyField';
import { Available, LedgerFields, validateFields } from '../components/LedgerFields';
import { LedgerChip, LedgerChips, LedgerChoice, LedgerIcon } from '../components/LedgerUI';
import { useLedgerRead } from '../components/useLedgerRead';
import { Button, colors, Notice, styles, viewport } from '../components/ui';
import { walletsApi } from '../wallets/api';
import { formatVnd } from '../wallets/money';
import { listCategories } from './categories-api';
import { normalizeTransaction, vietnamToday, type TransactionTemplateFields } from './ledger-validation';
import type { TransactionTemplate } from './transaction-template-store';
import { BudgetPreview } from '../budgets/BudgetUI';

export type TransactionDraft = Pick<TransactionResponse, 'type' | 'walletId' | 'categoryCode' | 'amount' | 'occurredOn' | 'note'>;
const walletUnavailable = 'Ví cũ không còn khả dụng. Hãy chọn ví đang mở.';
const categoryUnavailable = 'Danh mục cũ không còn sử dụng. Hãy chọn danh mục khác.';

export function TransactionForm({ initial, draft, expenseOnly = false, blocked = false, screen, templates, submit }: {
  initial?: TransactionResponse; blocked?: boolean;
  draft?: TransactionDraft; expenseOnly?: boolean;
  screen?: { before?: ReactNode; focusAmount?: boolean; onCancel?: () => void };
  templates?: {
    items: readonly TransactionTemplate[];
    save: (input: TransactionTemplateFields) => Promise<void>;
    remove: (id: string) => Promise<void>;
  };
  submit: (input: TransactionInput) => Promise<void>;
}) {
  const { session } = useApp();
  const seed = initial ?? draft;
  const [type, setType] = useState(expenseOnly ? 'EXPENSE' : seed?.type ?? 'EXPENSE');
  const [walletId, setWallet] = useState(seed?.walletId ?? ''), [categoryCode, setCategory] = useState(seed?.categoryCode ?? '');
  const [fields, setFields] = useState({ amount: seed?.amount ?? '', occurredOn: seed?.occurredOn ?? vietnamToday(), note: seed?.note ?? '' });
  const [operation, setOperation] = useState<'transaction' | 'template' | 'remove-template'>();
  const [error, setError] = useState<unknown>(), [errors, setErrors] = useState<Record<string, string>>({});
  const [templateFeedback, setTemplateFeedback] = useState<{ message: string; error?: boolean }>();
  const [templateToDelete, setTemplateToDelete] = useState<{ value: string; label: string }>();
  const [deleteError, setDeleteError] = useState('');
  const amountInput = useMoneyInputError(fields.amount);
  const [amountFocused, setAmountFocused] = useState(false);
  const locked = useRef(false);
  const wallets = useLedgerRead(useCallback(() => walletsApi(session).listWallets(), [session]));
  const categories = useLedgerRead(useCallback(() => listCategories(session), [session]));
  const eligible = (wallets.data?.items ?? []).filter(wallet => wallet.closedAt === null);
  const wallet = eligible.find(wallet => wallet.id === walletId);
  const category = categories.data?.items.find(row => row.type === type && row.code === categoryCode);
  const choicesLoading = wallets.loading || categories.loading;
  const choicesUnavailable = !!wallets.error || !!categories.error;
  useEffect(() => {
    if (!draft && !walletId && !errors.walletId && eligible.length === 1) setWallet(eligible[0].id);
    if (walletId && wallets.data && !wallet) {
      setWallet('');
      setErrors(current => ({ ...current, walletId: walletUnavailable }));
    }
  }, [walletId, eligible, draft, wallet, wallets.data, errors.walletId]);
  useEffect(() => {
    if (categoryCode && categories.data && !category) {
      setCategory('');
      setErrors(current => ({ ...current, categoryCode: categoryUnavailable }));
    }
  }, [categoryCode, categories.data, category]);

  function applyTemplate(id: string) {
    const template = templates?.items.find(row => row.id === id);
    if (!template || locked.current || blocked || choicesLoading || choicesUnavailable) return;
    const hasWallet = eligible.some(row => row.id === template.walletId);
    const hasCategory = categories.data?.items.some(row => row.type === template.type && row.code === template.categoryCode);
    Keyboard.dismiss();
    setType(template.type);
    setWallet(hasWallet ? template.walletId : '');
    setCategory(hasCategory ? template.categoryCode : '');
    setFields({ amount: template.amount, note: template.note ?? '', occurredOn: vietnamToday() });
    setErrors({ walletId: hasWallet ? '' : walletUnavailable, categoryCode: hasCategory ? '' : categoryUnavailable });
    amountInput.setInputError('');
    setError(undefined);
    setTemplateFeedback(undefined);
  }

  async function save(target: 'transaction' | 'template') {
    const savingTemplate = target === 'template';
    if (locked.current || blocked || amountInput.inputError || choicesLoading || choicesUnavailable) return;
    const validation = validateFields(fields, wallet, !savingTemplate && !initial && type === 'EXPENSE');
    if (savingTemplate) delete validation.occurredOn;
    if (!wallet) validation.walletId = errors.walletId || 'Chọn ví đang mở.';
    if (!category) validation.categoryCode = errors.categoryCode || 'Chọn danh mục phù hợp.';
    setErrors(validation);
    setError(undefined);
    setTemplateFeedback(undefined);
    if (Object.keys(validation).length) return;
    locked.current = true;
    setOperation(target);
    Keyboard.dismiss();
    try {
      const { occurredOn, ...reusableFields } = fields;
      const input = { type, categoryCode, walletId, ...reusableFields };
      if (savingTemplate) {
        if (!templates) return;
        await templates.save(input);
        setTemplateFeedback({ message: 'Đã lưu mẫu giao dịch.' });
      } else {
        await submit(normalizeTransaction({ ...input, occurredOn }));
      }
    } catch (error) {
      if (savingTemplate) setTemplateFeedback({ message: errorMessage(error), error: true });
      else {
        setError(error);
        setErrors(fieldErrors(error));
        if (error instanceof ClientError && [404, 409, 422].includes(error.status)) void wallets.reload();
      }
    } finally { locked.current = false; setOperation(undefined); }
  }

  async function deleteTemplate() {
    if (!templates || !templateToDelete || locked.current) return;
    locked.current = true;
    setOperation('remove-template');
    setDeleteError('');
    setTemplateFeedback(undefined);
    try {
      await templates.remove(templateToDelete.value);
      setTemplateToDelete(undefined);
      setTemplateFeedback({ message: 'Đã xóa mẫu giao dịch.' });
    } catch (error) {
      setDeleteError(errorMessage(error));
    } finally { locked.current = false; setOperation(undefined); }
  }

  function cancelTemplateDeletion() {
    if (!locked.current) setTemplateToDelete(undefined);
  }

  const deletingTemplate = operation === 'remove-template';
  const disabled = !!operation || blocked;
  const saveDisabled = disabled || !!amountInput.inputError || choicesLoading || choicesUnavailable;
  const allCategories = categories.data?.items ?? [];
  const templateOptions = templates?.items.map(template => {
    const label = allCategories.find(row => row.code === template.categoryCode && row.type === template.type)?.label;
    const walletName = wallets.data?.items.find(row => row.id === template.walletId)?.name;
    const name = [template.note, label ?? template.categoryCode].filter(Boolean).join(' · ');
    const kind = template.type === 'EXPENSE' ? 'Chi' : 'Thu';
    return { value: template.id, label: `${name} · ${kind} ${formatVnd(template.amount)} · ${walletName ?? 'Ví cũ'}`,
      disabled: blocked || choicesLoading || choicesUnavailable };
  });
  const form = <>
    {!!templateOptions?.length && <LedgerChoice label="Mẫu giao dịch" value="" options={templateOptions}
      disabled={!!operation} onPick={applyTemplate} renderOptionAction={option =>
        <Pressable accessibilityRole="button" accessibilityLabel={`Xóa mẫu ${option.label}`} style={layout.removeTemplate}
          onPress={() => {
            if (locked.current) return;
            Keyboard.dismiss();
            setDeleteError('');
            setTemplateToDelete(option);
          }}><LedgerIcon name="delete" /></Pressable>} />}
    {!expenseOnly && <LedgerChips><LedgerChip wide expense label="Chi" icon="arrow-up" selected={type === 'EXPENSE'} disabled={disabled}
      onPress={() => { if (type !== 'EXPENSE') { setCategory(''); setType('EXPENSE'); } }} />
      <LedgerChip wide label="Thu" icon="arrow-down" selected={type === 'INCOME'} disabled={disabled}
        onPress={() => { if (type !== 'INCOME') { setCategory(''); setType('INCOME'); } }} /></LedgerChips>}
    <LedgerFields fields="amount" value={fields} onChange={value => {
      setFields(value);
      setErrors(current => current.amount ? { ...current, amount: '' } : current);
    }} disabled={disabled} errors={errors} transactionType={type} amountInput={amountInput}
      focusOnOpen={screen?.focusAmount} onFocusChange={screen ? setAmountFocused : undefined} />
    <LedgerChoice label="Danh mục" value={categoryCode} options={allCategories.filter(row => row.type === type).map(row => ({ value: row.code, label: row.label }))}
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
    {choicesLoading && <ActivityIndicator accessibilityLabel="Đang tải ví và danh mục" />}
    {!!wallets.error && <><Notice error>{errorMessage(wallets.error)}</Notice><Button secondary title="Tải lại ví" onPress={() => { void wallets.reload(); }} /></>}
    {!!categories.error && <><Notice error>{errorMessage(categories.error)}</Notice><Button secondary title="Tải lại danh mục" onPress={() => { void categories.reload(); }} /></>}
    {!!error && !blocked && <Notice error>{errorMessage(error)}</Notice>}
  </>;
  const saveButton = <Button title={initial ? 'Lưu thay đổi' : 'Lưu giao dịch'} busy={operation === 'transaction'}
    disabled={saveDisabled} onPress={() => { void save('transaction'); }} />;

  if (!screen) return <>{form}<View style={!initial && { marginTop: 'auto' }}>{saveButton}</View></>;
  return <>
    <ScrollView keyboardShouldPersistTaps="handled" keyboardDismissMode={Platform.OS === 'ios' ? 'interactive' : 'on-drag'}
      contentContainerStyle={[viewport.column, layout.content]}>
      {screen.before}{form}
    </ScrollView>
    <View style={[viewport.column, layout.footer]}>
      <Notice error={templateFeedback?.error}>{templateFeedback?.message}</Notice>
      <View style={layout.actions}>
        {amountFocused ? <Button title="Xong" secondary onPress={Keyboard.dismiss} />
          : templates ? <Button title="Lưu mẫu" secondary busy={operation === 'template'} disabled={saveDisabled} onPress={() => { void save('template'); }} />
          : screen.onCancel && <Button title="Hủy" secondary disabled={!!operation} onPress={screen.onCancel} />}
        <View style={viewport.fill}>{saveButton}</View>
      </View>
    </View>
    {templateToDelete && <Modal transparent visible animationType="fade" onRequestClose={cancelTemplateDeletion}>
      <ScrollView style={layout.modalShade} contentContainerStyle={layout.modalContent} bounces={false}>
        <View accessibilityViewIsModal style={[viewport.column, styles.card, layout.dialog]}>
          <Text accessibilityRole="header" style={[styles.text, layout.dialogTitle]}>Xóa mẫu giao dịch?</Text>
          <Text style={styles.text}>{templateToDelete.label}</Text>
          <Notice error>{deleteError}</Notice>
          <Button danger title="Xác nhận xóa mẫu" busy={deletingTemplate} onPress={() => { void deleteTemplate(); }} />
          <Button secondary title="Hủy" disabled={deletingTemplate} onPress={cancelTemplateDeletion} />
        </View>
      </ScrollView>
    </Modal>}
  </>;
}

const layout = StyleSheet.create({
  content: { paddingHorizontal: 14, paddingTop: 14, paddingBottom: 18, gap: 14 },
  footer: { gap: 4, paddingHorizontal: 14, paddingVertical: 8, backgroundColor: colors.background },
  actions: { flexDirection: 'row', gap: 8 },
  removeTemplate: { minWidth: 48, minHeight: 48, alignItems: 'center', justifyContent: 'center', borderRadius: 12, backgroundColor: '#fff0ee' },
  modalShade: { flex: 1, backgroundColor: 'rgba(20, 27, 56, 0.42)' },
  modalContent: { flexGrow: 1, justifyContent: 'center', padding: 20 },
  dialog: { backgroundColor: colors.background, gap: 12 },
  dialogTitle: { fontWeight: '700' },
});
