import type React from 'react';
import { ActivityIndicator, Image, Pressable, StyleSheet, Text, View } from 'react-native';
import { LinearGradient } from 'expo-linear-gradient';
import { Image as AssetImage } from 'expo-image';
export const colors = { ink: '#141b38', primary: '#008a7d', background: '#fefeff', border: '#d9dde6', tint: '#e5f5f1', muted: '#667085', error: '#ad293d' };
export const styles = StyleSheet.create({
  heading: { fontSize: 34, lineHeight: 42, fontWeight: '700', color: colors.ink, textAlign: 'center' },
  text: { fontSize: 18, lineHeight: 24, color: colors.ink },
  link: { fontSize: 18, fontWeight: '700', color: colors.primary, paddingVertical: 10, textAlign: 'center' },
  card: { padding: 20, borderRadius: 16, borderWidth: 1, borderColor: colors.border, gap: 8 },
});
export const viewport = StyleSheet.create({
  surface: { flex: 1, backgroundColor: colors.background },
  column: { width: '100%', maxWidth: 520, alignSelf: 'center' },
  fill: { flex: 1 },
});
export function Button({ title, onPress, busy, disabled, secondary, icon, danger }: { title: string; onPress: () => void; busy?: boolean; disabled?: boolean; secondary?: boolean; icon?: React.ReactNode; danger?: boolean }) {
  return <Pressable accessibilityRole="button" accessibilityLabel={busy ? `${title}, đang gửi` : title} accessibilityState={{ disabled: !!disabled || !!busy, busy: !!busy }}
    disabled={disabled || busy} onPress={onPress} style={{ opacity: disabled || busy ? 0.5 : 1, borderRadius: 12, overflow: 'hidden' }}>
    <LinearGradient colors={danger ? ['#fff0ee', '#fff0ee'] : secondary ? [colors.background, colors.background] : ['#00988b', '#007e73']} start={{ x: 0, y: 0 }} end={{ x: 1, y: 0 }}
      style={{ minHeight: 54, paddingHorizontal: 16, paddingVertical: 12, borderWidth: secondary || danger ? 1 : 0, borderColor: danger ? '#ff3e27' : colors.border, borderRadius: 12, flexDirection: 'row', gap: 10, alignItems: 'center', justifyContent: 'center' }}>
      {busy ? <ActivityIndicator color={secondary ? colors.primary : 'white'} /> : icon}
      <Text style={{ color: danger ? '#ad293d' : secondary ? colors.primary : 'white', fontWeight: '700', fontSize: 20 }}>{busy ? 'Đang xử lý…' : title}</Text>
    </LinearGradient>
  </Pressable>;
}
export function Notice({ children, error = false }: { children?: React.ReactNode; error?: boolean }) {
  return children ? <Text accessibilityRole={error ? 'alert' : undefined} accessibilityLiveRegion="polite" style={{ fontSize: 16, lineHeight: 23, color: error ? colors.error : colors.primary }}>{children}</Text> : null;
}
const icons = {
  mail: require('../../assets/onboarding/mail.svg'), lock: require('../../assets/onboarding/lock.svg'), eye: require('../../assets/onboarding/eye.svg'),
  user: require('../../assets/onboarding/user.svg'), back: require('../../assets/onboarding/back.svg'), wallet: require('../../assets/onboarding/wallet.svg'),
  coins: require('../../assets/onboarding/coins.svg'), info: require('../../assets/onboarding/info.svg'),
};
export type IconName = keyof typeof icons;
export function Icon({ name }: { name: IconName }) { return <AssetImage source={icons[name]} style={{ width: name === 'back' ? 20 : 24, height: name === 'back' ? 20 : 24 }} contentFit="contain" accessible={false} />; }
export function Hero({ kind, title, subtitle }: { kind: 'login' | 'register' | 'wallet'; title: string; subtitle?: string }) {
  const crop = { login: { width: 236, height: 170, left: -113, top: -138 }, register: { width: 216, height: 144, left: -559, top: -149 }, wallet: { width: 224, height: 135, left: -988, top: -149 } }[kind];
  return <View style={{ alignItems: 'center', gap: kind === 'login' ? 30 : 21, paddingTop: kind === 'login' ? 36 : 0, marginBottom: kind === 'login' ? 20 : 6 }}>
    <View accessible={false} style={{ width: crop.width, height: crop.height, overflow: 'hidden' }}>
      <Image source={require('../../assets/onboarding/illustrations.png')} resizeMode="stretch" style={{ width: 1774, height: 887, position: 'absolute', left: crop.left, top: crop.top }} />
    </View>
    <View style={{ alignItems: 'center', gap: 6 }}>
      <Text accessibilityRole="header" style={styles.heading}>{title}</Text>
      {subtitle && <Text style={styles.text}>{subtitle}</Text>}
    </View>
  </View>;
}
