export function calendarMonth(year: number, month: number) {
  return `${String(year).padStart(4, '0')}-${String(month).padStart(2, '0')}`;
}

export function shiftMonth(value: string, offset: number): string | undefined {
  const [year, month] = value.split('-').map(Number);
  const index = year * 12 + month - 1 + offset;
  const nextYear = Math.floor(index / 12);
  return nextYear >= 1 && nextYear <= 9999 ? calendarMonth(nextYear, index % 12 + 1) : undefined;
}

export function calendarDays(month: string): (string | null)[] {
  const first = new Date(`${month}-01T00:00:00Z`);
  const end = new Date(first);
  end.setUTCMonth(end.getUTCMonth() + 1, 0);
  const leadingDays = (first.getUTCDay() + 6) % 7;
  return Array.from({ length: leadingDays + end.getUTCDate() }, (_, index) => index < leadingDays
    ? null : `${month}-${String(index - leadingDays + 1).padStart(2, '0')}`);
}
