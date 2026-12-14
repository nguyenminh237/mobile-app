import { useEffect, useState, useSyncExternalStore } from 'react';
import { useApp } from './AppProvider';
import type { LedgerCreationRecord } from '../transactions/ledger-creation-store';

export function useLedgerRefresh() {
  const { ledgerRefresh, session } = useApp();
  const snapshot = useSyncExternalStore(ledgerRefresh.subscribe, ledgerRefresh.snapshot, ledgerRefresh.snapshot);
  return snapshot.epoch === session.epoch ? snapshot : undefined;
}
export function useLedgerPending() {
  const { ledger, ledgerRevision, session, state } = useApp();
  const epoch = session.epoch, owner = state.phase === 'ready' ? state.user?.id : undefined;
  const [read, setRead] = useState<{ tag: string; record?: LedgerCreationRecord | null; error?: unknown }>();
  const [attempt, setAttempt] = useState(0);
  const tag = [epoch, owner, ledgerRevision, attempt].join(':');
  useEffect(() => {
    if (!owner) return;
    let current = true;
    void ledger.store.read(owner).then(record => {
      if (current && session.epoch === epoch) setRead({ tag, record });
    }).catch(error => {
      if (current && session.epoch === epoch) setRead({ tag, error });
    });
    return () => { current = false; };
  }, [tag, epoch, owner, ledger, session]);
  return { loading: !owner || read?.tag !== tag, record: read?.tag === tag ? read.record : undefined,
    error: read?.tag === tag ? read.error : undefined, reload: () => setAttempt(n => n + 1) };
}
