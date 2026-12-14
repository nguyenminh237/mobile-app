import { SafeAreaView } from 'react-native-safe-area-context';
import { useMemo, useRef, useState } from 'react';
import { ScrollView, Pressable, Text, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useApp } from '../../../components/AppProvider';
import { FinanceButton, FinanceHeader, FinanceIcon, finance, formatDong, negative, positive } from '../../../components/FinanceUI';
import { Button, Notice, viewport, styles } from '../../../components/ui';
import { errorMessage } from '../../../api/errors';
import { useGoal } from '../../../savings/useGoal';
import { useGoalHistory } from '../../../savings/useGoalHistory';
import { GoalSummary, ReadFeedback } from '../../../savings/GoalUI';
import { GoalChange, type GoalChangeResult } from '../../../savings/change-goal';
import { GoalChangeReview } from '../../../savings/GoalChangeReview';
import { goalActions } from '../../../savings/goal-entry-form';
import { SavingsPendingAction, useSavingsPending } from '../../../savings/SavingsPendingAction';
import { DebugPanel } from '../../../components/DebugPanel';

const entryDate = new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh', dateStyle: 'short', timeStyle: 'short' });

export default function GoalDetail() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const router = useRouter(), { session, ledgerRefresh } = useApp(), epoch = session.epoch;
  const { goal, wallet } = useGoal(id), history = useGoalHistory(id), pending = useSavingsPending();
  const [confirm, setConfirm] = useState<'archive' | 'restore'>();
  const [result, setResult] = useState<GoalChangeResult>(), [error, setError] = useState<unknown>(), [busy, setBusy] = useState(false);
  const sequence = useRef(0), lock = useRef(false);
  const change = useMemo(() => new GoalChange(session, current =>
    ledgerRefresh.forSavings('goal-lifecycle:' + epoch + ':' + id + ':' + current.version + ':' + ++sequence.current, { goalId: id, walletId: current.walletId })),
  [session, ledgerRefresh, epoch, id]);
  const snapshot = goal.data, source = wallet.data;
  const actions = snapshot && source ? goalActions(snapshot, source) : undefined;
  async function apply(action: () => Promise<GoalChangeResult>) {
    if (lock.current) return;
    lock.current = true; setBusy(true); setError(undefined);
    try {
      const outcome = await action();
      if (session.epoch === epoch) {
        setResult(outcome); setConfirm(undefined);
      }
    } catch (failure) {
      if (session.epoch === epoch) { setError(failure); setConfirm(undefined); }
    } finally { lock.current = false; setBusy(false); }
  }
  const blocked = busy || !!pending.record || pending.loading || !!pending.error ||
    (!!result && result.state !== 'saved') || (result?.state === 'saved' && !!result.readError && !goal.data);
  const toEntry = (type: 'ALLOCATE' | 'RELEASE') => router.push({ pathname: '/goals/[id]/entry', params: { id, type } });

  return <SafeAreaView style={viewport.surface}>
    <View style={[viewport.column, { paddingHorizontal: 14 }]}>
      <FinanceHeader center title={snapshot?.name ?? 'Chi tiết mục tiêu'} right={actions?.edit && (
        <Pressable accessibilityRole="button" accessibilityLabel="Sửa mục tiêu" hitSlop={8}
          disabled={blocked || !!confirm} accessibilityState={{ disabled: blocked || !!confirm }}
          onPress={() => router.push({ pathname: '/goals/[id]/edit', params: { id } })}><FinanceIcon name="edit" /></Pressable>
      )} />
    </View>
    <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, { paddingHorizontal: 14, paddingTop: 21, paddingBottom: 24, gap: 16 }]}>
      <SavingsPendingAction pending={pending} needsRefresh={result?.state === 'saved' && !!result.readError} />
      {!!error && <Notice error>{errorMessage(error)}</Notice>}
      {result?.state === 'saved' && <Notice>{result.current.archivedAt ? 'Đã lưu trữ mục tiêu.' : 'Đã khôi phục mục tiêu.'}</Notice>}
      {result && result.state !== 'saved' && <GoalChangeReview result={result} busy={busy}
        retry={() => { void apply(() => change.reconcile(result.intent)); }}
        confirm={() => {
          if (result.state === 'review') void apply(() => change.write(result.current, result.wallet, result.intent.desired));
        }}
        cancel={() => { setResult(undefined); void goal.reload(); void wallet.reload(); }} />}
      <ReadFeedback read={goal} name="mục tiêu">{snapshot && <GoalSummary goal={snapshot} detail />}</ReadFeedback>
      <ReadFeedback read={wallet} name="ví">
        {source?.closedAt && <Notice>Ví gốc đã đóng. Bạn vẫn có thể xem lịch sử mục tiêu.</Notice>}
      </ReadFeedback>
      {actions?.allocate && <FinanceButton icon="allocate" title="Phân bổ tiền" disabled={blocked || !!confirm} onPress={() => toEntry('ALLOCATE')} />}
      {actions?.release && <FinanceButton icon="release" variant="outline" title="Rút về khả dụng" disabled={blocked || !!confirm} onPress={() => toEntry('RELEASE')} />}
      <View style={[finance.card, { gap: 10, padding: 8, paddingTop: 15, marginTop: 12, borderRadius: 15 }]}>
        <Text accessibilityRole="header" style={[finance.title, { paddingHorizontal: 8 }]}>Lịch sử phân bổ</Text>
        <ReadFeedback read={history.first} name="lịch sử">
          {history.first.data && !history.items.length && <Notice>Chưa có lần phân bổ hoặc rút.</Notice>}
          {history.items.map(entry => <View key={entry.id} style={[finance.card, { gap: 4, minHeight: 46, paddingVertical: 8, paddingHorizontal: 14 }]}>
            <View style={finance.row}>
              <FinanceIcon name="entry-calendar" />
              <Text style={[finance.body, { flex: 1 }]}>{entryDate.format(new Date(entry.createdAt))}</Text>
              <Text accessibilityLabel={(entry.type === 'ALLOCATE' ? 'Phân bổ ' : 'Rút ') + formatDong(entry.amount)}
                style={[finance.body, { color: entry.type === 'ALLOCATE' ? positive : negative, fontWeight: '700' }]}>
                {(entry.type === 'ALLOCATE' ? '+' : '−') + formatDong(entry.amount)}
              </Text>
            </View>
            {entry.note && <Text style={[finance.caption, { paddingLeft: 32 }]}>{entry.note}</Text>}
          </View>)}
          {!!history.error && <Notice error>{errorMessage(history.error)}</Notice>}
          {history.more && <Button secondary busy={history.loading} title={history.error ? 'Thử tải lại trang' : 'Tải thêm'} onPress={history.load} />}
        </ReadFeedback>
      </View>
      {!confirm && actions?.archive && <Button secondary title="Lưu trữ mục tiêu" disabled={blocked} onPress={() => setConfirm('archive')} />}
      {!confirm && actions?.restore && <Button secondary title="Khôi phục mục tiêu" disabled={blocked} onPress={() => setConfirm('restore')} />}
      {!confirm && snapshot?.archivedAt === null && snapshot.currentAmount !== '0' && <Notice>Rút hết tiền đã phân bổ trước khi lưu trữ.</Notice>}
      {confirm && <View style={styles.card}>
        <Text style={styles.text}>{confirm === 'archive' ? 'Lưu trữ mục tiêu này?' : 'Khôi phục mục tiêu vào danh sách đang theo dõi?'}</Text>
        <Button title={confirm === 'archive' ? 'Xác nhận lưu trữ' : 'Xác nhận khôi phục'} busy={busy} disabled={blocked || !actions?.[confirm]}
          onPress={() => { if (snapshot && source) void apply(() => change.write(snapshot, source, { type: confirm })); }} />
        <Button secondary title="Hủy" disabled={busy} onPress={() => setConfirm(undefined)} />
      </View>}
      {__DEV__ && <DebugPanel />}
    </ScrollView>
  </SafeAreaView>;
}
