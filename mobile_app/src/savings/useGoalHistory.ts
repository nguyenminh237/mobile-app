import { useCallback, useEffect, useMemo, useSyncExternalStore } from 'react';
import { PagedList } from '../activities/paged-list';
import type { GoalEntry } from '../api/contracts';
import { useApp } from '../components/AppProvider';
import { useScopedRead } from '../components/useLedgerRead';
import { goalsApi } from './goals-api';

const rowId = (row: GoalEntry) => row.id;
export function useGoalHistory(goalId: string) {
  const { session } = useApp(), epoch = session.epoch;
  const first = useScopedRead('goal-history', [goalId, 0, 20], () => goalsApi(session).listGoalEntries(goalId), !!goalId);
  const list = useMemo(() => {
    const result = new PagedList<GoalEntry>(rowId, () => session.epoch === epoch);
    if (first.data) result.accept(first.data);
    return result;
  }, [epoch, first.data, goalId, session]);
  useEffect(() => () => list.invalidate(), [list]);
  const state = useSyncExternalStore(list.subscribe, list.snapshot, list.snapshot);
  const load = useCallback(() => {
    if (first.data) void list.load(page => goalsApi(session).listGoalEntries(goalId, page));
  }, [first.data, list, session, goalId]);
  return { first, ...state, load, more: state.totalPages !== undefined && state.next < state.totalPages };
}
