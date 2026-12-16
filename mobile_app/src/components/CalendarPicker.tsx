import { useState } from 'react';
import { Keyboard, Pressable, StyleSheet, Text, View } from 'react-native';
import { vietnamToday } from '../transactions/ledger-validation';
import { FinanceIcon, finance } from './FinanceUI';
import { FormField } from './FormField';
import { dateLabel } from './LedgerUI';
import { colors, Notice } from './ui';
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

const weekdayLabels = ['T2', 'T3', 'T4', 'T5', 'T6', 'T7', 'CN'];

export function CalendarDayField({ label, value, onChange, onClear, anchor, disabled, error, minDate = '1900-01-01', maxDate }: {
  label: string; value?: string; onChange: (date: string) => void; onClear?: () => void; anchor?: string;
  disabled?: boolean; error?: string; minDate?: string; maxDate?: string;
}) {
  const [open, setOpen] = useState(false), [choosingMonth, setChoosingMonth] = useState(false);
  const today = vietnamToday(), currentMonth = today.slice(0, 7);
  const lastDate = maxDate ?? today;
  const firstMonth = minDate.slice(0, 7), lastMonth = lastDate.slice(0, 7);
  const [month, setMonth] = useState(currentMonth);
  function toggle() {
    if (!open) {
      Keyboard.dismiss();
      const preferred = value?.slice(0, 7) || anchor || currentMonth;
      const start = /^\d{4}-(0[1-9]|1[0-2])$/.test(preferred) ? preferred : currentMonth;
      const initial = start < firstMonth || start > lastMonth ? currentMonth : start;
      setMonth(initial < firstMonth ? firstMonth : initial > lastMonth ? lastMonth : initial);
      setChoosingMonth(false);
    }
    setOpen(!open);
  }
  function pick(date: string) { onChange(date); setOpen(false); }
  const previous = shiftMonth(month, -1), next = shiftMonth(month, 1);
  return <View style={{ gap: 6 }}>
    <Text style={finance.body}>{label}</Text>
    <Pressable accessibilityRole="button" accessibilityLabel={`${label}, ${value ? dateLabel(value) : 'chưa chọn'}`}
      accessibilityState={{ expanded: open && !disabled, disabled }} disabled={disabled}
      style={[finance.card, finance.row, calendar.trigger, error && { borderColor: colors.error }]} onPress={toggle}>
      <FinanceIcon name="calendar" />
      <Text style={[finance.body, { flex: 1 }, disabled && { color: colors.muted }]}>{value ? dateLabel(value) : 'Chọn ngày'}</Text>
      {!disabled && <FinanceIcon name="chevron-down" />}
    </Pressable>
    <Notice error>{error}</Notice>
    {open && !disabled && <View style={calendar.panel}>
      <View style={finance.row}>
        <CalendarArrow direction="previous" label="Tháng trước" onPress={previous && previous >= firstMonth ? () => setMonth(previous) : undefined} />
        <Pressable accessibilityRole="button" accessibilityLabel={`Chọn tháng, ${monthLabel(month)}`}
          accessibilityState={{ expanded: choosingMonth }} onPress={() => setChoosingMonth(!choosingMonth)} style={[calendar.cell, { flex: 1 }]}>
          <Text style={finance.body}>{monthLabel(month)}</Text>
        </Pressable>
        <CalendarArrow direction="next" label="Tháng sau" onPress={next && next <= lastMonth ? () => setMonth(next) : undefined} />
      </View>
      {choosingMonth ? <CalendarMonths key={month} value={month} min={firstMonth} max={lastMonth}
        onSelect={nextMonth => { setMonth(nextMonth); setChoosingMonth(false); }} /> : <View style={calendar.grid}>
        {weekdayLabels.map(day => <View style={calendar.day} key={day}><Text style={[finance.caption, { textAlign: 'center' }]}>{day}</Text></View>)}
        {calendarDays(month).map((date, index) => {
          const unavailable = !!date && (date < minDate || date > lastDate);
          return <View style={calendar.day} key={date ?? index}>
            {date && <Pressable accessibilityRole="button" accessibilityLabel={dateLabel(date)}
              accessibilityState={{ selected: date === value, disabled: unavailable }} disabled={unavailable}
              onPress={() => pick(date)} style={[calendar.cell, date === value && calendar.selected]}>
              <Text style={{ color: unavailable ? colors.muted : colors.ink }}>{Number(date.slice(-2))}</Text>
            </Pressable>}
          </View>;
        })}
      </View>}
      <View style={[finance.row, { justifyContent: 'space-between' }]}>
        {today >= minDate && today <= lastDate && <Pressable accessibilityRole="button" onPress={() => pick(today)} style={calendar.action}>
          <Text style={{ color: colors.primary }}>Hôm nay</Text>
        </Pressable>}
        {onClear && value && <Pressable accessibilityRole="button" onPress={() => { onClear(); setOpen(false); }} style={calendar.action}>
          <Text style={{ color: colors.primary }}>Bỏ chọn ngày</Text>
        </Pressable>}
      </View>
    </View>}
  </View>;
}

const calendar = StyleSheet.create({
  trigger: { minHeight: 49, paddingHorizontal: 14, paddingVertical: 8 },
  panel: { borderWidth: 1, borderColor: colors.border, borderRadius: 12, padding: 8, gap: 6 },
  grid: { flexDirection: 'row', flexWrap: 'wrap' },
  day: { width: '14.28%' },
  cell: { minHeight: 44, alignItems: 'center', justifyContent: 'center', borderRadius: 8 },
  action: { minHeight: 44, justifyContent: 'center', paddingHorizontal: 8 },
  selected: { backgroundColor: colors.tint },
  arrow: { width: 44, minHeight: 44, alignItems: 'center', justifyContent: 'center' },
});
