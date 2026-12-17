import { useState } from 'react';
import { Pressable, Text, View } from 'react-native';
import Svg, { Circle } from 'react-native-svg';
import type { MonthSummary, MonthlyReport } from '../api/contracts';
import { CalendarArrow, CalendarMonths, monthLabel } from '../components/CalendarPicker';
import { shiftMonth } from '../components/calendar';
import { FinanceButton, FinanceIcon, finance, formatDong, negative, positive } from '../components/FinanceUI';
import { colors } from '../components/ui';
import { vietnamToday } from '../transactions/ledger-validation';

export function MonthSelector({ month, onSelect, compact, onClear, emptyLabel = 'Tất cả thời gian' }: {
  month: string; onSelect: (month: string) => void; compact?: boolean; onClear?: () => void; emptyLabel?: string;
}) {
  const [open, setOpen] = useState(false);
  const previous = month ? shiftMonth(month, -1) : undefined, next = month ? shiftMonth(month, 1) : undefined;
  function select(value: string) { onSelect(value); setOpen(false); }
  return <View style={{ gap: 8 }}>
    <View style={[finance.row, !compact && finance.card, { gap: 2 }]}>
      {month && <CalendarArrow direction="previous" label="Tháng trước" onPress={previous ? () => select(previous) : undefined} />}
      <Pressable accessibilityRole="button" accessibilityLabel={`Chọn tháng, ${month ? monthLabel(month) : emptyLabel}`} accessibilityState={{ expanded: open }}
        onPress={() => setOpen(!open)} style={[finance.row, { flex: 1, minHeight: 46, paddingHorizontal: month ? 2 : 12, gap: 8 }]}>
        <FinanceIcon name={compact ? 'overview-calendar' : 'calendar'} />
        <Text style={[finance.text, { flex: 1 }, compact && { fontWeight: '700' }]}>{month ? monthLabel(month) : emptyLabel}</Text>
        <FinanceIcon name={compact ? 'overview-down' : 'chevron-down'} />
      </Pressable>
      {month && <CalendarArrow direction="next" label="Tháng sau" onPress={next ? () => select(next) : undefined} />}
    </View>
    {open && <>
      <CalendarMonths key={month} value={month || vietnamToday().slice(0, 7)} onSelect={select} />
      {onClear && <FinanceButton compact variant="outline" title="Tất cả thời gian" onPress={() => { onClear(); setOpen(false); }} />}
    </>}
  </View>;
}
export function MonthTotals({ summary, dashboard }: { summary: MonthSummary; dashboard?: boolean }) {
  const net = (BigInt(summary.net) > 0n ? '+' : '') + formatDong(summary.net);
  const netColor = summary.net.startsWith('-') ? negative : positive;
  if (dashboard) return <>
    <View style={{ flexDirection: 'row', gap: 12 }}>
      {([{ label: 'Thu nhập', value: summary.income, icon: 'up', backgroundColor: '#e8f5eb', color: positive },
        { label: 'Chi tiêu', value: summary.expense, icon: 'down', backgroundColor: '#ffefed', color: negative }] as const).map(item =>
        <View key={item.label} style={[finance.row, { flex: 1, backgroundColor: item.backgroundColor, padding: 10, borderRadius: 12 }]}>
          <FinanceIcon name={item.icon} /><View style={{ flex: 1 }}>
            <Text style={[finance.caption, { color: colors.ink }]}>{item.label}</Text>
            <Text style={[finance.text, { fontWeight: '700', color: item.color }]}>
              {(item.value === '0' ? '' : item.icon === 'up' ? '+' : '−') + formatDong(item.value)}
            </Text>
          </View>
        </View>)}
    </View>
    <View style={[finance.row, { justifyContent: 'space-between', paddingVertical: 3 }]}>
      <Text style={finance.caption}>Chênh lệch tháng</Text><Text style={[finance.body, { color: netColor, fontWeight: '700' }]}>{net}</Text>
    </View>
  </>;
  return <View style={[finance.card, { backgroundColor: '#f5f7f8', flexDirection: 'row', paddingVertical: 12 }]}>
    {([{ label: 'Thu', value: formatDong(summary.income), color: positive },
      { label: 'Chi', value: formatDong(summary.expense), color: negative },
      { label: 'Chênh lệch', value: net, color: netColor }]).map((item, index) =>
      <View key={item.label} style={{ flex: 1, gap: 4, paddingHorizontal: 5, borderLeftWidth: index ? 1 : 0, borderColor: '#d9dde6' }}>
        <Text style={[finance.text, { textAlign: 'center' }]}>{item.label}</Text>
        <Text style={[finance.text, { color: item.color, fontWeight: '700', textAlign: 'center' }]}>{item.value}</Text>
      </View>)}
  </View>;
}

