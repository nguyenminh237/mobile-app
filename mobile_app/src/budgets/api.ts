import type { BudgetLimitInput, MonthlyBudgetList } from '../api/contracts';
import type { Session } from '../auth/session';
import { reportMonth } from '../reports/monthly-view';

const path = '/api/v1/budgets';
const budgetPath = (month: string, category: string) => `${path}/${reportMonth(month)}/${encodeURIComponent(category)}`;

export function budgetsApi(session: Session) {
  return {
    list: (month: string) => session.request<MonthlyBudgetList>({ operation: 'listBudgets', method: 'GET',
      path: `${path}?month=${reportMonth(month)}`, expectedStatus: 200 }),
    put: (month: string, category: string, body: BudgetLimitInput) => session.request<void>({ operation: 'putBudget', method: 'PUT',
      path: budgetPath(month, category), body: JSON.stringify(body), expectedStatus: 204 }),
    remove: (month: string, category: string) => session.request<void>({ operation: 'deleteBudget', method: 'DELETE',
      path: budgetPath(month, category), expectedStatus: 204 }),
  };
}
