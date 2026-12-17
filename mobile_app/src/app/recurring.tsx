import { useEffect, useRef, useState } from 'react';
import { Keyboard, KeyboardAvoidingView, Platform, Pressable, ScrollView, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { useLocalSearchParams } from 'expo-router';
import { randomUUID } from 'expo-crypto';
import type { RecurringExpense, RecurringExpenseInput, RecurringOccurrence } from '../api/contracts';
import { errorMessage } from '../api/errors';
import { useApp } from '../components/AppProvider';
import { FinanceButton, FinanceHeader, finance, formatDong } from '../components/FinanceUI';
import { FinanceMoneyField, useMoneyInputError } from '../components/FinanceMoneyField';
import { CalendarDayField } from '../components/CalendarPicker';
import { FormField } from '../components/FormField';
import { dateLabel, LedgerChoice } from '../components/LedgerUI';
import { useLedgerPending } from '../components/useLedgerPending';
import { LedgerPendingAction } from '../components/LedgerPendingAction';
import { Notice, viewport } from '../components/ui';
import { useScopedRead } from '../components/useLedgerRead';
import { ReadFeedback } from '../savings/GoalUI';
import { listCategories } from '../transactions/categories-api';
import { ledgerAmount, ledgerNote, vietnamToday } from '../transactions/ledger-validation';
import { TransactionForm } from '../transactions/TransactionForm';
import { walletsApi } from '../wallets/api';
import { recurringApi } from '../recurring/api';
import { useRecurring } from '../recurring/useRecurring';
import { enableReminders, remindersAvailable, syncReminders } from '../recurring/reminders';

export default function Recurring() {
  const { ruleId, dueOn } = useLocalSearchParams<{ ruleId?: string; dueOn?: string }>();
  const { session, ledgerRefresh, state, origin } = useApp(), read = useRecurring(), pending = useLedgerPending();
  const [editing, edit] = useState<RecurringExpense | 'new'>(), [selected, select] = useState<RecurringOccurrence>();
  const [stop, setStop] = useState<RecurringExpense>(), [skip, setSkip] = useState(false), opened = useRef('');
  const [message, setMessage] = useState(''), [success, setSuccess] = useState(''), [busy, setBusy] = useState(false);
  const lock = useRef(false), creating = useRef<{ body: string; key: string } | undefined>(undefined);
  const expense = read.data?.items.find(rule => rule.id === selected?.ruleId);
  const due = read.data?.occurrences.filter(item => item.due) ?? [];
  const nextByRule = new Map<string, RecurringOccurrence>();
  for (const item of read.data?.occurrences ?? []) {
    if (!item.due && !nextByRule.has(item.ruleId)) nextByRule.set(item.ruleId, item);
  }
  const upcoming = [...nextByRule.values()];

  useEffect(() => {
    const key = `${ruleId}/${dueOn}`;
    if (!ruleId || !dueOn || !read.data || opened.current === key) return;
    opened.current = key;
    const target = read.data.occurrences.find(item => item.ruleId === ruleId && item.dueOn === dueOn && item.due);
    if (target) select(target);
    else setSuccess('Kỳ này không còn chờ ghi.');
  }, [dueOn, ruleId, read.data]);

  async function run(action: () => Promise<void>, done: string) {
    if (lock.current) return;
    lock.current = true;
    setBusy(true); setMessage(''); setSuccess('');
    try {
      await action();
      select(undefined); setSkip(false); edit(undefined); setStop(undefined); setSuccess(done);
      await read.reload();
    } catch (error) { setMessage(errorMessage(error)); }
    finally { lock.current = false; setBusy(false); }
  }

  function saveRule(input: RecurringExpenseInput) {
    return run(async () => {
      if (editing && editing !== 'new') await recurringApi(session).update(editing.id, input);
      else {
        const body = JSON.stringify(input);
        if (creating.current?.body !== body) creating.current = { body, key: randomUUID() };
        await recurringApi(session).create(input, creating.current.key);
        creating.current = undefined;
      }
    }, 'Đã lưu lịch định kỳ.');
  }

  function show(item: RecurringOccurrence) {
    select(item); setSkip(false); edit(undefined); setStop(undefined); setMessage(''); setSuccess('');
  }

  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
    <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, { padding: 14, gap: 12 }]}>
      <FinanceHeader title="Khoản chi định kỳ" />
      <Notice error>{message}</Notice><Notice>{success}</Notice>
      <LedgerPendingAction pending={pending} />
      {selected && expense ? <>
        <Text accessibilityRole="header" style={finance.title}>{expense.name} · {dateLabel(selected.dueOn)}</Text>
        {skip ? <>
          <Notice>Bỏ qua kỳ này?</Notice>
          <FinanceButton title="Xác nhận bỏ qua" busy={busy} onPress={() => void run(
            () => recurringApi(session).skip(selected.ruleId, selected.dueOn), 'Đã bỏ qua kỳ này.')} />
          <FinanceButton title="Quay lại bản nháp" variant="outline" disabled={busy} onPress={() => setSkip(false)} />
        </> : <>
          <TransactionForm key={`${selected.ruleId}/${selected.dueOn}`} expenseOnly
            draft={{ ...expense, type: 'EXPENSE', occurredOn: selected.dueOn }}
            blocked={busy || pending.loading || !!pending.record || !!pending.error} submit={input => run(async () => {
              const epoch = session.epoch;
              const result = await recurringApi(session).confirm(selected.ruleId, selected.dueOn, input);
              if (epoch !== session.epoch) return;
              const month = result.occurredOn.slice(0, 7);
              await ledgerRefresh.refresh(`recurring:${selected.ruleId}:${selected.dueOn}`, {
                kind: 'transaction', walletIds: [result.walletId], months: [month], reportPairs: [{ month, walletId: result.walletId }],
              }).catch(() => { /* The saved occurrence is confirmed. LedgerPendingAction offers read retries. */ });
            }, 'Đã ghi khoản chi định kỳ.')} />
          <FinanceButton compact title="Bỏ qua kỳ này" variant="outline" disabled={busy} onPress={() => setSkip(true)} />
          <FinanceButton compact title="Về danh sách" variant="outline" disabled={busy} onPress={() => select(undefined)} />
        </>}
      </> : editing ? <RuleForm key={editing === 'new' ? 'new' : editing.id} current={editing === 'new' ? undefined : editing}
        busy={busy} onSave={saveRule} onCancel={() => edit(undefined)} /> : <>
        <FinanceButton title="Thêm khoản định kỳ" onPress={() => edit('new')} />
        {remindersAvailable && <FinanceButton compact title="Bật thông báo đến hạn" variant="outline" onPress={() => {
          void (async () => {
            const epoch = session.epoch;
            try {
              if (!await enableReminders()) { setMessage('Hãy cho phép thông báo trong cài đặt điện thoại.'); return; }
              if (epoch !== session.epoch) return;
              if (state.user && read.data) await syncReminders(state.user.id, origin, read.data);
              setMessage(''); setSuccess('Đã bật thông báo đến hạn trên thiết bị.');
            } catch (error) { setMessage(errorMessage(error)); }
          })();
        }} />}
        <ReadFeedback read={read} name="khoản định kỳ">
          <Text accessibilityRole="header" style={finance.title}>Đến hạn</Text>
          {due.length === 0 && <Notice>Chưa có khoản chờ ghi.</Notice>}
          {due.map(item => {
            const rule = read.data?.items.find(row => row.id === item.ruleId);
            return rule && <Pressable key={`${item.ruleId}/${item.dueOn}`} onPress={() => show(item)} accessibilityRole="button"
              style={[finance.card, { gap: 4, padding: 12 }]}>
              <Text style={[finance.body, { fontWeight: '700' }]}>{rule.name} · {formatDong(rule.amount)}</Text>
              <Text style={finance.caption}>{dateLabel(item.dueOn)} · Mở bản nháp</Text>
            </Pressable>;
          })}
          <Text accessibilityRole="header" style={finance.title}>Sắp đến hạn</Text>
          {upcoming.length === 0 && <Notice>Chưa có lịch hằng tháng.</Notice>}
          {upcoming.map(item => {
            const rule = read.data?.items.find(row => row.id === item.ruleId);
            return rule && <View key={rule.id} style={[finance.card, { padding: 12, gap: 8 }]}>
              <Text style={finance.body}>{rule.name} · {formatDong(rule.amount)}</Text>
              <Text style={finance.caption}>Kỳ tới {dateLabel(item.dueOn)}</Text>
              {stop?.id === rule.id ? <>
                <Notice>Dừng lịch {rule.name}?</Notice>
                <FinanceButton compact title="Xác nhận dừng" busy={busy} onPress={() => void run(
                  () => recurringApi(session).stop(rule.id), 'Đã dừng lịch.')} />
                <FinanceButton compact title="Hủy" variant="outline" disabled={busy} onPress={() => setStop(undefined)} />
              </> : <View style={finance.row}>
                <FinanceButton compact wide title="Chỉnh lịch" variant="outline" onPress={() => edit(rule)} />
                <FinanceButton compact wide title="Dừng lịch" variant="outline" onPress={() => setStop(rule)} />
              </View>}
            </View>;
          })}
        </ReadFeedback>
      </>}
    </ScrollView>
    </KeyboardAvoidingView>
  </SafeAreaView>;
}

