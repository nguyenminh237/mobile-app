import { useCallback, useEffect } from 'react';
import { AppState } from 'react-native';
import { useFocusEffect } from 'expo-router';
import { useApp } from '../components/AppProvider';
import { useScopedRead } from '../components/useLedgerRead';
import { recurringApi } from './api';
import { syncReminders } from './reminders';

export function useRecurring(enabled = true) {
  const { session, origin, state } = useApp();
  const read = useScopedRead('recurring', [], () => recurringApi(session).list(), enabled);
  const owner = state.user?.id;
  useEffect(() => {
    if (owner && read.data) void syncReminders(owner, origin, read.data).catch(() => {});
  }, [owner, origin, read.data]);
  useFocusEffect(useCallback(() => {
    if (!enabled || !owner) return;
    const listener = AppState.addEventListener('change', status => { if (status === 'active') void read.reload(); });
    return () => listener.remove();
  }, [enabled, owner, read.reload]));
  return read;
}
