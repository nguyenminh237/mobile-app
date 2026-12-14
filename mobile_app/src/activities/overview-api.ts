import type { OverviewResponse } from '../api/contracts';
import type { Session } from '../auth/session';
import { withQuery } from '../api/query';

export function getOverview(session: Session, month: string) {
  if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(month)) throw new Error('Nhập tháng theo YYYY-MM.');
  return session.request<OverviewResponse>({ operation: 'getOverview', method: 'GET',
    path: withQuery('/api/v1/overview', { month }), expectedStatus: 200 });
}
