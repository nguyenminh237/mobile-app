import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { useFocusEffect } from 'expo-router';
import type { QueryKey } from '../api/scoped-read';
import { useApp } from './AppProvider';

export function useLedgerRead<T>(read: () => Promise<T>) {
  const { session } = useApp(), epoch = session.epoch;
  const sequence = useRef(0);
  const [state, setState] = useState<{ data?: T; error?: unknown; loading: boolean }>({ loading: true });
  const reload = useCallback(async () => {
    const run = ++sequence.current;
    const active = () => sequence.current === run && session.epoch === epoch;
    setState(previous => ({ data: previous.data, loading: true }));
    try {
      const data = await read();
      if (active()) setState({ data, loading: false });
    } catch (error) { if (active()) setState({ error, loading: false }); }
  }, [read, epoch, session]);
  useEffect(() => {
    void reload();
    return () => { sequence.current++; };
  }, [reload]);
  return { ...state, reload };
}

const idle = { loading: false };
const idleSnapshot = () => idle;
const idleSubscribe = () => () => {};

export function useScopedRead<T>(kind: string, params: QueryKey['params'], read: () => Promise<T>, enabled = true) {
  const { session, scopedReads, ledgerRefresh, origin, state } = useApp();
  const reader = useRef(read);
  reader.current = read;
  const query = enabled && state.user
    ? scopedReads.query<T>({ origin, owner: state.user.id, epoch: session.epoch, kind, params })
    : undefined;
  const snapshot = useSyncExternalStore(query?.subscribe ?? idleSubscribe, query?.snapshot ?? idleSnapshot) as {
    loading: boolean; data?: T; error?: unknown;
  };
  const reload = useCallback(() => {
    if (!query) return;
    const captured = reader.current;
    const load = () => query.load(captured);
    return (ledgerRefresh.retryScoped(query.key, load) ?? load()).catch(() => {});
  }, [ledgerRefresh, query]);
  useFocusEffect(useCallback(() => {
    if (!query) return;
    const captured = reader.current;
    const stop = query.watch(captured);
    void query.load(captured).catch(() => {});
    return stop;
  }, [query]));
  return { ...snapshot, reload, revision: query?.revision };
}
