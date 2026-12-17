import { useEffect } from 'react';
import { usePathname, useRootNavigationState, useRouter } from 'expo-router';
import * as Notifications from 'expo-notifications';
import { useApp } from '../components/AppProvider';
import { remindersAvailable, reminderData, syncReminders } from './reminders';

export function ReminderRouting() {
  const { state, origin } = useApp(), router = useRouter(), navigation = useRootNavigationState();
  const pathname = usePathname();
  const owner = state.user?.id, ready = state.phase === 'ready' && state.user?.walletSetupRequired === false;
  useEffect(() => {
    if (state.phase === 'anonymous') void syncReminders().catch(() => {});
  }, [state.phase]);
  useEffect(() => {
    if (!remindersAvailable || !navigation?.key || !ready || pathname === '/' || pathname === '/login' || pathname === '/wallet-setup') return;
    function open(response: Notifications.NotificationResponse) {
      const data = reminderData(response);
      if (data?.kind !== 'recurring-expenses') return;
      Notifications.clearLastNotificationResponse();
      if (data.owner === owner && data.origin === origin && typeof data.ruleId === 'string' && typeof data.dueOn === 'string') {
        router.push({ pathname: '/recurring', params: { ruleId: data.ruleId, dueOn: data.dueOn } });
      }
    }
    const listener = Notifications.addNotificationResponseReceivedListener(open);
    const previous = Notifications.getLastNotificationResponse();
    if (previous) open(previous);
    return () => listener.remove();
  }, [navigation?.key, origin, owner, pathname, ready, router]);
  return null;
}
