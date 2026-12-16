import { useState } from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import { vietnamToday } from '../transactions/ledger-validation';
import { FinanceIcon, finance } from './FinanceUI';
import { FormField } from './FormField';
import { dateLabel } from './LedgerUI';
import { colors } from './ui';
import { calendarDays, calendarMonth, shiftMonth } from './calendar';

export function monthLabel(value: string) {
  return `Tháng ${Number(value.slice(5))}, ${value.slice(0, 4)}`;
}

export function CalendarArrow({ direction, label, onPress }: { direction: 'previous' | 'next'; label: string; onPress?: () => void }) {
  return <Pressable accessibilityRole="button" accessibilityLabel={label} accessibilityState={{ disabled: !onPress }}
    disabled={!onPress} onPress={onPress} style={calendar.arrow}>
    <Text style={{ color: onPress ? colors.primary : colors.muted, fontSize: 25 }}>{direction === 'previous' ? '‹' : '›'}</Text>
  </Pressable>;
}

export function CalendarMonths({ value, onSelect, min, max }: { value: string; onSelect: (month: string) => void; min?: string; max?: string }) {
  const [input, setInput] = useState(value.slice(0, 4));
  const year = Number(input), valid = /^[0-9]{1,4}$/.test(input) && year >= 1;
  const firstYear = min ? Number(min.slice(0, 4)) : 1;
  const lastYear = max ? Number(max.slice(0, 4)) : 9999;
  return <View style={calendar.panel}>
    <View style={finance.row}>
      <CalendarArrow direction="previous" label="Năm trước" onPress={valid && year > firstYear ? () => setInput(String(year - 1)) : undefined} />
      <View style={{ flex: 1 }}><FormField label="Năm" labelPlacement="hidden" keyboardType="number-pad"
        value={input} onChangeText={setInput} maxLength={4} inputStyle={{ textAlign: 'center' }} /></View>
      <CalendarArrow direction="next" label="Năm sau" onPress={valid && year < lastYear ? () => setInput(String(year + 1)) : undefined} />
    </View>
    <View style={calendar.grid}>
      {Array.from({ length: 12 }, (_, index) => {
        const month = valid ? calendarMonth(year, index + 1) : '', selected = month === value;
        const disabled = !valid || !!(min && month < min) || !!(max && month > max);
        return <View key={index} style={{ width: '25%' }}>
          <Pressable accessibilityRole="button" accessibilityLabel={`Tháng ${index + 1}`} accessibilityState={{ selected, disabled }}
            disabled={disabled} onPress={() => onSelect(month)} style={[calendar.cell, selected && calendar.selected]}>
            <Text style={{ color: disabled ? colors.muted : colors.ink }}>Thg {index + 1}</Text>
          </Pressable>
        </View>;
      })}
    </View>
  </View>;
}

const firstLedgerMonth = '1900-01';
const weekdayLabels = ['T2', 'T3', 'T4', 'T5', 'T6', 'T7', 'CN'];

export function CalendarDayField({ label, value, onChange, anchor }: {
  label: string; value?: string; onChange: (date?: string) => void; anchor?: string;
}) {
  const [open, setOpen] = useState(false), [choosingMonth, setChoosingMonth] = useState(false);
  const today = vietnamToday(), currentMonth = today.slice(0, 7);
  const [month, setMonth] = useState(currentMonth);
  function toggle() {
    if (!open) {
      const start = value?.slice(0, 7) || anchor || currentMonth;
      setMonth(start < firstLedgerMonth || start > currentMonth ? currentMonth : start);
      setChoosingMonth(false);
    }
    setOpen(!open);
  }
  function pick(date?: string) { onChange(date); setOpen(false); }
  const previous = shiftMonth(month, -1), next = shiftMonth(month, 1);
  return <View style={{ gap: 6 }}>
    <Text style={finance.body}>{label}</Text>
    <Pressable accessibilityRole="button" accessibilityLabel={`${label}, ${value ? dateLabel(value) : 'chưa chọn'}`}
      accessibilityState={{ expanded: open }} style={[finance.card, finance.row, { minHeight: 48, paddingHorizontal: 12 }]} onPress={toggle}>
      <FinanceIcon name="calendar" />
      <Text style={finance.body}>{value ? dateLabel(value) : 'Chọn ngày'}</Text>
    </Pressable>
    {open && <View style={calendar.panel}>
      <View style={finance.row}>
        <CalendarArrow direction="previous" label="Tháng trước" onPress={previous && previous >= firstLedgerMonth ? () => setMonth(previous) : undefined} />
        <Pressable accessibilityRole="button" accessibilityLabel={`Chọn tháng, ${monthLabel(month)}`}
          accessibilityState={{ expanded: choosingMonth }} onPress={() => setChoosingMonth(!choosingMonth)} style={[calendar.cell, { flex: 1 }]}>
          <Text style={finance.body}>{monthLabel(month)}</Text>
        </Pressable>
        <CalendarArrow direction="next" label="Tháng sau" onPress={next && next <= currentMonth ? () => setMonth(next) : undefined} />
      </View>
      {choosingMonth ? <CalendarMonths key={month} value={month} min={firstLedgerMonth} max={currentMonth}
        onSelect={nextMonth => { setMonth(nextMonth); setChoosingMonth(false); }} /> : <View style={calendar.grid}>
        {weekdayLabels.map(day => <View style={calendar.day} key={day}><Text style={[finance.caption, { textAlign: 'center' }]}>{day}</Text></View>)}
        {calendarDays(month).map((date, index) => <View style={calendar.day} key={date ?? index}>
          {date && <Pressable accessibilityRole="button" accessibilityLabel={dateLabel(date)}
            accessibilityState={{ selected: date === value, disabled: date > today }} disabled={date > today}
            onPress={() => pick(date)} style={[calendar.cell, date === value && calendar.selected]}>
            <Text style={{ color: date > today ? colors.muted : colors.ink }}>{Number(date.slice(-2))}</Text>
          </Pressable>}
        </View>)}
      </View>}
      <View style={[finance.row, { justifyContent: 'space-between' }]}>
        <Pressable accessibilityRole="button" onPress={() => pick(today)} style={calendar.cell}><Text style={{ color: colors.primary }}>Hôm nay</Text></Pressable>
        <Pressable accessibilityRole="button" onPress={() => pick()} style={calendar.cell}><Text style={{ color: colors.primary }}>Bỏ chọn ngày</Text></Pressable>
      </View>
    </View>}
  </View>;
}

const calendar = StyleSheet.create({
  panel: { borderWidth: 1, borderColor: colors.border, borderRadius: 12, padding: 8, gap: 6 },
  grid: { flexDirection: 'row', flexWrap: 'wrap' },
  day: { width: '14.28%' },
  cell: { minHeight: 44, alignItems: 'center', justifyContent: 'center', borderRadius: 8 },
  selected: { backgroundColor: colors.tint },
  arrow: { width: 44, minHeight: 44, alignItems: 'center', justifyContent: 'center' },
});
