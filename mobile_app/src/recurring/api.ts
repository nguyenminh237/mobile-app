import type { RecurringConfirmation, RecurringExpenseInput, RecurringExpenseReceipt, RecurringSchedule, TransactionInput } from '../api/contracts';
import type { Session } from '../auth/session';
import { ledgerId } from '../transactions/ledger-validation';

const path = '/api/v1/recurring-expenses';
const rulePath = (id: string) => `${path}/${ledgerId(id)}`;
const occurrence = (id: string, due: string) => `${rulePath(id)}/occurrences/${encodeURIComponent(due)}`;

export function recurringApi(session: Session) {
  return {
    list: () => session.request<RecurringSchedule>({ operation: 'listRecurringExpenses', method: 'GET', path, expectedStatus: 200 }),
    create: (input: RecurringExpenseInput, key: string) => session.request<RecurringExpenseReceipt>({
      operation: 'createRecurringExpense', method: 'POST', path, body: JSON.stringify(input),
      headers: { 'Idempotency-Key': key }, expectedStatus: 201 }),
    update: (id: string, input: RecurringExpenseInput) => session.request<void>({ operation: 'updateRecurringExpense', method: 'PUT',
      path: rulePath(id), body: JSON.stringify(input), expectedStatus: 204 }),
    stop: (id: string) => session.request<void>({ operation: 'stopRecurringExpense', method: 'DELETE', path: rulePath(id), expectedStatus: 204 }),
    confirm: (id: string, due: string, input: TransactionInput) => session.request<RecurringConfirmation>({
      operation: 'confirmRecurringExpense', method: 'POST', path: `${occurrence(id, due)}/confirm`,
      body: JSON.stringify(input), expectedStatus: 200 }),
    skip: (id: string, due: string) => session.request<void>({ operation: 'skipRecurringExpense', method: 'POST',
      path: `${occurrence(id, due)}/skip`, expectedStatus: 204 }),
  };
}
