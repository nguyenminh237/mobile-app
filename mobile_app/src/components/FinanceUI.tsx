import { useState, type ComponentProps, type ReactNode } from 'react';
import { ActivityIndicator, Image, Pressable, StyleSheet, Text, View } from 'react-native';
import { Image as AssetImage } from 'expo-image';
import { useRouter } from 'expo-router';
import { LinearGradient } from 'expo-linear-gradient';
import { colors } from './ui';
import { FormField } from './FormField';
import { formatVnd } from '../wallets/money';
import { glyphs } from './finance-glyphs';

export const positive = '#006c3a';
export const negative = '#db392b';
export const formatDong = (value: string) => formatVnd(value).replace(' VND', ' đ');

export function FinanceMoneyField({ value, ...props }: Omit<ComponentProps<typeof FormField>, 'value' | 'keyboardType' | 'onFocus' | 'onBlur'> & { value: string }) {
  const [focused, setFocused] = useState(false);
  const displayed = !focused && /^[0-9]{1,15}$/.test(value) ? formatDong(value) : value;
  return <FormField {...props} value={displayed} keyboardType="number-pad"
    onFocus={() => setFocused(true)} onBlur={() => setFocused(false)} />;
}

export function FinanceIcon({ name }: { name: keyof typeof glyphs }) {
  const [source, width, height] = glyphs[name];
  return <AssetImage source={source} style={{ width, height }} contentFit="contain" accessible={false} />;
}

export function FinanceHeader({ title, center, right, onBack }: {
  title: string; center?: boolean; right?: ReactNode; onBack?: () => void;
}) {
  const router = useRouter();
  return <View style={[finance.header, center && { gap: 8 }]}>
    <Pressable accessibilityRole="button" accessibilityLabel="Quay lại" hitSlop={6} style={finance.headerAction}
      onPress={() => {
        if (onBack) onBack();
        else if (router.canGoBack()) router.back();
        else router.replace('/overview');
      }}><FinanceIcon name="back" /></Pressable>
    <Text accessibilityRole="header" style={[finance.heading, { flex: 1 }, center && { textAlign: 'center' }]}>{title}</Text>
    {(center || right) && <View style={finance.headerAction}>{right}</View>}
  </View>;
}

const tabs = [
  { label: 'Tổng quan', href: '/overview', icon: 'home', active: 'home-active' },
  { label: 'Giao dịch', href: '/transactions', icon: 'receipt', active: 'receipt-active' },
  { label: 'Tiết kiệm', href: '/goals', icon: 'piggy', active: 'piggy-active' },
  { label: 'Tài khoản', href: '/wallets', icon: 'account', active: 'account' },
] as const;

export function FinanceTabs({ selected, voice }: { selected: typeof tabs[number]['href']; voice?: boolean }) {
  const router = useRouter();
  return <View style={finance.tabBorder}><View accessibilityRole="tablist" style={finance.tabs}>
    {tabs.map(tab => {
      const active = tab.href === selected;
      const icon = selected === '/goals' && tab.href === '/transactions' ? 'goals-receipt'
        : selected === '/goals' && tab.href === '/wallets' ? 'goals-account' : active ? tab.active : tab.icon;
      return <Pressable accessibilityRole="tab" aria-selected={active} key={tab.href}
        onPress={() => {
          if (voice && active) router.dismissTo(tab.href);
          else if (!active) router.navigate(tab.href);
        }}
        style={[finance.tab, active && !voice && selected !== '/goals' && { backgroundColor: '#dff2ee' }]}>
        {voice && active
          ? <View style={finance.voiceTabIcon}><FinanceIcon name="voice-receipt" /></View>
          : <FinanceIcon name={icon} />}
        <Text style={[finance.tabLabel, active && { fontWeight: '700', color: colors.primary }]}>{tab.label}</Text>
      </Pressable>;
    })}
  </View></View>;
}

const crops = {
  travel: { width: 152, height: 156, left: -600, top: -179 },
  laptop: { width: 63, height: 62, left: -80, top: -410 },
  savings: { width: 64, height: 64, left: -80, top: -564 },
} as const;
export function FinanceIllustration({ kind }: { kind: keyof typeof crops }) {
  const { width, height, left, top } = crops[kind];
  return <View accessible={false} style={{ width, height, overflow: 'hidden', borderRadius: kind === 'travel' ? 36 : 16 }}>
    <Image accessible={false} source={require('../../assets/savings-reports/illustrations.png')} resizeMode="stretch"
      style={{ width: 1774, height: 887, position: 'absolute', left, top }} />
  </View>;
}
export const goalIllustration = (name: string) => /laptop|máy tính|computer/i.test(name) ? 'laptop' : 'savings';

