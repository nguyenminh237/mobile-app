import { useEffect, useRef, useState } from 'react';
import { Text, View } from 'react-native';
import { errorMessage } from '../api/errors';
import { useApp } from '../components/AppProvider';
import { useLedgerRefresh } from '../components/useLedgerPending';
import { Button, Notice, styles } from '../components/ui';
import type { GoalEntryInput, GoalInput } from '../api/contracts';
import { formatVnd } from '../wallets/money';
import type { PendingSavingsWrite, SavingsReceipt } from './savings-write-store';

export function useSavingsPending() {
  const { savings, savingsRevision, session, state } = useApp();
  const epoch = session.epoch, owner = state.phase === 'ready' ? state.user?.id : undefined;
  const [read, setRead] = useState<{ tag: string; record?: PendingSavingsWrite | null; error?: unknown }>();
  const [attempt, setAttempt] = useState(0);
  const tag = [epoch, owner, savingsRevision, attempt].join(':');
  useEffect(() => {
    if (!owner) return;
    let active = true;
    void savings.store.read(owner).then(record => {
      if (active && session.epoch === epoch) setRead({ tag, record });
    }, error => {
      if (active && session.epoch === epoch) setRead({ tag, error });
    });
    return () => { active = false; };
  }, [savings, session, tag, owner, epoch]);
  return { loading: !owner || read?.tag !== tag, record: read?.tag === tag ? read.record : undefined,
    error: read?.tag === tag ? read.error : undefined, reload: () => setAttempt(n => n + 1) };
}

export function SavingsPendingAction({ pending, onDone, needsRefresh }: {
  pending: ReturnType<typeof useSavingsPending>; onDone?: (receipt: SavingsReceipt) => void; needsRefresh?: boolean;
}) {
  const { savings, session, ledgerRefresh } = useApp();
  const refresh = useLedgerRefresh();
  const lock = useRef(false);
  const [busy, setBusy] = useState(false), [error, setError] = useState<unknown>();
  const { record } = pending;
  const missing = refresh?.missing ?? [];
  if (pending.error) return <><Notice error>{errorMessage(pending.error)}</Notice><Button secondary title="Đọc lại yêu cầu đã lưu" onPress={pending.reload} /></>;
  if (!record && !(needsRefresh && missing.length)) return null;
  const confirmed = !!needsRefresh || record?.state === 'confirmed';
  const payload = record ? JSON.parse(record.body) as GoalInput | GoalEntryInput : undefined;
  const description = payload && ('name' in payload ? 'Tạo ' + payload.name + ' · Ví #' + payload.walletId
    : (payload.type === 'ALLOCATE' ? 'Phân bổ ' : 'Rút ') + formatVnd(payload.amount) + ' · Mục tiêu #' + record?.path.split('/')[4]);

  async function retry() {
    if (lock.current) return;
    lock.current = true;
    const epoch = session.epoch;
    setBusy(true); setError(undefined);
    try {
      const receipt = record ? await savings.retry() : (await ledgerRefresh.retry(), undefined);
      if (session.epoch === epoch && receipt) onDone?.(receipt);
    } catch (failure) { if (session.epoch === epoch) setError(failure); }
    finally { lock.current = false; setBusy(false); }
  }

  return <View style={styles.card}>
    <Notice>{confirmed ? 'Đã ghi. Dữ liệu còn chờ cập nhật.' : record?.state === 'conflict'
      ? 'Khóa thao tác xung đột. Cần đối chiếu yêu cầu gốc.' : 'Có yêu cầu tiết kiệm chưa rõ kết quả.'}</Notice>
    {description && <Text style={styles.text}>{description}</Text>}
    {!!missing.length && confirmed && <Notice>{missing.join(', ')}</Notice>}
    {!!error && <Notice error>{errorMessage(error)}</Notice>}
    {record?.state !== 'conflict' && <Button secondary busy={busy || !!refresh?.busy}
      title={confirmed ? 'Tải lại dữ liệu còn thiếu' : 'Thử lại yêu cầu gốc'} onPress={() => { void retry(); }} />}
  </View>;
}
