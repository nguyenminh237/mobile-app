import { ActivityIndicator } from 'react-native';
import { errorMessage } from '../api/errors';
import { Button, Notice } from './ui';

export function LedgerListFeedback({ state }: { state: {
  loading: boolean; items: unknown[]; error?: unknown; stale: boolean; waiting: boolean; more: boolean; load: () => void;
} }) {
  return <>
    {state.stale && <Notice>Dữ liệu đang chờ cập nhật.</Notice>}
    {state.loading && <ActivityIndicator accessibilityLabel="Đang tải lịch sử" />}
    {!!state.error && <><Notice error>{errorMessage(state.error)}</Notice><Button secondary title="Thử tải lại trang" onPress={state.load} /></>}
    {!state.loading && !state.error && !state.stale && !state.items.length && <Notice>Chưa có giao dịch phù hợp.</Notice>}
    {state.more && !state.error && !state.waiting && <Button secondary title="Tải thêm" busy={state.loading} onPress={state.load} />}
  </>;
}
