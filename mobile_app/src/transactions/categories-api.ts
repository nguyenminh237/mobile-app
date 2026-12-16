import type { CategoryList, TransactionType } from '../api/contracts';
import type { Session } from '../auth/session';
import { withQuery } from '../api/query';
export function listCategories(session: Session, type?: TransactionType, includeInactive = false) {
  return session.request<CategoryList>({ operation: 'listCategories', method: 'GET',
    path: withQuery('/api/v1/categories', { type, includeInactive: includeInactive || undefined }), expectedStatus: 200 });
}
