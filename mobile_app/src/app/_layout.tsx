import { Stack, type NativeStackNavigationOptions } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import { useEffect, useState } from 'react';
import { AccessibilityInfo, Platform } from 'react-native';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { AppProvider, useApp } from '../components/AppProvider';
import { ReminderRouting } from '../recurring/ReminderRouting';
import type { HistoryParams } from '../transactions/filters';

const tabOptions = { animation: 'none' } satisfies NativeStackNavigationOptions;
const isFilteredHistory = (params?: HistoryParams) => !!(params?.month || params?.allTime || params?.walletId || params?.categoryCode);

function Routes() {
  const { state, session } = useApp();
  const authenticated = state.phase === 'ready';
  const [reduceMotion, setReduceMotion] = useState(true);
  useEffect(() => {
    let useInitialPreference = true;
    const subscription = AccessibilityInfo.addEventListener('reduceMotionChanged', enabled => {
      useInitialPreference = false;
      setReduceMotion(enabled);
    });
    void AccessibilityInfo.isReduceMotionEnabled().then(enabled => {
      if (useInitialPreference) setReduceMotion(enabled);
    }).catch(() => {});
    return () => { useInitialPreference = false; subscription.remove(); };
  }, []);
  const financeScreenOptions: NativeStackNavigationOptions = {
    animation: reduceMotion ? 'none' : Platform.OS === 'ios' ? 'simple_push' : 'ios_from_right',
    animationDuration: 220,
  };
  return <><StatusBar style="dark" /><Stack key={session.epoch} screenOptions={{ headerShown: false, contentStyle: { backgroundColor: '#fefeff' } }}>
    <Stack.Screen name="index" />
    <Stack.Protected guard={state.phase === 'anonymous'}><Stack.Screen name="login" /><Stack.Screen name="register" /></Stack.Protected>
    <Stack.Protected guard={authenticated && state.user?.walletSetupRequired === true}><Stack.Screen name="wallet-setup" /></Stack.Protected>
    <Stack.Protected guard={authenticated && state.user?.walletSetupRequired === false}>
      <Stack.Screen name="wallets" options={tabOptions} dangerouslySingular />
      <Stack.Screen name="wallet-add" options={financeScreenOptions} />
      {/* Filtered history can still be pushed from a report without replacing the transaction tab. */}
      <Stack.Screen name="transactions/index" options={({ route }) => isFilteredHistory(route.params) ? {} : tabOptions}
        dangerouslySingular={(name, params) => isFilteredHistory(params) ? undefined : name} />
      <Stack.Screen name="transactions/new" options={financeScreenOptions} />
      <Stack.Screen name="transactions/[id]" options={financeScreenOptions} />
      <Stack.Screen name="transfers/index" options={financeScreenOptions} />
      <Stack.Screen name="transfers/new" options={financeScreenOptions} />
      <Stack.Screen name="activities/index" />
      <Stack.Screen name="goals/index" options={tabOptions} dangerouslySingular />
      <Stack.Screen name="goals/new" options={financeScreenOptions} />
      <Stack.Screen name="goals/[id]/index" options={financeScreenOptions} />
      <Stack.Screen name="goals/[id]/edit" options={financeScreenOptions} />
      <Stack.Screen name="goals/[id]/entry" options={financeScreenOptions} />
      <Stack.Screen name="overview" options={tabOptions} dangerouslySingular />
      <Stack.Screen name="voice/index" options={financeScreenOptions} />
      <Stack.Screen name="reports/index" />
      <Stack.Screen name="budgets" options={financeScreenOptions} />
      <Stack.Screen name="recurring" options={financeScreenOptions} />
    </Stack.Protected>
  </Stack><ReminderRouting /></>;
}
export default function Layout() { return <SafeAreaProvider><AppProvider><Routes /></AppProvider></SafeAreaProvider>; }
