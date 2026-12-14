import type { Goal, GoalEntry, GoalEntryPage, GoalList, GoalUpdateInput, VersionInput } from '../api/contracts';
import { withQuery } from '../api/query';
import type { Session } from '../auth/session';
import { ledgerId } from '../transactions/ledger-validation';

export const goalsPath = '/api/v1/goals';
export const goalPath = (id: string) => goalsPath + '/' + ledgerId(id);
export const entriesPath = (id: string) => goalPath(id) + '/entries';
type Replay = Readonly<{ key: string; method: 'POST'; path: string; body: string }>;

export function goalsApi(session: Session) {
  function postVersion(id: string, action: 'archive' | 'restore', { version }: VersionInput) {
    return session.request<Goal>({ operation: action === 'archive' ? 'archiveGoal' : 'restoreGoal', method: 'POST',
      path: goalPath(id) + '/' + action, body: JSON.stringify({ version }), expectedStatus: 200 });
  }
  return {
    listGoals: (includeArchived?: boolean) => session.request<GoalList>({
      operation: 'listGoals', method: 'GET', path: withQuery(goalsPath, { includeArchived }), expectedStatus: 200,
    }),
    getGoal: (id: string) => session.request<Goal>({
      operation: 'getGoal', method: 'GET', path: goalPath(id), expectedStatus: 200,
    }),
    createGoal: ({ key, method, path, body }: Replay) => session.request<Goal>({
      operation: 'createGoal', method, path, body, headers: { 'Idempotency-Key': key }, expectedStatus: 201,
    }),
    updateGoal: (id: string, { name, targetAmount, deadline, version }: GoalUpdateInput) => session.request<Goal>({
      operation: 'updateGoal', method: 'PATCH', path: goalPath(id),
      body: JSON.stringify({ name, targetAmount, deadline, version }), expectedStatus: 200,
    }),
    createGoalEntry: ({ key, method, path, body }: Replay) => session.request<GoalEntry>({
      operation: 'createGoalEntry', method, path, body, headers: { 'Idempotency-Key': key }, expectedStatus: 201,
    }),
    listGoalEntries: (id: string, page = 0, size = 20) => session.request<GoalEntryPage>({
      operation: 'listGoalEntries', method: 'GET', path: withQuery(entriesPath(id), { page, size }), expectedStatus: 200,
    }),
    archiveGoal: (id: string, input: VersionInput) => postVersion(id, 'archive', input),
    restoreGoal: (id: string, input: VersionInput) => postVersion(id, 'restore', input),
  };
}
