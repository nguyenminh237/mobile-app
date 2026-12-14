import { SafeAreaView } from 'react-native-safe-area-context';
import { useRef, useState } from 'react';
import { Link, useRouter } from 'expo-router';
import { ScrollView, KeyboardAvoidingView, Platform, Pressable, Text, View } from 'react-native';
import { authApi } from '../auth/api';
import { validateLogin, validateRegister } from '../auth/validation';
import { ClientError, errorMessage, fieldErrors } from '../api/errors';
import { useApp } from './AppProvider';
import { FormField } from './FormField';
import { Button, Hero, Icon, Notice, viewport, styles } from './ui';
export function AuthForm({ register = false }: { register?: boolean }) {
  const { session, state } = useApp(), router = useRouter();
  const [displayName, setName] = useState(''), [email, setEmail] = useState(''), [password, setPassword] = useState(''), [confirmation, setConfirmation] = useState('');
  const [errors, setErrors] = useState<Record<string, string>>({}), [message, setMessage] = useState(''), [busy, setBusy] = useState(false), [created, setCreated] = useState(false);
  const [waitUntil, setWaitUntil] = useState(0); const locked = useRef(false);
  async function submit() {
    if (locked.current) return;
    if (Date.now() < waitUntil) { setMessage(`Vui lòng chờ ${Math.ceil((waitUntil - Date.now()) / 1000)} giây rồi gửi lại.`); return; }
    const input = { displayName: displayName.trim(), email: email.trim(), password };
    const validation = register ? validateRegister(input, confirmation) : validateLogin(input);
    setErrors(validation); if (Object.keys(validation).length) return;
    locked.current = true; setBusy(true); setMessage('');
    try {
      if (register) { await authApi(session.http).register(input); setCreated(true); setPassword(''); setConfirmation(''); }
      else await session.login({ email: input.email, password });
    } catch (error) { setMessage(errorMessage(error)); setErrors(fieldErrors(error)); if (error instanceof ClientError && error.retryAfter) setWaitUntil(Date.now() + error.retryAfter * 1000); }
    finally { locked.current = false; setBusy(false); }
  }
  return <SafeAreaView style={viewport.surface}>
    <KeyboardAvoidingView style={viewport.fill} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={[viewport.column, { paddingHorizontal: 24, paddingTop: register ? 8 : 24, paddingBottom: 24, gap: register ? 14 : 20 }]}>
        {register && <Pressable accessibilityRole="button" accessibilityLabel="Quay lại Đăng nhập" onPress={() => router.dismissTo('/login')} style={{ minHeight: 32, justifyContent: 'center' }}><Icon name="back" /></Pressable>}
        <Hero kind={register ? 'register' : 'login'} title={register ? 'Tạo tài khoản' : 'Chào mừng trở lại'} />
        {created ? <><Notice>Đã tạo tài khoản thành công. Hãy đăng nhập để tiếp tục.</Notice><Button title="Đi đến Đăng nhập" onPress={() => router.dismissTo('/login')} /></> : <>
          {register && <FormField label="Họ và tên" icon="user" value={displayName} onChangeText={setName} error={errors.displayName} editable={!busy} autoCapitalize="words" autoComplete="name" />}
          <FormField label="Email" icon="mail" value={email} onChangeText={setEmail} error={errors.email} editable={!busy} keyboardType="email-address" autoComplete="email" />
          <FormField label="Mật khẩu" icon="lock" value={password} onChangeText={setPassword} error={errors.password} editable={!busy} password autoComplete={register ? 'new-password' : 'current-password'} />
          {register && <FormField label="Xác nhận mật khẩu" icon="lock" value={confirmation} onChangeText={setConfirmation} error={errors.confirmation} editable={!busy} password />}
          <Notice error>{message || (!register ? state.notice : undefined)}</Notice>
          <View style={{ marginTop: register ? 8 : 22 }}><Button title={register ? 'Đăng ký' : 'Đăng nhập'} busy={busy} onPress={() => { void submit(); }} /></View>
          <Text style={[styles.text, { textAlign: 'center' }]}>{register ? 'Đã có tài khoản? ' : 'Chưa có tài khoản? '}
            <Link href={register ? '/login' : '/register'} dismissTo={register} style={styles.link}>{register ? 'Đăng nhập' : 'Đăng ký'}</Link>
          </Text>
        </>}
      </ScrollView>
    </KeyboardAvoidingView>
  </SafeAreaView>;
}