export function FinanceNote({ children, accent }: { children: ReactNode; accent?: boolean }) {
  return <View style={[finance.note, accent && { backgroundColor: '#e0f2ef' }]}>
    <FinanceIcon name="info" /><Text style={[finance.body, { flex: 1 }]}>{children}</Text>
  </View>;
}

export function FinanceActionBar({ children, inset = 14 }: { children: ReactNode; inset?: number }) {
  return <View style={{ width: '100%', maxWidth: 520, alignSelf: 'center', backgroundColor: colors.background,
    paddingHorizontal: inset, paddingTop: 8, paddingBottom: 12, gap: 8 }}>{children}</View>;
}

export function FinanceButton({ title, onPress, icon, variant = 'primary', compact, wide, disabled, busy }: {
  title: string; onPress: () => void; icon?: keyof typeof glyphs; variant?: 'primary' | 'tint' | 'outline';
  compact?: boolean; wide?: boolean; disabled?: boolean; busy?: boolean;
}) {
  const main = variant === 'primary', outline = variant === 'outline';
  const textColor = main ? disabled ? '#546078' : '#fff' : '#007e73';
  return <Pressable accessibilityRole="button" accessibilityState={{ disabled: !!disabled || !!busy, busy: !!busy }}
    disabled={disabled || busy} onPress={onPress} style={{ flex: wide ? 1 : undefined, opacity: !main && disabled ? 0.55 : 1 }}>
    <LinearGradient colors={main ? disabled ? ['#d5dae3', '#d5dae3'] : ['#00988b', '#007e73']
      : variant === 'tint' ? ['#dff2ef', '#dff2ef'] : [colors.background, colors.background]}
      start={{ x: 0, y: 0 }} end={{ x: 1, y: 0 }} style={{ minHeight: compact ? 46 : 54, paddingVertical: 8, paddingHorizontal: 12,
        gap: 10, justifyContent: 'center', alignItems: 'center', flexDirection: 'row', borderRadius: 12,
        borderWidth: outline ? 1 : 0, borderColor: colors.primary }}>
      {busy ? <ActivityIndicator color={textColor} /> : icon && <FinanceIcon name={icon} />}
      <Text style={{ flexShrink: 1, textAlign: 'center', fontWeight: '700', color: textColor, fontSize: compact ? 16 : 20 }}>
        {busy ? 'Đang xử lý…' : title}
      </Text>
    </LinearGradient>
  </Pressable>;
}

export const finance = StyleSheet.create({
  heading: { color: colors.ink, fontSize: 24, lineHeight: 29, fontWeight: '700' },
  title: { color: colors.ink, fontSize: 22, lineHeight: 27, fontWeight: '700' },
  text: { color: colors.ink, fontSize: 18, lineHeight: 23 },
  body: { color: colors.ink, fontSize: 16, lineHeight: 21 },
  caption: { color: colors.muted, fontSize: 14, lineHeight: 19 },
  header: { flexDirection: 'row', alignItems: 'center', minHeight: 55, gap: 28, paddingHorizontal: 4 },
  headerAction: { width: 38, minHeight: 40, justifyContent: 'center', alignItems: 'center' },
  card: { borderColor: '#d9dde6', borderWidth: 1, borderRadius: 12, backgroundColor: colors.background },
  note: { minHeight: 48, backgroundColor: '#eff2f3', paddingVertical: 12, paddingHorizontal: 16, borderRadius: 12, flexDirection: 'row', alignItems: 'center', gap: 14 },
  row: { flexDirection: 'row', alignItems: 'center', gap: 10 },
  tabBorder: { borderTopWidth: 1, borderTopColor: '#e8ebef', backgroundColor: colors.background },
  tabs: { flexDirection: 'row', paddingVertical: 7, paddingHorizontal: 9, gap: 5, width: '100%', maxWidth: 520, alignSelf: 'center' },
  tab: { flex: 1, minHeight: 57, alignItems: 'center', justifyContent: 'center', gap: 3, borderRadius: 14 },
  voiceTabIcon: { backgroundColor: colors.primary, borderRadius: 3.25 },
  tabLabel: { color: colors.ink, fontSize: 14, lineHeight: 18 },
});
