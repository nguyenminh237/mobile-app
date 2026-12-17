import { Platform } from 'react-native';
import * as Notifications from 'expo-notifications';
import type { RecurringSchedule } from '../api/contracts';

const channel = 'recurring-expenses';
export const remindersAvailable = Platform.OS === 'android' || Platform.OS === 'ios';
let updates = Promise.resolve();

async function allowed() {
  const permission = await Notifications.getPermissionsAsync();
  return permission.granted || permission.ios?.status === Notifications.IosAuthorizationStatus.PROVISIONAL;
}

async function configureChannel() {
  if (Platform.OS === 'android') {
    await Notifications.setNotificationChannelAsync(channel, { name: 'Khoản chi định kỳ', importance: Notifications.AndroidImportance.DEFAULT });
  }
}

export async function enableReminders() {
  if (!remindersAvailable) return false;
  await configureChannel();
  if (!await allowed()) await Notifications.requestPermissionsAsync();
  return allowed();
}

if (remindersAvailable) {
  Notifications.setNotificationHandler({ handleNotification: async () => ({
    shouldShowBanner: true, shouldShowList: true, shouldPlaySound: false, shouldSetBadge: false,
  }) });
}

export function reminderData(response: Notifications.NotificationResponse) {
  return response.notification.request.content.data;
}

export function syncReminders(owner?: string, origin?: string, schedule?: RecurringSchedule) {
  if (!remindersAvailable) return Promise.resolve();
  const next = updates.then(async () => {
    const existing = await Notifications.getAllScheduledNotificationsAsync();
    const reminders = existing.filter(item => item.content.data?.kind === channel);
    const desired = new Map<string, { ruleId: string; dueOn: string; date: Date }>();
    if (owner && origin && schedule && await allowed()) {
      await configureChannel();
      // 09:00 in Vietnam, including when the device is temporarily abroad.
      for (const item of schedule.occurrences) {
        const date = new Date(`${item.dueOn}T09:00:00+07:00`);
        if (date.getTime() <= Date.now() || desired.size >= 48) continue;
        desired.set(`${origin}/${owner}/${item.ruleId}/${item.dueOn}`, { ruleId: item.ruleId, dueOn: item.dueOn, date });
      }
    }
    for (const reminder of reminders) {
      const key = reminder.content.data?.key;
      if (typeof key === 'string' && desired.delete(key)) continue;
      await Notifications.cancelScheduledNotificationAsync(reminder.identifier);
    }
    for (const [key, item] of desired) {
      await Notifications.scheduleNotificationAsync({
        content: { title: 'Có khoản chi đến hạn', body: 'Mở ứng dụng để kiểm tra và ghi khoản chi.',
          data: { kind: channel, origin, owner, key, ruleId: item.ruleId, dueOn: item.dueOn } },
        trigger: { type: Notifications.SchedulableTriggerInputTypes.DATE, date: item.date, channelId: channel },
      });
    }
  });
  updates = next.catch(() => {});
  return next;
}
