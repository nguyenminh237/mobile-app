import type { CategoryList, TransactionType } from '../api/contracts';
import type { Session } from '../auth/session';
export function listCategories(session: Session, type: TransactionType) {
  return session.request<CategoryList>({ operation: 'listCategories', method: 'GET',
    path: '/api/v1/categories?type=' + type, expectedStatus: 200 });
}
