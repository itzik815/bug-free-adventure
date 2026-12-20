import { useCallback, useEffect, useState } from 'react';
import { AppState, Pressable, StyleSheet, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import type { AccessLevel } from '../../modules/relive-media';
import type { EventRow } from '../services/events';
import { pauseWork, refreshAll } from '../services/pipeline';
import { MemoriesScreen } from './MemoriesScreen';
import { LibraryScreen } from './LibraryScreen';
import { EventScreen } from './EventScreen';
import { ReelsScreen } from './ReelsScreen';
import { ReelPlayer } from './ReelPlayer';
import type { ReelRow } from '../services/reels';
import { fonts, palette, useTheme } from '../ui/theme';

type Tab = 'memories' | 'reels' | 'library';

export function MainScreen({
  access,
  onAccessChanged,
}: {
  access: AccessLevel;
  onAccessChanged: (a: AccessLevel) => void;
}) {
  const t = useTheme();
  const insets = useSafeAreaInsets();
  const [tab, setTab] = useState<Tab>('memories');
  const [open, setOpen] = useState<EventRow | null>(null);
  const [playing, setPlaying] = useState<ReelRow | null>(null);

  // Scan + analyze while the app is open; pause heavy work in the background.
  useEffect(() => {
    refreshAll().catch(() => {});
    const sub = AppState.addEventListener('change', (st) => {
      if (st === 'active') refreshAll().catch(() => {});
      else pauseWork();
    });
    return () => sub.remove();
  }, [access]);

  const close = useCallback(() => setOpen(null), []);
  const closePlayer = useCallback(() => setPlaying(null), []);

  return (
    <View style={{ flex: 1, backgroundColor: t.bg }}>
      <View style={{ flex: 1, display: tab === 'memories' && !open ? 'flex' : 'none' }}>
        <MemoriesScreen onOpen={setOpen} />
      </View>
      <View style={{ flex: 1, display: tab === 'reels' && !open ? 'flex' : 'none' }}>
        <ReelsScreen onPlay={setPlaying} />
      </View>
      <View style={{ flex: 1, display: tab === 'library' && !open ? 'flex' : 'none' }}>
        <LibraryScreen access={access} onAccessChanged={onAccessChanged} />
      </View>
      {open && <EventScreen event={open} onBack={close} onPlay={setPlaying} />}

      {!open && (
        <View style={[s.tabs, { backgroundColor: t.bg, borderTopColor: t.line, paddingBottom: Math.max(insets.bottom, 8) }]}>
          {(
            [
              { key: 'memories', label: 'זיכרונות' },
              { key: 'reels', label: 'רילסים' },
              { key: 'library', label: 'ספרייה' },
            ] as const
          ).map((x) => {
            const on = tab === x.key;
            return (
              <Pressable
                key={x.key}
                onPress={() => setTab(x.key)}
                accessibilityRole="tab"
                accessibilityState={{ selected: on }}
                style={s.tab}
              >
                <View style={[s.dot, { backgroundColor: on ? palette.coral : 'transparent' }]} />
                <Text style={{ fontFamily: on ? fonts.bold : fonts.medium, fontSize: 15, color: on ? t.ink : t.soft }}>
                  {x.label}
                </Text>
              </Pressable>
            );
          })}
        </View>
      )}
      {playing && <ReelPlayer key={playing.id} reel={playing} onClose={closePlayer} />}
    </View>
  );
}

const s = StyleSheet.create({
  tabs: { flexDirection: 'row', borderTopWidth: StyleSheet.hairlineWidth, paddingTop: 6 },
  tab: { flex: 1, alignItems: 'center', justifyContent: 'center', minHeight: 48, gap: 4 },
  dot: { width: 6, height: 6, borderRadius: 3 },
});
