type Selection = { start: number; end: number };

const digitsOnly = (text: string) => text.replace(/\D/g, '');
const vndInput = /^(?:[0-9]+|[0-9]{1,3}(?:\.[0-9]{3})+|[0-9]{1,3}(?:[ \u00a0\u202f][0-9]{3})+)(?:\s*(?:VND|đ|₫))?$/i;
export const maxAmountInputDigits = 15;
export const amountInputLimitError = `Số tiền tối đa ${maxAmountInputDigits} chữ số.`;

export function formatAmountInput(digits: string) {
  return digits.replace(/\B(?=(\d{3})+(?!\d))/g, '.');
}

function cursorForDigits(display: string, count: number) {
  let position = 0;
  while (count > 0 && position < display.length) {
    if (display[position] !== '.') count--;
    position++;
  }
  return position;
}

function editedRange(previous: string, next: string, selection: Selection, cursor?: number) {
  const { start, end } = selection;
  const insertedEnd = next.length - (previous.length - end);
  if (insertedEnd >= start && previous.slice(0, start) === next.slice(0, start)
    && previous.slice(end) === next.slice(insertedEnd)) {
    return { start, end, inserted: next.slice(start, insertedEnd) };
  }

  const removedCount = previous.length - next.length;
  if (start === end && removedCount > 0) {
    // Some keyboards report the caret from before the edit. Confirm a deletion against the text.
    for (const position of [cursor, start - removedCount, start]) {
      if (position === undefined || position < 0 || position + removedCount > previous.length) continue;
      if (previous.slice(0, position) + previous.slice(position + removedCount) === next) {
        return { start: position, end: position + removedCount, inserted: '' };
      }
    }
  }

  // Use the changed span if the platform has not reported the preceding selection yet.
  let first = 0;
  while (first < previous.length && first < next.length && previous[first] === next[first]) first++;
  let previousEnd = previous.length, nextEnd = next.length;
  while (previousEnd > first && nextEnd > first && previous[previousEnd - 1] === next[nextEnd - 1]) {
    previousEnd--;
    nextEnd--;
  }
  return { start: first, end: previousEnd, inserted: next.slice(first, nextEnd) };
}

export function editAmountInput(previous: string, next: string, selection: Selection, cursor?: number) {
  let { start, end, inserted } = editedRange(previous, next, selection, cursor);
  const trimmed = inserted.trim();
  if (inserted && !vndInput.test(trimmed)) {
    return { error: 'Nhập số nguyên VND, ví dụ 150.000 đ.' };
  }

  if (!inserted && end === start + 1 && previous[start] === '.' && selection.start === selection.end) {
    // Skip the generated separator and delete the neighboring digit in the user's direction.
    if (selection.start === end) start--;
    else end++;
  }
  const before = digitsOnly(previous.slice(0, start)) + digitsOnly(inserted);
  const value = before + digitsOnly(previous.slice(end));
  // A historical amount can exceed today's write limit. Let the user shorten it digit by digit.
  if (value.length > maxAmountInputDigits && value.length >= digitsOnly(previous).length) return { error: amountInputLimitError };
  const position = cursorForDigits(formatAmountInput(value), before.length);
  return { value, position };
}
