import type { ActivityPage, ActivityResponse, operations } from '../api/contracts';
import type { Session } from '../auth/session';
import { withQuery } from '../api/query';

export type ActivityQuery = NonNullable<operations['listActivities']['parameters']['query']>;
export function listActivities(session: Session, query: ActivityQuery = {}) {
  return session.request<ActivityPage>({ operation: 'listActivities', method: 'GET',
    path: withQuery('/api/v1/activities', query), expectedStatus: 200 });
}
export const activityKey = (row: ActivityResponse) => row.kind + ':' + row.record.id;
