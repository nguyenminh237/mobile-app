import assert from 'node:assert/strict';
import test from 'node:test';
import type { Request } from '../src/api/http';
import { goalsApi, goalsPath } from '../src/savings/goals-api';
import { goal, json, ledgerSession, uuid } from './savings-reports-fixture';

test('goal routes only send contract fields and preserve large string ID and amount', async () => {
  const requests: Request[] = [];
  const session = await ledgerSession(async request => {
    requests.push(request);
    return json(request.operation === 'listGoals' ? { items: [goal] } : goal, request.operation === 'createGoal' ? 201 : 200);
  });
  const api = goalsApi(session), input = { walletId: goal.walletId, name: goal.name, targetAmount: goal.targetAmount, deadline: goal.deadline };
  assert.equal((await api.listGoals()).items[0].id, goal.id);
  await api.listGoals(true);
  await api.getGoal(goal.id);
  await api.createGoal({ key: uuid, method: 'POST', path: goalsPath, body: JSON.stringify(input) });
  await api.updateGoal(goal.id, { ...input, version: 4 });
  assert.deepEqual(requests.map(r => [r.method, r.path]), [
    ['GET', goalsPath], ['GET', goalsPath + '?includeArchived=true'], ['GET', goalsPath + '/' + goal.id],
    ['POST', goalsPath], ['PATCH', goalsPath + '/' + goal.id],
  ]);
  assert.deepEqual(requests[3].headers, { 'Idempotency-Key': uuid });
  assert.deepEqual(JSON.parse(requests[4].body!), { name: goal.name, targetAmount: goal.targetAmount, deadline: goal.deadline, version: 4 });
});
