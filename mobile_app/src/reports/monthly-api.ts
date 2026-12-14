import type { MonthlyReport } from '../api/contracts';
import { withQuery } from '../api/query';
import type { Session } from '../auth/session';
import { ledgerId } from '../transactions/ledger-validation';
import { reportMonth } from './monthly-view';

export function getMonthlyReport(session: Session, month: string, walletId?: string) {
  return session.request<MonthlyReport>({ operation: 'getMonthlyReport', method: 'GET', expectedStatus: 200,
    path: withQuery('/api/v1/reports/monthly', { month: reportMonth(month), walletId: walletId ? ledgerId(walletId) : undefined }),
  });
}
