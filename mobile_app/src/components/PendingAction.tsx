import { useState } from 'react';
import type { PendingCreation } from '../wallets/pending-creation-store';
import { errorMessage } from '../api/errors';
import { useApp } from './AppProvider';
import type { WalletInput } from '../api/contracts';
import { formatVnd } from '../wallets/money';
import { Button, Notice } from './ui';
export function PendingAction({ pending, onDone }: { pending: PendingCreation; onDone: (id?: string) => void }) {
  const { creation, changed } = useApp(); const [busy, setBusy] = useState(false), [message, setMessage] = useState('');
  const input = JSON.parse(pending.body) as WalletInput;
  return <><Notice>{pending.state === 'confirmed' ? 'Ví đã được tạo. Cần tải lại dữ liệu để hoàn tất.' : pending.state === 'conflict' ? 'Khóa thao tác xung đột. Cần đối chiếu yêu cầu gốc trước khi tạo mới.' : 'Có yêu cầu tạo ví chưa rõ kết quả. Thử lại yêu cầu đã lưu để xác nhận đúng ví.'}</Notice>
    <Notice>{input.name} · {formatVnd(input.openingBalance)}{pending.walletId ? ' · Ví #' + pending.walletId : ''}</Notice>
    <Notice error>{message}</Notice><Button disabled={pending.state === 'conflict'} busy={busy} title={pending.state === 'confirmed' ? 'Tải lại dữ liệu ví' : 'Thử lại yêu cầu đã lưu'} onPress={() => {
      setBusy(true); void creation.retry().then(onDone).catch(e => setMessage(errorMessage(e))).finally(() => { setBusy(false); changed(); });
    }} />
  </>;
}
