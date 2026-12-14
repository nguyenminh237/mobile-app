import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { AppState, KeyboardAvoidingView, Linking, Platform, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Image } from 'expo-image';
import { useFocusEffect, useRouter } from 'expo-router';
import { ClientError, errorMessage } from '../../api/errors';
import { useApp } from '../../components/AppProvider';
import { DebugPanel } from '../../components/DebugPanel';
import { FinanceButton, FinanceHeader, FinanceNote, FinanceTabs, finance } from '../../components/FinanceUI';
import { LedgerChoice } from '../../components/LedgerUI';
import { LedgerPendingAction } from '../../components/LedgerPendingAction';
import { useLedgerPending } from '../../components/useLedgerPending';
import { useScopedRead } from '../../components/useLedgerRead';
import { colors, Notice, viewport } from '../../components/ui';
import { listCategories } from '../../transactions/categories-api';
import { transactionPath } from '../../transactions/ledger-creation-store';
import { walletsApi } from '../../wallets/api';
import { VoiceCapture, VoiceProcessing } from '../../voice/VoiceCapture';
import { VoiceDraftForm } from '../../voice/VoiceDraftForm';
import type { VoiceCommand } from '../../voice/draft-form';
import { voiceScope } from '../../voice/voice-scope';

export default function VoiceEntry() {
  const { origin, session, recording, voiceAnalysis, ledger } = useApp();
  const router = useRouter(), pending = useLedgerPending();
  const take = useSyncExternalStore(recording.subscribe, recording.snapshot, recording.snapshot);
  const analysis = useSyncExternalStore(voiceAnalysis.subscribe, voiceAnalysis.snapshot, voiceAnalysis.snapshot);
  const scope = useRef<ReturnType<typeof voiceScope> | undefined>(undefined);
  const writing = useRef<symbol | undefined>(undefined);
  const [busy, setBusy] = useState(false), [hintId, setHintId] = useState('');
  const [notice, setNotice] = useState(''), [receipt, setReceipt] = useState<{ id: string; kind: VoiceCommand['kind'] }>();
  const [now, setNow] = useState(Date.now);
  const needOptions = !!take.file || !!analysis.draft;
  const wallets = useScopedRead('wallets', [false], () => walletsApi(session).listWallets(), needOptions);
  const categories = useScopedRead('voice-categories', [], async () => {
    const [income, expense] = await Promise.all([listCategories(session, 'INCOME'), listCategories(session, 'EXPENSE')]);
    return [...income.items, ...expense.items];
  }, !!analysis.draft);
  const availableWallets = wallets.data?.items ?? [];
  const hint = availableWallets.find(wallet => wallet.id === hintId && wallet.closedAt === null);
  const retrySeconds = Math.max(0, Math.ceil(((analysis.retryAt ?? 0) - now) / 1000));
  const mobile = Platform.OS === 'android' || Platform.OS === 'ios';

  useFocusEffect(useCallback(() => {
    let focused = true;
    const opened = voiceScope(session, origin, () => focused);
    scope.current = opened;
    setHintId('');
    setNotice('');
    setReceipt(undefined);
    setBusy(!!writing.current);
    if (mobile) void recording.refreshPermission(opened.current);
    const subscription = AppState.addEventListener('change', next => {
      if (!opened.current()) return;
      if (next === 'active' && mobile) void recording.refreshPermission(opened.current);
      else if (next === 'background' && recording.snapshot().phase === 'permission') void recording.cancel();
      else if (next !== 'active') void recording.interrupt();
    });
    return () => {
      focused = false;
      subscription.remove();
      if (scope.current === opened) {
        scope.current = undefined;
        voiceAnalysis.cancel();
        void recording.cancel();
      }
    };
  }, [mobile, origin, recording, session, voiceAnalysis]));

  useEffect(() => {
    if (!analysis.retryAt) return;
    setNow(Date.now());
    const timer = setInterval(() => {
      const time = Date.now();
      setNow(time);
      if (time >= analysis.retryAt!) clearInterval(timer);
    }, 250);
    return () => clearInterval(timer);
  }, [analysis.retryAt]);

  function clear() {
    voiceAnalysis.cancel();
    void recording.cancel();
    setHintId('');
    setNotice('');
  }

  function leave(destination?: '/transactions/new' | '/transfers/new') {
    clear();
    if (destination) router.replace(destination);
    else if (router.canGoBack()) router.back();
    else router.replace('/overview');
  }

  function start() {
    const opened = scope.current;
    if (!opened?.current() || ['permission', 'opening', 'recording', 'closing'].includes(recording.snapshot().phase)) return;
    clear();
    void recording.start(opened.current);
  }

  function send() {
    const opened = scope.current, file = take.file;
    if (!opened?.current() || !file || (hintId && !hint)) return;
    void voiceAnalysis.send(file, hint, () => opened.current() && recording.snapshot().file === file);
  }

  async function confirm(command: VoiceCommand) {
    const opened = scope.current;
    if (!opened?.current() || writing.current || pending.loading || pending.error || pending.record) return;
    const intent = Symbol();
    writing.current = intent;
    setBusy(true);
    setNotice('');
    try {
      const id = command.kind === 'transaction' ? await ledger.createVoiceTransaction(command.body, intent)
        : await ledger.createTransfer(command.body, intent);
      if (id && opened.current()) {
        voiceAnalysis.cancel();
        setReceipt({ id, kind: command.kind });
      }
    } catch (error) {
      if (!opened.current()) return;
      pending.reload();
      if (error instanceof ClientError && error.kind === 'api' && error.code !== 'IDEMPOTENCY_KEY_REUSED' &&
        [400, 403, 404, 409, 422].includes(error.status)) {
        const reason = error.code === 'INSUFFICIENT_AVAILABLE_BALANCE' ? 'Số dư khả dụng của ví không còn đủ.'
          : error.code === 'INVALID_CATEGORY' || error.code === 'CATEGORY_TYPE_MISMATCH' ? 'Danh mục đã ngừng dùng hoặc sai loại.'
            : errorMessage(error);
        setNotice(reason);
        await Promise.all([wallets.reload(), categories.reload()]);
      } else setNotice(errorMessage(error));
    } finally {
      if (writing.current === intent) {
        writing.current = undefined;
        if (scope.current?.current()) setBusy(false);
      }
    }
  }

  const title = analysis.draft?.status === 'READY' ? 'Xác nhận giao dịch'
    : analysis.draft ? 'Bổ sung thông tin' : 'Nhập bằng giọng nói';
  const badPermission = take.permission && !take.permission.granted;
  const readyToEdit = !!wallets.data && !!categories.data && !wallets.loading && !categories.loading;
  const showManual = !receipt && !analysis.busy && !busy && analysis.draft?.status !== 'READY' && take.phase !== 'recording';
  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <View style={[viewport.column, layout.header]}>
        <FinanceHeader title={title} center onBack={leave} right={analysis.busy ?
          <Pressable accessibilityRole="button" accessibilityLabel="Hủy phân tích" onPress={() => leave()} hitSlop={8}>
            <Image source={require('../../../assets/voice/processing-close.svg')} style={{ width: 24, height: 24 }} accessible={false} />
          </Pressable> : undefined} />
      </View>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, layout.content]}>
        <LedgerPendingAction pending={pending} onDone={id => {
          if (!id || !pending.record || !scope.current?.current()) return;
          clear();
          setReceipt({ id, kind: pending.record.path === transactionPath ? 'transaction' : 'transfer' });
        }} />
        {notice && pending.record?.state !== 'confirmed' ? <Notice error>{notice}</Notice> : null}
        {receipt ? <>
          <Notice>Đã ghi {receipt.kind === 'transaction' ? 'giao dịch' : 'lần chuyển ví'} #{receipt.id}.</Notice>
          <FinanceButton title="Xem lịch sử" onPress={() => {
            if (receipt.kind === 'transaction') router.replace({ pathname: '/transactions/[id]', params: { id: receipt.id } });
            else router.replace('/transfers');
          }} />
          <FinanceButton title="Về Tổng quan" variant="outline" onPress={() => router.replace('/overview')} />
        </> : analysis.busy ? <VoiceProcessing /> : <>
          {take.message && <Notice error>{take.message}</Notice>}
          {analysis.message && <Notice error>{analysis.message}</Notice>}
          {analysis.draft ? <>
            <VoiceDraftForm key={analysis.draft.draftId} draft={analysis.draft} wallets={availableWallets} categories={categories.data ?? []}
              blocked={!readyToEdit || pending.loading || !!pending.error || !!pending.record} busy={busy} onConfirm={command => void confirm(command)}
              onRecordAgain={start} onCancel={() => leave()} />
            {wallets.error && <FinanceButton title="Tải lại ví" variant="tint" onPress={() => void wallets.reload()} />}
            {categories.error && <FinanceButton title="Tải lại danh mục" variant="tint" onPress={() => void categories.reload()} />}
            {(wallets.loading || categories.loading) && <Text style={finance.caption}>Đang tải ví và danh mục…</Text>}
          </> : take.file ? <>
            <Notice>Đã dừng ghi âm · {take.file.seconds.toFixed(1)} giây</Notice>
            <FinanceNote accent>Khi backend dùng Groq, âm thanh được gửi tới dịch vụ ngoài để nhận dạng. Lời nhận diện và ngữ cảnh ví, danh mục được dùng để hiểu giao dịch.</FinanceNote>
            <LedgerChoice label="Ví gợi ý cho thu hoặc chi" icon="wallet" value={hintId}
              options={[{ value: '', label: 'Không chọn ví' }, ...availableWallets.filter(wallet => wallet.closedAt === null)
                .map(wallet => ({ value: wallet.id, label: wallet.name }))]}
              error={hintId && (!hint || analysis.hintError) ? 'Bỏ gợi ý hoặc chọn lại ví đang mở.' : undefined} onPick={setHintId} />
            {wallets.error && <FinanceButton title="Tải lại ví gợi ý" variant="tint" onPress={() => void wallets.reload()} />}
            {__DEV__ && <Text style={finance.caption}>RIFF/WAVE · PCM {take.file.bits}-bit · {take.file.channels} kênh · {take.file.sampleRate} Hz
              {'\n'}{take.file.bytes} byte · {take.file.frames} frame · {take.file.seconds.toFixed(3)} giây</Text>}
            <FinanceButton title={retrySeconds ? `Thử lại sau ${retrySeconds} giây` : analysis.message ? 'Gửi lại để phân tích' : 'Gửi để phân tích'}
              disabled={retrySeconds > 0 || !!hintId && !hint} onPress={send} />
            <FinanceButton title="Ghi âm lại" variant="outline" icon="voice-record-again" onPress={start} />
          </> : mobile ? <>
            {badPermission && take.phase !== 'recording' && <Notice>Ứng dụng cần quyền microphone để ghi âm.</Notice>}
            <VoiceCapture snapshot={take} onRecord={start} onStop={() => { void recording.stop(); }} />
            {badPermission && !take.permission!.canAskAgain && <FinanceButton title="Mở Cài đặt microphone" variant="tint"
              onPress={() => { void Linking.openSettings().catch(() => setNotice('Hãy mở Cài đặt và cấp quyền microphone cho ứng dụng.')); }} />}
          </> : <FinanceNote>Mở ứng dụng trên Android hoặc iPhone để ghi âm.</FinanceNote>}
          {!analysis.draft && <FinanceButton title="Hủy" variant="outline" onPress={() => leave()} />}
        </>}
        {showManual && <View style={layout.manual}>
          <Pressable accessibilityRole="button" style={layout.manualLink} onPress={() => leave('/transactions/new')}>
            <Text style={layout.linkText}>Nhập giao dịch bằng tay</Text>
          </Pressable>
          <Pressable accessibilityRole="button" style={layout.manualLink} onPress={() => leave('/transfers/new')}>
            <Text style={layout.linkText}>Chuyển ví bằng tay</Text>
          </Pressable>
        </View>}
        {__DEV__ && take.phase !== 'recording' && !analysis.busy && <DebugPanel />}
      </ScrollView>
      <FinanceTabs selected="/transactions" voice />
    </KeyboardAvoidingView>
  </SafeAreaView>;
}

const layout = StyleSheet.create({
  header: { paddingHorizontal: 14 },
  content: { paddingHorizontal: 15, paddingTop: 10, paddingBottom: 12, gap: 12, flexGrow: 1 },
  manual: { flexDirection: 'row', flexWrap: 'wrap', justifyContent: 'center', columnGap: 16 },
  manualLink: { minHeight: 44, justifyContent: 'center' },
  linkText: { fontSize: 14, color: colors.primary, fontWeight: '700' },
});
