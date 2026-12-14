import { Redirect } from 'expo-router';
import { ActivityIndicator, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { useApp } from '../components/AppProvider';
import { Button, Notice, styles, viewport } from '../components/ui';
import { errorMessage } from '../api/errors';
export default function Index() {
  const { state, session } = useApp();
  if (state.phase === 'anonymous') return <Redirect href="/login" />;
  if (state.phase === 'ready') return <Redirect href={state.user?.walletSetupRequired ? '/wallet-setup' : '/overview'} />;
  return <SafeAreaView style={viewport.surface}>
    <View style={[viewport.column, { flex: 1, justifyContent: 'center', gap: 16, paddingHorizontal: 24 }]}>
      <Text accessibilityRole="header" style={[styles.heading, { fontSize: 26 }]}>Đang kiểm tra phiên</Text>
      {state.phase === 'loading' ? <ActivityIndicator accessibilityLabel="Đang tải hồ sơ" /> : <>
        <Notice error>{errorMessage(state.error)}</Notice><Button title="Thử lại" onPress={() => { void session.retryProfile(); }} />
        <Button secondary title="Đăng xuất" onPress={() => { void session.logout(); }} />
      </>}
    </View>
  </SafeAreaView>;
}