function RuleForm({ current, busy, onSave, onCancel }: { current?: RecurringExpense; busy: boolean;
  onSave: (input: RecurringExpenseInput) => Promise<void>; onCancel: () => void }) {
  const { session } = useApp();
  const today = vietnamToday();
  const wallets = useScopedRead('wallets', [false], () => walletsApi(session).listWallets());
  const categories = useScopedRead('expense-categories', [], () => listCategories(session, 'EXPENSE'));
  const [draft, setDraft] = useState({ name: current?.name ?? '', amount: current?.amount ?? '', walletId: current?.walletId ?? '',
    categoryCode: current?.categoryCode ?? '', note: current?.note ?? '', firstDueOn: current?.firstDueOn ?? today });
  const amountInput = useMoneyInputError(draft.amount);
  const [message, setMessage] = useState('');
  const eligible = (wallets.data?.items ?? []).filter(wallet => wallet.closedAt === null);
  const walletId = draft.walletId || (eligible.length === 1 ? eligible[0].id : '');
  function save() {
    if (busy || amountInput.inputError) return;
    try {
      const name = draft.name.trim(), firstDueOn = draft.firstDueOn.trim();
      if (!name || Array.from(name).length > 80) throw new Error('Nhập tên lịch, tối đa 80 ký tự.');
      if (!eligible.some(wallet => wallet.id === walletId)) throw new Error('Chọn ví đang mở.');
      if (!categories.data?.items.some(item => item.code === draft.categoryCode)) throw new Error('Chọn danh mục chi.');
      const date = new Date(firstDueOn + 'T00:00:00Z');
      if (!/^\d{4}-\d{2}-\d{2}$/.test(firstDueOn) || isNaN(date.getTime()) || date.toISOString().slice(0, 10) !== firstDueOn ||
        (firstDueOn !== current?.firstDueOn && firstDueOn < vietnamToday())) throw new Error('Chọn ngày hợp lệ từ hôm nay trở đi.');
      setMessage('');
      const amount = ledgerAmount(draft.amount.trim().replace(/^0+(?=\d)/, ''));
      const note = ledgerNote(draft.note);
      Keyboard.dismiss();
      void onSave({ ...draft, name, firstDueOn, walletId, amount, note });
    } catch (error) { setMessage((error as Error).message); }
  }
  return <>
    <FormField label="Tên khoản chi" value={draft.name} editable={!busy} onChangeText={name => setDraft({ ...draft, name })} />
    <FinanceMoneyField label="Số tiền mỗi tháng" value={draft.amount} amountInput={amountInput}
      editable={!busy} onChangeText={amount => setDraft({ ...draft, amount })} />
    <ReadFeedback read={wallets} name="danh sách ví">
      <LedgerChoice label="Ví" value={walletId} disabled={busy || !wallets.data} options={eligible.map(wallet => ({ label: wallet.name, value: wallet.id }))}
        onPick={value => setDraft({ ...draft, walletId: value })} />
    </ReadFeedback>
    <ReadFeedback read={categories} name="danh mục chi">
      <LedgerChoice label="Danh mục" value={draft.categoryCode} disabled={busy || !categories.data}
        options={categories.data?.items.map(item => ({ label: item.label, value: item.code })) ?? []}
        onPick={categoryCode => setDraft({ ...draft, categoryCode })} />
    </ReadFeedback>
    <CalendarDayField label="Ngày bắt đầu lịch" value={draft.firstDueOn} minDate={today} maxDate="9999-12-31"
      disabled={busy} onChange={firstDueOn => setDraft({ ...draft, firstDueOn })} />
    <Text style={finance.caption}>Các tháng ngắn dùng ngày cuối tháng.</Text>
    {current && draft.firstDueOn !== current.firstDueOn && <Text style={finance.caption}>
      Lịch mới thay thế các kỳ chưa xử lý. Tháng đã ghi hoặc bỏ qua sẽ không tạo thêm kỳ.
    </Text>}
    <FormField label="Ghi chú" value={draft.note} editable={!busy} onChangeText={note => setDraft({ ...draft, note })} />
    <Notice error>{message}</Notice>
    <FinanceButton title="Lưu lịch hằng tháng" busy={busy} disabled={!!amountInput.inputError} onPress={save} />
    <FinanceButton title="Hủy" variant="outline" disabled={busy} onPress={onCancel} />
  </>;
}
