import { useRef, useState } from 'react';
import { Text, View } from 'react-native';
import type { TransactionInput, TransferInput, WalletList } from '../api/contracts';
import { errorMessage } from '../api/errors';
import { formatVnd } from '../wallets/money';
import { useApp } from './AppProvider';
import { useLedgerPending, useLedgerRefresh } from './useLedgerPending';
import { Button, Notice, styles } from './ui';

export function LedgerPendingAction({ pending, onDone }: {
  pending: ReturnType<typeof useLedgerPending>; onDone?: (id?: string) => void;
}) {
  const { ledger, ledgerRefresh, session } = useApp();
  const refresh = useLedgerRefresh();
  const locked = useRef(false);
  const [busy, setBusy] = useState(false), [error, setError] = useState<unknown>();
  const record = pending.record;
  if (pending.error) return <><Notice error>{errorMessage(pending.error)}</Notice><Button title="Đọc lại yêu cầu đã lưu" onPress={pending.reload} /></>;
  if (!record && !refresh?.missing.length) return null;
  const body = record ? JSON.parse(record.body) as TransactionInput | TransferInput : undefined;
  const wallets = (refresh?.values['Ví'] as WalletList | undefined)?.items ?? [];
  const label = (id: string) => wallets.find(wallet => wallet.id === id)?.name ?? 'Ví #' + id;
  const confirmed = record?.state === 'confirmed' || (!record && refresh?.confirmed);
  async function action() {
    if (locked.current) return;
    locked.current = true;
    const epoch = session.epoch;
    setBusy(true);
    setError(undefined);
    try {
      const id = record ? await ledger.retry() : (await ledgerRefresh.retry(), undefined);
      if (session.epoch === epoch) onDone?.(id);
    } catch (error) { if (session.epoch === epoch) setError(error); }
    finally { locked.current = false; setBusy(false); }
  }
  return <View style={styles.card}>
    <Notice>{confirmed ? (record?.recordId ? 'Đã ghi yêu cầu #' + record.recordId + '. Đang cập nhật dữ liệu.' : 'Đã ghi. Đang cập nhật dữ liệu.') : record?.state === 'conflict'
      ? 'Khóa yêu cầu bị xung đột. Cần đối chiếu yêu cầu gốc.'
      : record ? 'Chưa xác nhận được kết quả yêu cầu đã lưu.' : 'Còn dữ liệu cần tải lại.'}</Notice>
    {body && <Text style={styles.text}>{'walletId' in body
      ? (body.type === 'INCOME' ? 'Thu' : 'Chi') + ' · ' + label(body.walletId)
      : label(body.sourceWalletId) + ' → ' + label(body.destinationWalletId)}{'\n'}{formatVnd(body.amount)} · {body.occurredOn}</Text>}
    {!!refresh?.missing.length && <Notice>{refresh.missing.map(key => key.split(' · ')[0]).join(', ')}</Notice>}
    {!!error && <Notice error>{errorMessage(error)}</Notice>}
    {record?.state !== 'conflict' && <Button busy={busy || refresh?.busy} secondary
      title={record?.state === 'pending' ? 'Thử lại yêu cầu gốc' : 'Tải lại dữ liệu còn thiếu'} onPress={() => { void action(); }} />}
  </View>;
}
