import { Text, View } from 'react-native';
import { errorMessage } from '../api/errors';
import { Button, Notice, styles } from '../components/ui';
import { formatVnd } from '../wallets/money';
import type { GoalChangeResult } from './change-goal';
import { dateLabel } from '../components/LedgerUI';

type Review = Exclude<GoalChangeResult, { state: 'saved' }>;
export function GoalChangeReview({ result, busy, retry, confirm, cancel }: {
  result: Review; busy: boolean; retry: () => void; confirm: () => void; cancel: () => void;
}) {
  const desired = result.intent.desired;
  const intent = desired.type === 'update' ? [desired.name, formatVnd(desired.targetAmount), dateLabel(desired.deadline)].join(' · ')
    : desired.type === 'archive' ? 'Lưu trữ mục tiêu' : 'Khôi phục mục tiêu';
  return <View style={styles.card}>
    <Notice error>{result.state === 'reconciling' ? 'Chưa tải đủ dữ liệu để đối chiếu.'
      : result.state === 'review' ? 'Kiểm tra bản hiện tại trước khi xác nhận lại.' : errorMessage(result.intent.cause)}</Notice>
    <Text style={styles.text}>Dự định của bạn · {intent}</Text>
    {result.state === 'reconciling' ? <Button busy={busy} secondary title="Thử đọc đối chiếu" onPress={retry} /> : <>
      <Text style={styles.text}>Hiện tại · {result.current.name} · {formatVnd(result.current.targetAmount)} · {dateLabel(result.current.deadline)}</Text>
      <Text style={styles.text}>{result.current.archivedAt ? 'Đã lưu trữ' : 'Chưa lưu trữ'} · Đã phân bổ {formatVnd(result.current.currentAmount)}</Text>
      <Text style={styles.text}>Ví {result.wallet.name}{result.wallet.closedAt ? ' (đã đóng)' : ''} · Khả dụng {formatVnd(result.wallet.available)}</Text>
      {result.state === 'review' && <Button busy={busy} title="Xác nhận lại với phiên bản mới" onPress={confirm} />}
      <Button disabled={busy} secondary title="Quay lại chỉnh sửa" onPress={cancel} />
    </>}
  </View>;
}
