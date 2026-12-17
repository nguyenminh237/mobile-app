import { useEffect, useRef, useState, type ComponentProps, type ComponentRef } from 'react';
import { Keyboard, Platform, Pressable, Text, View, type TextInput } from 'react-native';
import { amountInputLimitError, editAmountInput, formatAmountInput, maxAmountInputDigits } from './amount-edit';
import { FormField } from './FormField';
import { colors } from './ui';

type Selection = { start: number; end: number };

export function useMoneyInputError(value: string) {
  const [rejectedEdit, setInputError] = useState('');
  return { inputError: rejectedEdit || (value.length > maxAmountInputDigits ? amountInputLimitError : ''), setInputError };
}

type Props = Omit<ComponentProps<typeof FormField>, 'value' | 'onChangeText' | 'autoFocus' | 'onFocus' | 'onBlur' | 'trailing'> & {
  value: string;
  focusOnOpen?: boolean;
  onChangeText: (value: string) => void;
  onFocusChange?: (focused: boolean) => void;
  amountInput: ReturnType<typeof useMoneyInputError>;
};

export function FinanceMoneyField({ value, focusOnOpen, onChangeText, onFocusChange, amountInput, error, placeholder = '0', ...props }: Props) {
  const input = useRef<ComponentRef<typeof TextInput>>(null);
  const focusedOnce = useRef(false);
  const displayed = formatAmountInput(value);
  const selection = useRef<Selection>({ start: displayed.length, end: displayed.length });
  const [correction, setCorrection] = useState<Selection>();
  const [focused, setFocused] = useState(false);

  useEffect(() => {
    if (!focusOnOpen || props.editable === false || focusedOnce.current) return;
    focusedOnce.current = true;
    input.current?.focus();
  }, [focusOnOpen, props.editable]);

  useEffect(() => {
    if (!correction) return;
    // Apply the formatted text and caret in one update, then return selection control to the input.
    const frame = requestAnimationFrame(() => setCorrection(undefined));
    return () => cancelAnimationFrame(frame);
  }, [correction]);

  return <FormField {...props} inputRef={input} value={displayed} placeholder={placeholder} keyboardType="number-pad"
    error={amountInput.inputError || error}
    autoCorrect={false} returnKeyType="done" submitBehavior="blurAndSubmit" selection={correction}
    trailing={<View style={{ flexDirection: 'row', alignItems: 'center', gap: 8 }}>
      <Text accessible={false} style={{ color: colors.muted, fontSize: 18 }}>đ</Text>
      {focused && !onFocusChange && <Pressable accessibilityRole="button" onPress={Keyboard.dismiss}
        style={{ justifyContent: 'center', minHeight: 44, paddingHorizontal: 4 }}>
        <Text style={{ color: colors.primary, fontSize: 16, fontWeight: '700' }}>Xong</Text>
      </Pressable>}
    </View>}
    onFocus={() => {
      focusedOnce.current = true;
      setFocused(true);
      onFocusChange?.(true);
    }}
    onBlur={() => {
      setFocused(false);
      onFocusChange?.(false);
    }}
    onSelectionChange={event => {
      const next = event.nativeEvent.selection;
      if (!correction || (next.start === correction.start && next.end === correction.end)) selection.current = next;
    }}
    onChange={event => {
      const { text, selection: nativeSelection } = event.nativeEvent;
      const cursor = Platform.OS === 'web'
        ? (event.target as unknown as HTMLInputElement).selectionStart ?? undefined
        : nativeSelection?.start;
      const result = editAmountInput(displayed, text, selection.current, cursor);
      if (result.error !== undefined) {
        setCorrection({ ...selection.current });
        amountInput.setInputError(result.error);
        return;
      }
      const position = { start: result.position, end: result.position };
      selection.current = position;
      setCorrection(formatAmountInput(result.value) === text ? undefined : position);
      amountInput.setInputError('');
      onChangeText(result.value);
    }} />;
}
