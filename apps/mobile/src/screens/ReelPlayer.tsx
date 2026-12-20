import { useEffect, useState } from 'react';
import { Alert, BackHandler, Pressable, StyleSheet, Text, View } from 'react-native';
import { useVideoPlayer, VideoView } from 'expo-video';
import { SafeAreaView } from 'react-native-safe-area-context';
import { ReelRow, deleteReel, saveReel, shareReel } from '../services/reels';
import { STYLES } from '../core/storyboard/styles';
import { formatBytes, formatDuration } from '../core/format/format';
import { fonts, palette } from '../ui/theme';

/** Full-screen vertical player for a finished reel. */
export function ReelPlayer({ reel, onClose }: { reel: ReelRow; onClose: () => void }) {
  const [busy, setBusy] = useState<null | 'save' | 'share' | 'delete'>(null);
  const [saved, setSaved] = useState(!!reel.gallery_uri);
  const player = useVideoPlayer(reel.file_path ? 'file://' + reel.file_path : null, (p) => {
    p.loop = true;
    p.play();
  });

  useEffect(() => {
    const sub = BackHandler.addEventListener('hardwareBackPress', () => {
      onClose();
      return true;
    });
    return () => sub.remove();
  }, [onClose]);

  async function run(kind: 'save' | 'share', fn: () => Promise<unknown>) {
    setBusy(kind);
    try {
      await fn();
      setSaved(true);
    } catch (e) {
      Alert.alert('משהו השתבש', String((e as Error)?.message ?? e));
    } finally {
      setBusy(null);
    }
  }

  function confirmDelete() {
    Alert.alert('למחוק את הריל?', 'הסרטונים המקוריים לא נמחקים. עותק ששמרתם בגלריה יישאר שם.', [
      { text: 'ביטול', style: 'cancel' },
      {
        text: 'מחיקה',
        style: 'destructive',
        onPress: async () => {
          setBusy('delete');
          player.pause();
          await deleteReel(reel.id).catch(() => {});
          onClose();
        },
      },
    ]);
  }

  return (
    <View style={[StyleSheet.absoluteFill, { backgroundColor: '#000' }]}>
      <VideoView player={player} style={StyleSheet.absoluteFill} contentFit="contain" nativeControls={false} />
      <SafeAreaView style={{ flex: 1, justifyContent: 'space-between' }}>
        <View style={s.top}>
          <Pressable onPress={onClose} accessibilityRole="button" accessibilityLabel="סגירה" style={s.round}>
            {/* RTL: back points right */}
            <Text style={s.icon}>→</Text>
          </Pressable>
          <View style={{ flex: 1 }}>
            <Text style={s.title} numberOfLines={1}>{reel.title}</Text>
            <Text style={s.meta} numberOfLines={1}>
              {STYLES[reel.style].label} · <Text style={{ writingDirection: 'ltr' }}>{formatDuration(reel.duration_ms)}</Text>
              {reel.size_bytes ? ` · ${formatBytes(reel.size_bytes)}` : ''}
            </Text>
          </View>
        </View>
        <View style={s.actions}>
          <Action label={saved ? 'בגלריה ✓' : 'שמירה לגלריה'} busy={busy === 'save'} onPress={() => run('save', () => saveReel(reel.id))} />
          <Action label="שיתוף" primary busy={busy === 'share'} onPress={() => run('share', () => shareReel(reel.id))} />
          <Action label="מחיקה" busy={busy === 'delete'} onPress={confirmDelete} />
        </View>
      </SafeAreaView>
    </View>
  );
}

function Action({ label, onPress, primary, busy }: { label: string; onPress: () => void; primary?: boolean; busy?: boolean }) {
  return (
    <Pressable
      onPress={busy ? undefined : onPress}
      accessibilityRole="button"
      style={({ pressed }) => [
        s.action,
        { backgroundColor: primary ? palette.coral : 'rgba(0,0,0,0.55)', opacity: pressed || busy ? 0.7 : 1 },
      ]}
    >
      <Text style={{ fontFamily: fonts.bold, fontSize: 15, color: '#fff' }}>{busy ? '…' : label}</Text>
    </Pressable>
  );
}

const s = StyleSheet.create({
  top: { flexDirection: 'row', alignItems: 'center', gap: 12, padding: 16 },
  round: { width: 44, height: 44, borderRadius: 22, backgroundColor: 'rgba(0,0,0,0.5)', alignItems: 'center', justifyContent: 'center' },
  icon: { fontFamily: fonts.bold, fontSize: 22, color: '#fff' },
  title: { fontFamily: fonts.bold, fontSize: 18, color: '#fff', textShadowColor: '#000', textShadowRadius: 6 },
  meta: { fontFamily: fonts.body, fontSize: 13, color: '#eee', textShadowColor: '#000', textShadowRadius: 6 },
  actions: { flexDirection: 'row', gap: 10, padding: 16, paddingBottom: 24 },
  action: { flex: 1, minHeight: 48, borderRadius: 999, alignItems: 'center', justifyContent: 'center' },
});