const palette = ['#ff6979', '#ff9d42', '#ffdf50', '#219d8c', '#5a81d3', '#8b68bd', '#548849'];
const percentage = new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 });
export function ExpenseBreakdown({ categories, total, onCategoryPress }: {
  categories: MonthlyReport['expenseByCategory']; total: string; onCategoryPress: (category: MonthlyReport['expenseByCategory'][number]) => void;
}) {
  const radius = 94, circumference = 2 * Math.PI * radius;
  const percentTotal = categories.reduce((sum, category) => sum + category.percentage, 0);
  const amount = BigInt(total);
  const chartTotal = amount >= 1000000n && amount % 1000000n === 0n
    ? (amount / 1000000n).toString() + ' triệu' : formatDong(total);
  let offset = 0;
  const arcs = categories.map((category, index) => {
    const length = percentTotal ? circumference * category.percentage / percentTotal : 0;
    const start = offset;
    offset += length;
    return { code: category.categoryCode, color: palette[index % palette.length], start, length };
  });
  return <View style={[finance.card, { gap: 16, paddingHorizontal: 16, paddingTop: 24, paddingBottom: 8 }]}>
    <View accessible={false} style={{ width: 230, height: 230, alignSelf: 'center', justifyContent: 'center', alignItems: 'center' }}>
      <Svg width={230} height={230} style={{ position: 'absolute', top: 0, left: 0 }}>
        <Circle cx={115} cy={115} r={radius} stroke="#e4e9eb" strokeWidth={42} fill="none" />
        {arcs.filter(arc => arc.length > 0).map(arc => <Circle key={arc.code} cx={115} cy={115} r={radius} fill="none"
          stroke={arc.color} strokeWidth={42} strokeDasharray={[arc.length, circumference]} strokeDashoffset={-arc.start}
          transform="rotate(-90 115 115)" />)}
      </Svg>
      <Text style={finance.text}>Tổng chi</Text>
      <Text style={[finance.heading, { fontSize: 28, textAlign: 'center', maxWidth: 132 }]}>{chartTotal}</Text>
    </View>
    <View>
      {categories.map((category, index) => <Pressable key={category.categoryCode} accessibilityRole="button"
        accessibilityLabel={`Xem giao dịch ${category.label}, ${formatDong(category.amount)}`} onPress={() => onCategoryPress(category)}
        style={[finance.row, { gap: 8, flexWrap: 'wrap',
        borderTopWidth: index ? 1 : 0, borderColor: '#e4e9eb', minHeight: 44, paddingVertical: 6 }]}>
        <View style={{ width: 22, height: 22, borderRadius: 11, backgroundColor: palette[index % palette.length] }} />
        <Text style={[finance.text, { flex: 1, minWidth: 72 }]}>{category.label}</Text>
        <Text style={finance.text}>{formatDong(category.amount)}</Text>
        <Text style={[finance.body, { minWidth: 52, textAlign: 'right' }]}>{percentage.format(category.percentage)}%</Text>
        <FinanceIcon name="section-next" />
      </Pressable>)}
    </View>
  </View>;
}
