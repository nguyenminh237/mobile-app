import { useCallback, useEffect, useMemo, useSyncExternalStore } from 'react';
import { useFocusEffect } from 'expo-router';
import type { Page } from '../api/contracts';
import { useApp } from '../components/AppProvider';
import { useLedgerRefresh } from '../components/useLedgerPending';
import { PagedList } from './paged-list';

export function usePagedList<T>(label: string, filter: string, read: (page: number) => Promise<Page<T>>, rowKey: (row: T) => string) {
  const { session, ledgerRefresh } = useApp(), epoch = session.epoch;
  const refresh = useLedgerRefresh();
  const key = filter ? label + ' · ' + filter : label;
  const list = useMemo(() => new PagedList(rowKey, () => session.epoch === epoch), [rowKey, session, epoch, filter]);
  const state = useSyncExternalStore(list.subscribe, list.snapshot, list.snapshot);
  useEffect(() => () => list.invalidate(), [list]);
  const load = useCallback(() => { void list.load(read); }, [list, read]);
  useFocusEffect(useCallback(() => ledgerRefresh.watch(key, label, () => read(0)), [ledgerRefresh, key, label, read]));
  const value = refresh?.values[key] as Page<T> | undefined;
  const missing = refresh?.missing.includes(key);
  useEffect(() => {
    if (refresh?.revision) list.invalidate(true);
    if (!missing && !value) load();
  }, [list, load, refresh?.revision]);
  useEffect(() => { if (value) list.accept(value); }, [list, value]);
  return { ...state, stale: state.stale || !!missing, waiting: !!missing, load,
    more: state.totalPages !== undefined && state.next < state.totalPages };
}
