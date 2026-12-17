import { SafeAreaView } from 'react-native-safe-area-context';
import { useCallback, useMemo, useRef, useState } from 'react';
import { ScrollView, KeyboardAvoidingView, Platform, ActivityIndicator, StyleSheet, Text, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import type { TransactionResponse, WalletResponse } from '../../api/contracts';
import { ClientError, errorMessage } from '../../api/errors';
import { useApp } from '../../components/AppProvider';
import { formatDong } from '../../components/FinanceUI';
import { LedgerPendingAction } from '../../components/LedgerPendingAction';
import { dateLabel, LedgerHeader, LedgerIcon, transactionSourceLabel, type LedgerGlyph } from '../../components/LedgerUI';
import { useLedgerPending, useLedgerRefresh } from '../../components/useLedgerPending';
import { useLedgerRead } from '../../components/useLedgerRead';
import { Button, colors, Notice, viewport, styles } from '../../components/ui';
import { transactionsApi } from '../../transactions/api';
import { TransactionEdit, type EditInput } from '../../transactions/edit-transaction';
import { TransactionForm } from '../../transactions/TransactionForm';
import { walletsApi } from '../../wallets/api';
import { formatVnd } from '../../wallets/money';

function Detail({ record }: { record: TransactionResponse }) {
  const expense = record.type === 'EXPENSE';
  const fields: [string, string, LedgerGlyph][] = [
    ['Ngày', dateLabel(record.occurredOn), 'calendar-detail'],
    ['Ví', record.walletName, 'wallet-detail'],
    ['Ghi chú', record.note || '—', 'note'],
    ['Nguồn', transactionSourceLabel(record.source), 'mic'],
  ];
  return <>
    <View style={[layout.amountCard, { backgroundColor: expense ? '#fff0ee' : '#eaf7ed' }]}>
      <View style={[layout.amountBadge, { backgroundColor: expense ? '#ffdad7' : '#d4efde' }]}>
        <LedgerIcon name={record.categoryCode === 'FOOD' ? 'food-detail' : expense ? 'wallet-detail' : 'income'} />
      </View>
      <Text style={[layout.amount, { color: expense ? '#d62b28' : '#006641' }]}>
        {expense ? '−' : '+'}{formatDong(record.amount)}</Text>
      <Text style={styles.text}>{record.categoryLabel}</Text>
    </View>
    <View style={layout.fields}>{fields.map(([label, value, icon], index) => <View key={label} style={[layout.field, index > 0 && layout.divider]}>
      <LedgerIcon name={icon} /><Text style={styles.text}>{label}</Text><Text style={[styles.text, layout.value]}>{value}</Text>
    </View>)}</View>
  </>;
}
export default function TransactionDetail() {
  const { id } = useLocalSearchParams<{ id: string }>();
  return <TransactionDetailScreen key={id} id={id} />;
}
function TransactionDetailScreen({ id }: { id: string }) {
  const { session, ledgerRefresh, transactionTemplates } = useApp();
  const router = useRouter(), pending = useLedgerPending(), refresh = useLedgerRefresh();
  const initial = useLedgerRead(useCallback(() => transactionsApi(session).getTransaction(id), [session, id]));
  const editor = useMemo(() => new TransactionEdit(session, ledgerRefresh), [session, ledgerRefresh]);
  const [reviewedWallets, setReviewedWallets] = useState<WalletResponse[]>([]);
  const [latest, setLatest] = useState<TransactionResponse | null>();
  const key = 'Chi tiết #' + id;
  const cached = refresh?.values[key] as TransactionResponse | null | undefined;
  const current = latest !== undefined ? latest : initial.data ?? cached;
  const [draft, setDraft] = useState<TransactionResponse>();
  const [deleting, setDeleting] = useState(false), [busy, setBusy] = useState(false), lock = useRef(false);
  const [review, setReview] = useState<{ current: TransactionResponse; balances: string[] }>();
  const [reconcile, setReconcile] = useState<{ snapshot: TransactionResponse; target: string; error: unknown }>();
  const [message, setMessage] = useState(''), [error, setError] = useState<unknown>();
  const [savingTemplate, setSavingTemplate] = useState(false);
  const [templateFeedback, setTemplateFeedback] = useState<{ message: string; error?: boolean }>();
  const walletId = (latest === undefined ? current : latest)?.walletId;
  const wallet = useLedgerRead(useCallback(async () => walletId ? walletsApi(session).getWallet(walletId) : undefined, [session, walletId]));
  const refreshedWallet = refresh?.values['Ví #' + (walletId ?? '')] as WalletResponse | undefined;
  const walletState = refreshedWallet ?? reviewedWallets.find(row => row.id === walletId) ?? wallet.data;
  const unavailable = current === null || (initial.error instanceof ClientError && initial.error.status === 404);
  const allow = !!walletState && walletState.id === current?.walletId && walletState.closedAt === null && !wallet.loading;
  const missing = !!refresh?.missing.length;
  function goList() { router.dismissTo('/transactions'); }
  function apply(outcome: Awaited<ReturnType<TransactionEdit['write']>>) {
    setLatest(outcome.current);
    setReconcile(undefined);
    if (outcome.state === 'saved') {
      setDraft(undefined); setDeleting(false); setReview(undefined);
      setMessage(outcome.deleted ? 'Đã xóa giao dịch.' : 'Đã lưu thay đổi.');
      if (outcome.deleted) goList();
      return;
    }
    setReviewedWallets(outcome.wallets);
    setError(outcome.error);
    if (!outcome.current) { setDraft(undefined); setDeleting(false); setReview(undefined); return; }
    if (outcome.state === 'review') setReview({ current: outcome.current,
      balances: outcome.wallets.map(row => row.name + ' · ' + formatVnd(row.available) + ' khả dụng') });
  }
  async function save(snapshot: TransactionResponse, input?: EditInput) {
    if (lock.current || !allow || review || reconcile) return;
    lock.current = true; setBusy(true); setError(undefined); setMessage('');
    try { apply(await editor.write(snapshot, input)); }
    catch (error) {
      setReconcile({ snapshot, target: input?.walletId ?? snapshot.walletId, error });
      setError(error);
    } finally { lock.current = false; setBusy(false); }
  }
  async function saveTemplate(record: TransactionResponse) {
    if (lock.current) return;
    lock.current = true;
    setSavingTemplate(true);
    setTemplateFeedback(undefined);
    try {
      await transactionTemplates.save(record);
      setTemplateFeedback({ message: 'Đã lưu mẫu giao dịch.' });
    } catch (error) {
      setTemplateFeedback({ message: errorMessage(error), error: true });
    } finally {
      lock.current = false;
      setSavingTemplate(false);
    }
  }
  function retryReview() {
    if (!reconcile || lock.current) return;
    lock.current = true; setBusy(true);
    void editor.reconcile(reconcile.snapshot, reconcile.target, reconcile.error).then(apply).catch(setError)
      .finally(() => { lock.current = false; setBusy(false); });
  }
  function cancel() {
    setDraft(undefined); setDeleting(false); setReview(undefined); setError(undefined);
  }
  const feedback = <>
    <LedgerPendingAction pending={pending} onDone={() => { if (unavailable) goList(); else { const result = ledgerRefresh.snapshot().values[key] as TransactionResponse | null | undefined; if (result !== undefined) setLatest(result); } }} />
    <Notice>{message}</Notice>
    {!!error && <Notice error>{errorMessage(error)}</Notice>}
    {reconcile && <Button title="Tải bản hiện tại để đối chiếu" busy={busy} onPress={retryReview} />}
  </>;
  const walletFeedback = <>
    {!!wallet.error && <><Notice error>{errorMessage(wallet.error)}</Notice><Button secondary title="Tải lại ví" onPress={() => { void wallet.reload(); }} /></>}
    {walletState?.closedAt && <Notice>Ví đã đóng.</Notice>}
  </>;
  const reviewFeedback = review && <><Notice>Bản ghi hoặc kết quả đã thay đổi. Kiểm tra bản hiện tại trước lần xác nhận tiếp theo.</Notice>
    {review.balances.map(text => <Text key={text} style={styles.text}>{text}</Text>)}
    <Button title="Dùng bản hiện tại" disabled={!allow} onPress={() => { if (draft) setDraft(review.current); setDeleting(false); setReview(undefined); setError(undefined); }} />
  </>;
  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <View style={[viewport.column, { paddingHorizontal: 14 }]}>
        <LedgerHeader title="Chi tiết giao dịch" />
      </View>
      {!unavailable && current && draft ? <TransactionForm initial={draft} blocked={!allow || busy || !!review || !!reconcile || missing}
        screen={{ before: <>{feedback}{walletFeedback}{reviewFeedback}</>, onCancel: busy ? undefined : cancel }}
        submit={async ({ source: _source, ...form }) => { await save(draft, { ...form, note: form.note ?? null }); }} />
        : <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, { paddingHorizontal: 14, paddingTop: 13, paddingBottom: 24, gap: 14 }]}>
        {feedback}
        {unavailable ? <><Notice>Giao dịch không còn truy cập được.</Notice><Button title="Về lịch sử" onPress={goList} /></>
          : !current ? initial.loading ? <ActivityIndicator /> : <><Notice error>{errorMessage(initial.error)}</Notice>
            <Button title="Tải lại chi tiết" onPress={() => { void initial.reload(); }} /></>
            : <>
              <Detail record={review?.current ?? current} />
              {walletState && <Notice>{walletState.name} · {formatVnd(walletState.available)} khả dụng</Notice>}
              {walletFeedback}{reviewFeedback}
              {deleting && !review && <><Notice>Xác nhận xóa giao dịch này?</Notice><Button danger title="Xác nhận xóa" busy={busy}
                disabled={!allow || !!reconcile || missing} onPress={() => { void save(current); }} /></>}
              {!deleting && !review && <View style={layout.actions}>
                <Button title="Lưu mẫu" secondary busy={savingTemplate} disabled={busy || !!reconcile} onPress={() => { void saveTemplate(current); }} />
                <Notice error={templateFeedback?.error}>{templateFeedback?.message}</Notice>
                <Button title="Sửa giao dịch" icon={<LedgerIcon name="edit" />} disabled={!allow || missing || savingTemplate} onPress={() => setDraft(current)} />
                <Button danger title="Xóa giao dịch" icon={<LedgerIcon name="delete" />} disabled={!allow || missing || savingTemplate} onPress={() => setDeleting(true)} />
              </View>}
              {(deleting || review) && <Button secondary title="Hủy" disabled={busy} onPress={cancel} />}
            </>}
      </ScrollView>}
    </KeyboardAvoidingView>
  </SafeAreaView>;
}

const layout = StyleSheet.create({
  amountCard: { minHeight: 205, borderRadius: 16, alignItems: 'center', justifyContent: 'center', gap: 8, padding: 16 },
  amountBadge: { width: 72, height: 72, borderRadius: 36, alignItems: 'center', justifyContent: 'center' },
  amount: { fontSize: 38, fontWeight: '700', textAlign: 'center' },
  fields: { marginTop: 6, borderWidth: 1, borderColor: colors.border, borderRadius: 12, paddingHorizontal: 14 },
  field: { flexDirection: 'row', gap: 12, alignItems: 'center', minHeight: 54, paddingVertical: 8 },
  divider: { borderTopWidth: 1, borderColor: '#e8ebef' },
  value: { flex: 1, textAlign: 'right' },
  actions: { marginTop: 24, gap: 16 },
});
