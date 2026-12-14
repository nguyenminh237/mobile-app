import assert from 'node:assert/strict';
import test from 'node:test';
import type { Request } from '../src/api/http';
import { goalsApi, goalPath, entriesPath } from '../src/savings/goals-api';
import { apiError, entry, goal, json, ledgerSession, page, uuid } from './savings-reports-fixture';

test('entry POST carries only the frozen command and lifecycle POSTs carry version only', async () => {
  const requests: Request[] = [];
  const session = await ledgerSession(async request => {
    requests.push(request);
    switch (request.operation) {
      case 'createGoalEntry': return json(entry, 201);
      case 'listGoalEntries': return json(page([entry], 1, 2));
      case 'archiveGoal': return apiError('CONCURRENT_MODIFICATION', 409);
      default: return json(goal);
    }
  });
  const api = goalsApi(session), path = entriesPath(goal.id);
  const body = JSON.stringify({ type: 'ALLOCATE', amount: '30000', note: entry.note });
  assert.deepEqual(await api.createGoalEntry({ key: uuid, method: 'POST', path, body }), entry);
  assert.deepEqual((await api.listGoalEntries(goal.id, 1)).items, [entry]);
  await assert.rejects(api.archiveGoal(goal.id, { version: 3 }), { status: 409 });
  await api.restoreGoal(goal.id, { version: 4 });
  assert.deepEqual(requests.map(r => [r.path, r.body, r.headers]), [
    [path, body, { 'Idempotency-Key': uuid }], [path + '?page=1&size=20', undefined, undefined],
    [goalPath(goal.id) + '/archive', '{"version":3}', undefined], [goalPath(goal.id) + '/restore', '{"version":4}', undefined],
  ]);
});
