import { useCallback, useEffect, useState } from 'react';
import type { PendingCreation } from '../wallets/pending-creation-store';
import { useApp } from './AppProvider';
export function usePending() {
  const { session, state, pendingStore, revision } = useApp();
  const owner = state.user!.id, epoch = session.epoch;
  const [result, setResult] = useState<{ loading: boolean; value: PendingCreation | null; error?: unknown }>({ loading: true, value: null });
  const [tick, setTick] = useState(0);
  const reload = useCallback(() => setTick(n => n + 1), []);
  useEffect(() => {
    let active = true; setResult({ loading: true, value: null });
    pendingStore.read(owner).then(value => { if (active && session.epoch === epoch) setResult({ loading: false, value }); }, error => { if (active && session.epoch === epoch) setResult({ loading: false, value: null, error }); });
    return () => { active = false; };
  }, [owner, epoch, pendingStore, session, revision, tick]);
  return { ...result, reload };
}
