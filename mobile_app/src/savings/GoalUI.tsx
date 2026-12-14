import type { ReactNode } from 'react';
import { ActivityIndicator, Text, View } from 'react-native';
import Svg, { Circle } from 'react-native-svg';
import type { Goal } from '../api/contracts';
import { errorMessage } from '../api/errors';
import { Button, Notice } from '../components/ui';
import { FinanceIcon, FinanceIllustration, finance, formatDong, goalIllustration, positive } from '../components/FinanceUI';
import { dateLabel } from '../components/LedgerUI';

export function ReadFeedback({ read, name, children }: { read: { loading: boolean; error?: unknown; reload: () => unknown }; name: string; children?: ReactNode }) {
  if (read.loading) return <ActivityIndicator accessibilityLabel={'Đang tải ' + name} />;
  if (read.error) return <><Notice error>{errorMessage(read.error)}</Notice>
    <Button secondary title={'Thử tải lại ' + name} onPress={() => { void read.reload(); }} /></>;
  return children;
}

const percent = new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 });
const goalStatus = { ACTIVE: 'Đang thực hiện', OVERDUE: 'Quá hạn', COMPLETED: 'Đã đạt' };

export function GoalSummary({ goal, detail = false }: { goal: Goal; detail?: boolean }) {
  const progress = percent.format(goal.progressPercent) + '%';
  const fill = Math.min(100, Math.max(0, goal.progressPercent));
  const circumference = 2 * Math.PI * 64;
  const status = goalStatus[goal.status] + (goal.archivedAt !== null ? ' · Đã lưu trữ' : '');
  if (detail) return <>
    <View style={[finance.row, { gap: 17, minHeight: 190, backgroundColor: '#edf5f3', borderRadius: 14, padding: 16 }]}>
      <View style={{ width: 144, height: 144, justifyContent: 'center', alignItems: 'center' }}>
        <Svg width={144} height={144} style={{ position: 'absolute', left: 0, top: 0 }}>
          <Circle cx={72} cy={72} r={64} stroke="#dde4e5" strokeWidth={16} fill="none" />
          {fill > 0 && <Circle cx={72} cy={72} r={64} stroke="#32a76a" strokeWidth={16} fill="none" strokeLinecap="round"
            strokeDasharray={[circumference, circumference]} strokeDashoffset={circumference * (1 - fill / 100)} transform="rotate(-90 72 72)" />}
        </Svg>
        <Text style={[finance.heading, { fontSize: 34, lineHeight: 40 }]}>{progress}</Text>
      </View>
      <View style={{ flex: 1, gap: 4, borderLeftWidth: 1, borderLeftColor: '#d9dde6', justifyContent: 'center', paddingLeft: 16, minHeight: 144 }}>
        <Text style={finance.text}>Đã phân bổ</Text>
        <Text style={[finance.heading, { fontSize: 23 }]}>{formatDong(goal.currentAmount)} / {formatDong(goal.targetAmount)}</Text>
        <Text style={finance.body}>Còn thiếu</Text>
        <Text style={finance.text}>{formatDong(goal.remainingAmount)}</Text>
      </View>
    </View>
    <View style={[finance.row, { minHeight: 48, backgroundColor: '#eff2f3', borderRadius: 12, paddingHorizontal: 16, paddingVertical: 9 }]}>
      <FinanceIcon name="calendar" /><Text style={[finance.body, { flex: 1 }]}>Hạn hoàn thành: {dateLabel(goal.deadline)}</Text>
    </View>
    <View style={[finance.row, { flexWrap: 'wrap', justifyContent: 'space-between', gap: 5 }]}>
      <Text style={finance.caption}>{goal.walletName} · {status}</Text>
      <Text style={finance.caption}>Khả dụng {formatDong(goal.availableInWallet)}</Text>
    </View>
  </>;
  return <View style={[finance.card, { paddingTop: 14, paddingBottom: 12, paddingHorizontal: 14, gap: 10 }]}>
    <View style={[finance.row, { gap: 14, alignItems: 'flex-start' }]}>
      <FinanceIllustration kind={goalIllustration(goal.name)} />
      <View style={{ flex: 1, gap: 4 }}>
        <View style={[finance.row, { justifyContent: 'space-between' }]}>
          <Text style={[finance.title, { flex: 1, fontSize: 20, lineHeight: 25 }]}>{goal.name}</Text>
          <Text style={{ minWidth: 54, paddingHorizontal: 8, paddingVertical: 3, textAlign: 'center', overflow: 'hidden', borderRadius: 14,
            backgroundColor: fill > 0 ? '#dcf6e6' : '#e8ebee', color: fill > 0 ? positive : '#141b38', fontWeight: '700' }}>{progress}</Text>
        </View>
        <Text style={finance.body}>{formatDong(goal.currentAmount)} / {formatDong(goal.targetAmount)}</Text>
        <View style={finance.row}>
          <View style={{ height: 10, flex: 1, borderRadius: 5, backgroundColor: '#e6eaed' }}>
            <View style={{ height: 10, borderRadius: 5, width: (fill + '%') as `${number}%`, backgroundColor: '#24a168' }} />
          </View><FinanceIcon name="next" />
        </View>
      </View>
    </View>
    <View style={[finance.row, { gap: 8 }]}><FinanceIcon name="goal-calendar" />
      <Text style={finance.body}>Hạn: {dateLabel(goal.deadline)}</Text></View>
    <Text style={finance.caption}>{goal.walletName} · {status}</Text>
  </View>;
}
