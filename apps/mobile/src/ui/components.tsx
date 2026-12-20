import { ReactNode } from 'react';
import { Pressable, Text, TextStyle, View, ViewStyle, StyleSheet, ActivityIndicator } from 'react-native';
import { fonts, palette, useTheme } from './theme';

export function Logo({ size = 22, color }: { size?: number; color?: string }) {
  const t = useTheme();
  return (
    <Text style={{ fontFamily: fonts.display, fontSize: size, color: color ?? t.ink, writingDirection: 'ltr' }}>
      RE<Text style={{ color: palette.coral }}>:</Text>LIVE
    </Text>
  );
}

export function H1({ children, style }: { children: ReactNode; style?: TextStyle }) {
  const t = useTheme();
  return <Text style={[{ fontFamily: fonts.display, fontSize: 34, lineHeight: 38, color: t.ink }, style]}>{children}</Text>;
}

export function H2({ children, style }: { children: ReactNode; style?: TextStyle }) {
  const t = useTheme();
  return <Text style={[{ fontFamily: fonts.bold, fontSize: 20, color: t.ink }, style]}>{children}</Text>;
}

export function Body({ children, style, soft }: { children: ReactNode; style?: TextStyle; soft?: boolean }) {
  const t = useTheme();
  return (
    <Text style={[{ fontFamily: fonts.body, fontSize: 16, lineHeight: 24, color: soft ? t.soft : t.ink }, style]}>
      {children}
    </Text>
  );
}

export function Button({
  label,
  onPress,
  kind = 'primary',
  busy,
  style,
  textColor,
}: {
  label: string;
  onPress: () => void;
  kind?: 'primary' | 'secondary';
  busy?: boolean;
  style?: ViewStyle;
  textColor?: string;
}) {
  const t = useTheme();
  const primary = kind === 'primary';
  return (
    <Pressable
      accessibilityRole="button"
      onPress={busy ? undefined : onPress}
      style={({ pressed }) => [
        s.btn,
        {
          backgroundColor: primary ? t.accent : 'transparent',
          borderColor: primary ? t.accent : t.line,
          opacity: pressed ? 0.85 : 1,
        },
        style,
      ]}
    >
      {busy ? (
        <ActivityIndicator color={primary ? t.onAccent : t.ink} />
      ) : (
        <Text style={{ fontFamily: fonts.bold, fontSize: 17, color: textColor ?? (primary ? t.onAccent : t.ink) }}>{label}</Text>
      )}
    </Pressable>
  );
}

export function Card({ children, style }: { children: ReactNode; style?: ViewStyle }) {
  const t = useTheme();
  return <View style={[{ backgroundColor: t.card, borderRadius: 24, padding: 20 }, style]}>{children}</View>;
}

const s = StyleSheet.create({
  btn: {
    minHeight: 52,
    borderRadius: 999,
    borderWidth: 1.5,
    paddingHorizontal: 24,
    alignItems: 'center',
    justifyContent: 'center',
  },
});
