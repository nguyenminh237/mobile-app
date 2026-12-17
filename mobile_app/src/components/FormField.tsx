import { useState, type ComponentRef, type Ref } from 'react';
import { Pressable, Text, TextInput, View, type TextInputProps, type ViewStyle, type TextStyle } from 'react-native';
import { colors, Icon, type IconName, Notice } from './ui';
type Props = TextInputProps & {
  label: string; error?: string; icon?: IconName; password?: boolean; leading?: React.ReactNode; trailing?: React.ReactNode;
  containerStyle?: ViewStyle; inputStyle?: TextStyle; labelPlacement?: 'above' | 'inline' | 'hidden'; inputRef?: Ref<ComponentRef<typeof TextInput>>;
};
export function FormField({ label, error, icon, password, leading, trailing, containerStyle, inputStyle, inputRef, labelPlacement = 'above', ...props }: Props) {
  const [visible, setVisible] = useState(false);
  return <View style={{ gap: 4 }}>{labelPlacement === 'above' && <Text style={{ color: colors.ink, fontSize: 16 }}>{label}</Text>}
    <View style={{ minHeight: 50, borderWidth: 1.5, borderColor: error ? colors.error : colors.border, borderRadius: 12, flexDirection: 'row', alignItems: 'center', paddingHorizontal: 16, gap: 16, ...containerStyle }}>
      {leading ?? (icon && <Icon name={icon} />)}
      {labelPlacement === 'inline' && <Text style={{ color: colors.ink, fontSize: 16, minWidth: 66 }}>{label}</Text>}
      <TextInput {...props} ref={inputRef} accessibilityLabel={label} accessibilityHint={error} autoCapitalize={props.autoCapitalize ?? 'none'}
        secureTextEntry={password && !visible} style={{ flex: 1, minWidth: 0, paddingVertical: 10, color: colors.ink, fontSize: 20, ...inputStyle }} />
      {trailing}
      {password && <Pressable onPress={() => setVisible(v => !v)} accessibilityRole="button" accessibilityLabel={visible ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'} hitSlop={10}><Icon name="eye" /></Pressable>}
    </View><Notice error>{error}</Notice>
  </View>;
}
