import { useState } from 'react';
import { ScrollView, View, StyleSheet } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import type { AccessLevel } from '../../modules/relive-media';
import { requestVideoAccess, openAppSettings } from '../services/permissions';
import { Logo, H1, Body, Button } from '../ui/components';
import { palette, fonts } from '../ui/theme';

const POINTS = [
  { title: 'הכול נשאר בטלפון', text: 'הסרטונים לא עולים לשום שרת. הניתוח והעריכה קורים על המכשיר.' },
  { title: 'רק קריאה', text: 'האפליקציה לא משנה, לא מזיזה ולא מוחקת אף סרטון מקורי.' },
  { title: 'השליטה אצלך', text: 'אפשר לבחור אילו אלבומים נסרקים, ולהסתיר סרטונים שלא רוצים לראות.' },
];

export function WelcomeScreen({ onAccessChanged }: { onAccessChanged: (a: AccessLevel) => void }) {
  const [busy, setBusy] = useState(false);
  const [denied, setDenied] = useState(false);

  async function ask() {
    setBusy(true);
    try {
      const level = await requestVideoAccess();
      if (level === 'none') setDenied(true);
      onAccessChanged(level);
    } finally {
      setBusy(false);
    }
  }

  return (
    <View style={{ flex: 1, backgroundColor: palette.coral }}>
      <SafeAreaView style={{ flex: 1 }}>
        <ScrollView contentContainerStyle={s.wrap}>
          <Logo size={26} color="#fff" />
          <View style={{ marginTop: 48 }}>
            <H1 style={{ color: '#fff', fontSize: 40, lineHeight: 44 }}>הזיכרונות שלך כבר מחכים בגלריה.</H1>
            <Body style={{ color: '#fff', marginTop: 14, fontSize: 18, lineHeight: 27 }}>
              כדי להפוך את הסרטונים שלך לרילסים, צריך קודם גישה אליהם.
            </Body>
          </View>

          <View style={s.points}>
            {POINTS.map((p) => (
              <View key={p.title} style={s.point}>
                <View style={s.dot} />
                <View style={{ flex: 1 }}>
                  <Body style={{ color: '#fff', fontFamily: fonts.bodyBold }}>{p.title}</Body>
                  <Body style={{ color: '#fff', opacity: 0.92, fontSize: 15, lineHeight: 22 }}>{p.text}</Body>
                </View>
              </View>
            ))}
          </View>

          <View style={{ marginTop: 'auto', gap: 12 }}>
            {denied ? (
              <>
                <Body style={{ color: '#fff' }}>
                  הגישה נדחתה. אפשר לאשר אותה בהגדרות: הרשאות ← תמונות וסרטונים.
                </Body>
                <Button label="פתיחת ההגדרות" onPress={openAppSettings} style={s.light} />
                <Button label="לנסות שוב" onPress={ask} kind="secondary" textColor="#fff" style={{ borderColor: '#fff' }} />
              </>
            ) : (
              <Button label="לאפשר גישה לסרטונים" onPress={ask} busy={busy} style={s.light} />
            )}
          </View>
        </ScrollView>
      </SafeAreaView>
    </View>
  );
}

const s = StyleSheet.create({
  wrap: { flexGrow: 1, padding: 24, paddingBottom: 32 },
  points: { marginTop: 36, gap: 18, marginBottom: 36 },
  point: { flexDirection: 'row', gap: 14, alignItems: 'flex-start' },
  dot: { width: 12, height: 12, borderRadius: 6, backgroundColor: palette.sun, marginTop: 7 },
  light: { backgroundColor: palette.teal, borderColor: palette.teal },
});
