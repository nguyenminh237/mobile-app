import { SafeAreaView } from 'react-native-safe-area-context';
import { useState } from 'react';
import { ScrollView, Pressable, Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { useApp } from '../../components/AppProvider';
import { LedgerChoice } from '../../components/LedgerUI';
import { Notice, viewport, colors } from '../../components/ui';
import { FinanceButton, FinanceIcon, FinanceTabs, finance, formatDong } from '../../components/FinanceUI';
import { useScopedRead } from '../../components/useLedgerRead';
import { walletsApi } from '../../wallets/api';
import { goalsApi } from '../../savings/goals-api';
import { GoalSummary, ReadFeedback } from '../../savings/GoalUI';
import { SavingsPendingAction, useSavingsPending } from '../../savings/SavingsPendingAction';
import { goalWallets } from '../../savings/goal-form';
import { DebugPanel } from '../../components/DebugPanel';

export default function Goals() {
  const router = useRouter(), { session } = useApp();
  const [archived, setArchived] = useState(false), [walletId, setWalletId] = useState('');
  const [showFilters, setShowFilters] = useState(false);
  const read = useScopedRead('goals', [archived], () => goalsApi(session).listGoals(archived || undefined));
  const wallets = useScopedRead('wallets', [true], () => walletsApi(session).listWallets(true));
  const pending = useSavingsPending();
  const items = read.data?.items.filter(goal => !walletId || goal.walletId === walletId);
  const selection = wallets.data?.items.find(wallet => wallet.id === walletId);
  const active = goalWallets(wallets.data?.items ?? []);
  const totals = selection ?? (wallets.data ? {
    allocated: active.reduce((sum, wallet) => sum + BigInt(wallet.allocated), 0n).toString(),
    available: active.reduce((sum, wallet) => sum + BigInt(wallet.available), 0n).toString(),
  } : undefined);
  return <SafeAreaView style={viewport.surface}>
    <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, { paddingHorizontal: 14, paddingTop: 12, paddingBottom: 24, gap: 14 }]}>
      <Text accessibilityRole="header" style={[finance.heading, { fontSize: 32, lineHeight: 39, paddingHorizontal: 10, minHeight: 55 }]}>Tiết kiệm</Text>
      <SavingsPendingAction pending={pending} onDone={receipt => router.push({ pathname: '/goals/[id]', params: { id: receipt.goalId } })} />
      <ReadFeedback read={wallets} name="danh sách ví">
        {totals && <View style={[finance.card, { paddingVertical: 16, paddingHorizontal: 20, minHeight: 128, flexDirection: 'row' }]}>
          {([{ label: 'Đã phân bổ', value: totals.allocated, icon: 'coins' }, { label: 'Khả dụng', value: totals.available, icon: 'goal-wallet' }] as const).map((item, index) =>
            <View key={item.label} style={{ flex: 1, gap: 7, paddingLeft: index ? 20 : 0, paddingRight: 8, borderLeftWidth: index ? 1 : 0, borderColor: '#e8ebef' }}>
              <FinanceIcon name={item.icon} /><Text style={finance.text}>{item.label}</Text>
              <Text style={[finance.heading, { color: '#007e73', fontSize: 25 }]}>{formatDong(item.value)}</Text>
            </View>)}
        </View>}
      </ReadFeedback>
      <View style={[finance.card, { padding: 8, gap: 14, borderRadius: 16, boxShadow: '0 2px 4px #141b3814' }]}>
        <View style={{ paddingHorizontal: 8, paddingTop: 7, gap: 5 }}>
          <View style={[finance.row, { justifyContent: 'space-between' }]}>
            <Text accessibilityRole="header" style={[finance.title, { flex: 1 }]}>Mục tiêu tiết kiệm</Text>
            <Pressable accessibilityRole="button" accessibilityState={{ expanded: showFilters }} onPress={() => setShowFilters(!showFilters)} hitSlop={8}>
              <Text style={{ color: colors.primary, fontWeight: '700' }}>{showFilters ? 'Đóng bộ lọc' : 'Bộ lọc'}</Text>
            </Pressable>
          </View>
          <Text style={finance.caption}>{selection?.name ?? 'Tất cả ví tiết kiệm'}{archived ? ' · Gồm mục tiêu đã lưu trữ' : ''}</Text>
        </View>
        {showFilters && <View style={{ gap: 10, paddingHorizontal: 7 }}>
          {wallets.data && <LedgerChoice label="Ví" value={walletId}
            options={[{ value: '', label: 'Tất cả ví tiết kiệm' }, ...wallets.data.items.filter(w => w.kind === 'SAVINGS')
              .map(w => ({ value: w.id, label: w.name + (w.closedAt ? ' (đã đóng)' : '') }))]} onPick={setWalletId} />}
          <LedgerChoice label="Hiển thị mục tiêu" value={archived ? 'all' : 'active'}
            options={[{ value: 'active', label: 'Chưa lưu trữ' }, { value: 'all', label: 'Gồm mục tiêu đã lưu trữ' }]}
            onPick={value => setArchived(value === 'all')} />
        </View>}
        <ReadFeedback read={read} name="mục tiêu">
          {items?.length === 0 && <Notice>Chưa có mục tiêu phù hợp.</Notice>}
          {items?.map(goal => <Pressable key={goal.id} accessibilityRole="button" accessibilityLabel={'Xem ' + goal.name}
            onPress={() => router.push({ pathname: '/goals/[id]', params: { id: goal.id } })}><GoalSummary goal={goal} /></Pressable>)}
        </ReadFeedback>
        <FinanceButton title="Tạo mục tiêu" icon="goal-plus" onPress={() => router.push('/goals/new')} />
      </View>
      {__DEV__ && <DebugPanel />}
    </ScrollView>
    <FinanceTabs selected="/goals" />
  </SafeAreaView>;
}
