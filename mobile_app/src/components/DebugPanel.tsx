import { useState } from 'react';
import { Text, View } from 'react-native';
import type { Operation } from '../api/http';
import { useApp } from './AppProvider';
import { useLedgerRefresh } from './useLedgerPending';
import { Button, Notice } from './ui';
import { FormField } from './FormField';
import { LedgerChoice } from './LedgerUI';
import { meRequest } from '../auth/api';
import { errorMessage } from '../api/errors';
import { getOverview } from '../activities/overview-api';
import { vietnamToday } from '../transactions/ledger-validation';
import { formatVnd } from '../wallets/money';
import { walletsApi } from '../wallets/api';
import type { OverviewResponse } from '../api/contracts';

const operations = [
  'createWallet', 'getMe', 'listWallets', 'refresh', 'logout', 'getWallet', 'listCategories', 'getOverview',
  'createTransaction', 'listTransactions', 'getTransaction', 'updateTransaction', 'deleteTransaction',
  'createTransfer', 'listTransfers', 'listActivities', 'parseVoice',
  'listGoals', 'getGoal', 'createGoal', 'updateGoal', 'createGoalEntry', 'listGoalEntries', 'archiveGoal', 'restoreGoal', 'getMonthlyReport',
] as const satisfies readonly Operation[];

export function DebugPanel() {
  const { debug, session, ledgerRefresh } = useApp();
  const refresh = useLedgerRefresh();
  const [open, setOpen] = useState(false), [operation, setOperation] = useState<Operation>('createWallet');
  const [message, setMessage] = useState(''), [month, setMonth] = useState(vietnamToday().slice(0, 7));
  const [overview, setOverview] = useState<OverviewResponse>(), [overviewRevision, setOverviewRevision] = useState<number>();
  const fresh = refresh?.values['Tổng quan ' + month] as OverviewResponse | undefined;
  const local = overview?.monthSummary.month === month ? overview : undefined;
  const data = overviewRevision === refresh?.revision ? local ?? fresh : fresh ?? local;
  if (!__DEV__) return null;
  async function readOverview() {
    try {
      const data = await getOverview(session, month);
      ledgerRefresh.month = month;
      setOverview(data);
      setOverviewRevision(refresh?.revision);
    } catch (error) { setMessage(errorMessage(error)); }
  }
  return <View style={{ marginTop: 16, gap: 10 }}><Button secondary title={open ? 'Đóng công cụ kiểm thử' : 'Công cụ kiểm thử (debug)'} onPress={() => setOpen(v => !v)} />
    {open && <>
      <LedgerChoice label="Thao tác HTTP" value={operation} options={operations.map(value => ({ value, label: value }))} onPick={value => setOperation(value as Operation)} />
      {(['before', 'drop', 'delay'] as const).map(mode => <Button secondary key={mode} title={{ before: 'Chặn trước gửi', drop: 'Bỏ một phản hồi', delay: 'Trễ phản hồi 10 giây' }[mode]}
        onPress={() => { debug.arm({ operation, mode }); setMessage('Đã đặt ' + mode + ' cho ' + operation + ', một lần.'); }} />)}
      <Notice>{message}</Notice><Button secondary title="Xem số lần gửi và mã HTTP" onPress={() => setMessage(JSON.stringify(debug.snapshot()))} />
      <Button secondary title="Đọc hồ sơ và ví đồng thời" onPress={() => {
        void Promise.all([session.request(meRequest), walletsApi(session).listWallets()])
          .then(() => setMessage('Hai lần đọc đã hoàn tất. Xem bộ đếm để kiểm tra refresh.')).catch(error => setMessage(errorMessage(error)));
      }} />
      <FormField label="Tháng đối chiếu (YYYY-MM)" value={month} onChangeText={setMonth} />
      <Button secondary title="Đọc tổng quan" onPress={() => { void readOverview(); }} />
      {data && <Text>{data.monthSummary.month}{!fresh && overviewRevision !== refresh?.revision ? ' · cần đọc lại' : ''}
        {'\n'}Tổng số dư · {formatVnd(data.totals.balance)}
        {'\n'}Thu · {formatVnd(data.monthSummary.income)}
        {'\n'}Chi · {formatVnd(data.monthSummary.expense)}</Text>}
    </>}
  </View>;
}
