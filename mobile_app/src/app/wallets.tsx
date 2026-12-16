import { useCallback, useEffect, useRef, useState } from 'react';
import { useFocusEffect, useRouter } from 'expo-router';
import { LedgerPendingAction } from '../components/LedgerPendingAction';
import { useLedgerPending, useLedgerRefresh } from '../components/useLedgerPending';
import { ActivityIndicator, Modal, Pressable, RefreshControl, ScrollView, StyleSheet, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { LinearGradient } from 'expo-linear-gradient';
import type { WalletList, WalletResponse } from '../api/contracts';
import { ClientError, errorMessage } from '../api/errors';
import { useApp } from '../components/AppProvider';
import { PendingAction } from '../components/PendingAction';
import { usePending } from '../components/usePending';
import { Button, Notice, colors, viewport } from '../components/ui';
import { FinanceIcon, FinanceTabs, finance, formatDong } from '../components/FinanceUI';
import { walletsApi } from '../wallets/api';
import { closeWallet, walletCloseProblem } from '../wallets/close-wallet';
import { totalBalance } from '../wallets/money';
import { SavingsPendingAction, useSavingsPending } from '../savings/SavingsPendingAction';
export default function Wallets() {
  const { session, state, revision, ledgerRefresh } = useApp(), pending = usePending();
  const router = useRouter(), ledgerPending = useLedgerPending(), refresh = useLedgerRefresh();
  const savingsPending = useSavingsPending();
  const [refreshing, setRefreshing] = useState(false);
  const [list, setList] = useState<WalletList>(), [error, setError] = useState<unknown>(), [loading, setLoading] = useState(true);
  const [confirmWalletId, setConfirmWalletId] = useState<string>();
  const [closing, setClosing] = useState(false);
  const [closeFeedback, setCloseFeedback] = useState<{ text: string; error?: boolean }>();
  const closeLock = useRef(false);
  const sequence = useRef(0), epoch = session.epoch, owner = state.user!.id;
  const load = useCallback(async () => {
    const read = ++sequence.current; setLoading(true); setError(undefined);
    try { const result = await walletsApi(session).listWallets(); if (session.epoch === epoch && sequence.current === read) setList(result); }
    catch (e) { if (session.epoch === epoch && sequence.current === read) setError(e); }
    finally { if (session.epoch === epoch && sequence.current === read) setLoading(false); }
  }, [session, epoch]);
  useEffect(() => { void load(); return () => { sequence.current++; }; }, [load, owner, revision]);
  useFocusEffect(useCallback(() => {
    return ledgerRefresh.watch('Ví', 'Ví', () => {
      sequence.current++;
      return walletsApi(session).listWallets();
    });
  }, [session, ledgerRefresh]));
  const refreshed = refresh?.values['Ví'] as WalletList | undefined;
  useEffect(() => { if (refreshed) { setList(refreshed); setError(undefined); setLoading(false); } }, [refreshed]);
  const links = [
    { title: 'Chuyển tiền giữa các ví', href: '/transfers/new', icon: 'preview-wallet' },
    { title: 'Lịch chuyển ví', href: '/transfers', icon: 'calendar' },
    { title: 'Lịch sử tổng hợp', href: '/activities', icon: 'receipt' },
    { title: 'Báo cáo tháng', href: '/reports', icon: 'coins' },
  ] as const;
  function refreshWallets() {
    setRefreshing(true);
    void load().finally(() => setRefreshing(false));
  }

  const walletToClose = list?.items.find(wallet => wallet.id === confirmWalletId);
  const closeProblem = walletToClose && walletCloseProblem(walletToClose);
  const closeBlocked = closing || loading || !!error || !!refresh?.busy;

  async function applyClose(wallet: WalletResponse) {
    if (closeLock.current || closeBlocked || walletCloseProblem(wallet)) return;
    closeLock.current = true;
    setClosing(true);
    setCloseFeedback(undefined);
    try {
      const closed = await closeWallet(session, wallet);
      if (session.epoch !== epoch) return;
      // Ignore older list responses, then remove the confirmed closed wallet immediately.
      sequence.current++;
      setList(current => current && { ...current, items: current.items.filter(item => item.id !== closed.id) });
      setLoading(false);
      setConfirmWalletId(undefined);
      setCloseFeedback({ text: 'Đã đóng ví ' + closed.name + '. Lịch sử giao dịch vẫn được lưu.' });
      await ledgerRefresh.refresh('wallet-close:' + closed.id + ':' + closed.version, { kind: 'wallet', walletIds: [closed.id], months: [] })
        .catch(() => { /* LedgerPendingAction lets the user retry the reads. */ });
    } catch (failure) {
      if (session.epoch !== epoch) return;
      setConfirmWalletId(undefined);
      let text = errorMessage(failure);
      if (failure instanceof ClientError && failure.code === 'WALLET_NOT_EMPTY') {
        text = 'Ví vẫn còn số dư hoặc tiền đã phân bổ. Hãy kiểm tra lại trước khi đóng.';
      } else if (failure instanceof ClientError && failure.code === 'STALE_RESOURCE') {
        text = 'Ví vừa thay đổi. Hãy kiểm tra số dư mới rồi xác nhận lại.';
      }
      setCloseFeedback({ text, error: true });
      await load();
    } finally {
      closeLock.current = false;
      setClosing(false);
    }
  }

  return <SafeAreaView style={viewport.surface}>
    <ScrollView contentContainerStyle={[viewport.column, layout.content]}
      refreshControl={<RefreshControl refreshing={refreshing} onRefresh={refreshWallets} tintColor={colors.primary} />}>
      <Text accessibilityRole="header" style={layout.heading}>Tài khoản</Text>
      <View style={[finance.card, finance.row, layout.profile]}>
        <View style={layout.avatar}><FinanceIcon name="profile" /></View>
        <Text style={[finance.title, { flex: 1 }]}>{state.user?.displayName}</Text>
      </View>
      <LedgerPendingAction pending={ledgerPending} />
      <SavingsPendingAction pending={savingsPending} />
      {pending.value && <PendingAction pending={pending.value} onDone={() => { pending.reload(); void load(); }} />}
      <Notice error>{pending.error ? errorMessage(pending.error) : undefined}</Notice>
      {!!pending.error && <Button title="Đọc lại thao tác đã lưu" onPress={pending.reload} />}
      {refresh?.missing.includes('Ví') && <Notice>Số dư đang chờ cập nhật.</Notice>}
      {loading && !list && <ActivityIndicator accessibilityLabel="Đang tải các ví" />}
      {!!error && <><Notice error>{errorMessage(error)}</Notice><Button title="Thử tải lại ví" onPress={() => { void load(); }} /></>}
      {list && <LinearGradient colors={['#008f83', '#00796f']} start={{ x: 0, y: 0 }} end={{ x: 1, y: 0 }} style={layout.balance}>
        <View style={{ flex: 1, gap: 4 }}>
          <Text style={layout.balanceLabel}>Tổng số dư ví đang mở</Text>
          <Text style={layout.balanceAmount}>{formatDong(totalBalance(list.items))}</Text>
        </View>
        <FinanceIcon name="balance-wallet" />
      </LinearGradient>}
      <View style={finance.row}>
        <Text accessibilityRole="header" style={[finance.title, { flex: 1 }]}>Ví của bạn</Text>
        <Pressable accessibilityRole="button" style={layout.add} onPress={() => router.push('/wallet-add')}>
          <FinanceIcon name="goal-plus" /><Text style={layout.addLabel}>Thêm ví</Text>
        </Pressable>
      </View>
      <Notice error={closeFeedback?.error}>{closeFeedback?.text}</Notice>
      {list?.items.length === 0 && <Notice>Chưa có ví đang mở.</Notice>}
      {list?.items.map(wallet => <View key={wallet.id} style={[finance.card, layout.wallet]}>
        <View style={finance.row}>
          <View style={layout.walletIcon}><FinanceIcon name="goal-wallet" /></View>
          <View style={{ flex: 1 }}>
            <Text style={[finance.text, { fontWeight: '700' }]}>{wallet.name}</Text>
            <Text style={finance.caption}>{wallet.kind === 'SAVINGS' ? 'Ví tiết kiệm' : 'Ví thường'}</Text>
          </View>
          <Text style={[finance.text, layout.walletAmount]}>{formatDong(wallet.balance)}</Text>
        </View>
        {wallet.kind === 'SAVINGS' && <View style={layout.walletDetails}>
          <Text style={finance.caption}>Đã phân bổ · {formatDong(wallet.allocated)}</Text>
          <Text style={finance.caption}>Khả dụng · {formatDong(wallet.available)}</Text>
        </View>}
        <Pressable accessibilityRole="button" accessibilityLabel={'Đóng ví ' + wallet.name}
          disabled={closeBlocked} accessibilityState={{ disabled: closeBlocked }}
          style={[layout.closeLink, closeBlocked && { opacity: 0.5 }]}
          onPress={() => { setCloseFeedback(undefined); setConfirmWalletId(wallet.id); }}>
          <Text style={layout.closeLabel}>Đóng ví</Text>
        </Pressable>
      </View>)}
      <View style={[finance.card, layout.links]}>
        {links.map(({ title, href, icon }, index) => <Pressable key={href} accessibilityRole="button"
          onPress={() => router.push(href)} style={[finance.row, layout.link, index > 0 && layout.divider]}>
          <FinanceIcon name={icon} />
          <Text style={[finance.body, { flex: 1 }]}>{title}</Text>
          <FinanceIcon name="next" />
        </Pressable>)}
      </View>
      <Button title="Đăng xuất" secondary onPress={() => { void session.logout(); }} />
    </ScrollView>
    {walletToClose && <Modal transparent visible animationType="fade"
      onRequestClose={() => { if (!closing) setConfirmWalletId(undefined); }}>
      <View style={layout.modalShade}>
        <ScrollView style={layout.modalScroll} contentContainerStyle={layout.modalContent} bounces={false}>
          <View accessibilityViewIsModal style={[finance.card, layout.dialog]}>
            <Text accessibilityRole="header" style={finance.title}>Đóng ví {walletToClose.name}?</Text>
            <Text style={finance.body}>Ví đã đóng sẽ rời danh sách ví đang mở. Các giao dịch cũ vẫn được giữ trong lịch sử.</Text>
            <Notice error>{closeProblem}</Notice>
            <Button secondary title={closeProblem ? 'Quay lại' : 'Hủy'} disabled={closing}
              onPress={() => setConfirmWalletId(undefined)} />
            {!closeProblem && <Button danger title="Xác nhận đóng ví" busy={closing} disabled={closeBlocked}
              onPress={() => { void applyClose(walletToClose); }} />}
          </View>
        </ScrollView>
      </View>
    </Modal>}
    <FinanceTabs selected="/wallets" />
  </SafeAreaView>;
}

const layout = StyleSheet.create({
  content: { paddingHorizontal: 14, paddingTop: 10, paddingBottom: 24, gap: 14 },
  heading: { fontSize: 34, lineHeight: 42, fontWeight: '700', color: colors.ink, paddingHorizontal: 4 },
  profile: { padding: 12 },
  avatar: { width: 48, height: 48, borderRadius: 24, backgroundColor: colors.tint, alignItems: 'center', justifyContent: 'center' },
  balance: { borderRadius: 16, flexDirection: 'row', gap: 12, padding: 20, alignItems: 'center' },
  balanceLabel: { color: '#fff', fontWeight: '700', fontSize: 16 },
  balanceAmount: { color: '#fff', fontWeight: '700', fontSize: 30 },
  add: { flexDirection: 'row', alignItems: 'center', gap: 4, paddingHorizontal: 10, minHeight: 44, borderRadius: 12, backgroundColor: colors.primary },
  addLabel: { color: '#fff', fontWeight: '700', fontSize: 15 },
  wallet: { padding: 12, gap: 10 },
  walletIcon: { width: 44, height: 44, borderRadius: 12, backgroundColor: colors.tint, alignItems: 'center', justifyContent: 'center' },
  walletAmount: { maxWidth: '48%', textAlign: 'right', fontWeight: '700' },
  walletDetails: { borderTopWidth: 1, borderColor: colors.border, paddingTop: 8, flexDirection: 'row', flexWrap: 'wrap', columnGap: 12, rowGap: 4 },
  closeLink: { alignSelf: 'flex-end', minHeight: 44, justifyContent: 'center', paddingHorizontal: 10 },
  closeLabel: { color: colors.error, fontSize: 16, fontWeight: '700' },
  modalShade: { flex: 1, backgroundColor: 'rgba(20, 27, 56, 0.42)', paddingHorizontal: 20 },
  modalScroll: { flex: 1, width: '100%', maxWidth: 480, alignSelf: 'center' },
  modalContent: { flexGrow: 1, justifyContent: 'center', paddingVertical: 24 },
  dialog: { padding: 20, gap: 12, backgroundColor: colors.background },
  links: { paddingHorizontal: 12 },
  link: { paddingVertical: 12, minHeight: 48 },
  divider: { borderTopWidth: 1, borderColor: colors.border },
});
