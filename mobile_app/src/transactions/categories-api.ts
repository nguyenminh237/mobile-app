import type { CategoryList, TransactionType } from '../api/contracts';
import type { Session } from '../auth/session';
import { ClientError } from '../api/errors';
import { withQuery } from '../api/query';
export function listCategories(session: Session, type?: TransactionType, includeInactive = false) {
  return session.request<CategoryList>({ operation: 'listCategories', method: 'GET',
    path: withQuery('/api/v1/categories', { type, includeInactive: includeInactive || undefined }), expectedStatus: 200 });
}

export async function listHistoryCategories(session: Session): Promise<CategoryList & { activeOnly?: boolean }> {
  const epoch = session.epoch;
  try {
    return await listCategories(session, undefined, true);
  } catch (error) {
    if (!(error instanceof ClientError) || (error.status !== 400 && error.status !== 500)) throw error;
    // If the history query fails, the standard catalogue can still populate the filter.
    session.assert(epoch);
    return { ...await listCategories(session), activeOnly: true };
  }
}
