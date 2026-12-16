import { useRef, useState } from 'react';
import { ScrollView, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { useLocalSearchParams } from 'expo-router';
import { errorMessage } from '../api/errors';
import { budgetsApi } from '../budgets/api';
import { BudgetRow, useBudgets } from '../budgets/BudgetUI';
import { useApp } from '../components/AppProvider';
import { FinanceButton, FinanceHeader, FinanceMoneyField, finance } from '../components/FinanceUI';
import { LedgerChoice } from '../components/LedgerUI';
import { Notice, viewport } from '../components/ui';
import { useScopedRead } from '../components/useLedgerRead';
import { MonthSelector } from '../reports/ReportUI';
import { reportMonth } from '../reports/monthly-view';
import { ReadFeedback } from '../savings/GoalUI';
import { listCategories } from '../transactions/categories-api';
import { ledgerAmount, vietnamToday } from '../transactions/ledger-validation';

export default function Budgets() {
  const { month: param } = useLocalSearchParams<{ month?: string }>();
  const [month, setMonth] = useState(() => {
    try { return reportMonth(param ?? ''); } catch { return vietnamToday().slice(0, 7); }
  });
  return <SafeAreaView style={viewport.surface}>
    <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, { padding: 14, gap: 14 }]}>
      <FinanceHeader title="Ngân sách tháng" />
      <MonthSelector month={month} onSelect={setMonth} />
      <BudgetEditor key={month} month={month} />
    </ScrollView>
  </SafeAreaView>;
}

function BudgetEditor({ month }: { month: string }) {
  const { session } = useApp(), read = useBudgets(month);
  const categories = useScopedRead('expense-categories', [], () => listCategories(session, 'EXPENSE'));
  const options = categories.data?.items.map(item => ({ label: item.label, value: item.code })) ?? [];
  const [category, select] = useState(''), [amount, setAmount] = useState('');
  const [remove, setRemove] = useState<string>(), [message, setMessage] = useState(''), [success, setSuccess] = useState('');
  const [busy, setBusy] = useState(false), lock = useRef(false);
  async function write(categoryCode: string, limit?: string) {
    if (lock.current) return;
    lock.current = true;
    setBusy(true); setSuccess(''); setMessage('');
    try {
      if (limit) await budgetsApi(session).put(month, categoryCode, { limit });
      else await budgetsApi(session).remove(month, categoryCode);
      select(''); setAmount(''); setRemove(undefined);
      setSuccess(limit ? 'Đã lưu hạn mức.' : 'Đã xóa hạn mức.');
      await read.reload();
    } catch (error) { setMessage(errorMessage(error)); }
    finally { lock.current = false; setBusy(false); }
  }
  function save() {
    if (!options.some(option => option.value === category)) { setMessage('Chọn danh mục chi.'); return; }
    try { void write(category, ledgerAmount(amount.trim().replace(/^0+(?=\d)/, ''))); }
    catch (error) { setMessage((error as Error).message); }
  }
  return <>
    <Text style={finance.caption}>Hạn mức của mỗi danh mục áp dụng cho tất cả ví trong tháng đã chọn.</Text>
    <ReadFeedback read={categories} name="danh mục chi">
      <LedgerChoice label="Danh mục chi" value={category} options={options} disabled={busy || !categories.data}
        onPick={code => { select(code); setAmount(read.data?.items.find(item => item.categoryCode === code)?.limit ?? ''); }} />
    </ReadFeedback>
    <FinanceMoneyField label="Hạn mức tháng" value={amount} onChangeText={setAmount} editable={!busy} />
    <FinanceButton title="Lưu hạn mức" busy={busy} disabled={!category || !categories.data} onPress={save} />
    <Notice error>{message}</Notice><Notice>{success}</Notice>
    <ReadFeedback read={read} name="ngân sách">
      {read.data?.items.length === 0 && <Notice>Tháng này chưa có hạn mức.</Notice>}
      {read.data?.items.map(budget => <View key={budget.categoryCode} style={{ gap: 6 }}>
        <BudgetRow budget={budget} month={month} />
        {remove === budget.categoryCode ? <>
          <Notice>Xóa hạn mức {budget.categoryLabel}?</Notice>
          <FinanceButton compact title="Xác nhận xóa hạn mức" busy={busy} onPress={() => void write(budget.categoryCode)} />
          <FinanceButton compact title="Hủy" variant="outline" disabled={busy} onPress={() => setRemove(undefined)} />
        </> : <FinanceButton compact title="Xóa hạn mức" variant="outline" disabled={busy} onPress={() => setRemove(budget.categoryCode)} />}
      </View>)}
    </ReadFeedback>
  </>;
}
