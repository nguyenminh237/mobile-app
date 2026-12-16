import { Stack } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { AppProvider, useApp } from '../components/AppProvider';
import { ReminderRouting } from '../recurring/ReminderRouting';
function Routes() {
  const { state, session } = useApp();
  const authenticated = state.phase === 'ready';
  return <><StatusBar style="dark" /><Stack key={session.epoch} screenOptions={{ headerShown: false, contentStyle: { backgroundColor: '#fefeff' } }}>
    <Stack.Screen name="index" />
    <Stack.Protected guard={state.phase === 'anonymous'}><Stack.Screen name="login" /><Stack.Screen name="register" /></Stack.Protected>
    <Stack.Protected guard={authenticated && state.user?.walletSetupRequired === true}><Stack.Screen name="wallet-setup" /></Stack.Protected>
    <Stack.Protected guard={authenticated && state.user?.walletSetupRequired === false}><Stack.Screen name="wallets" />
      <Stack.Screen name="wallet-add" />
      <Stack.Screen name="transactions/index" />
      <Stack.Screen name="transactions/new" />
      <Stack.Screen name="transactions/[id]" />
      <Stack.Screen name="transfers/index" />
      <Stack.Screen name="transfers/new" />
      <Stack.Screen name="activities/index" />
      <Stack.Screen name="goals/index" />
      <Stack.Screen name="goals/new" />
      <Stack.Screen name="goals/[id]/index" />
      <Stack.Screen name="goals/[id]/edit" />
      <Stack.Screen name="goals/[id]/entry" />
      <Stack.Screen name="overview" />
      <Stack.Screen name="voice/index" />
      <Stack.Screen name="reports/index" />
      <Stack.Screen name="budgets" />
      <Stack.Screen name="recurring" />
    </Stack.Protected>
  </Stack><ReminderRouting /></>;
}
export default function Layout() { return <SafeAreaProvider><AppProvider><Routes /></AppProvider></SafeAreaProvider>; }
