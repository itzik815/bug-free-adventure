import { useCallback, useEffect, useState } from 'react';
import { FlatList, Pressable, StyleSheet, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { ReelRow, getReels } from '../services/reels';
import { onLibraryChanged } from '../services/pipeline';
import { STYLES } from '../core/storyboard/styles';
import { formatDuration, timeAgo } from '../core/format/format';
import { Body, H1 } from '../ui/components';
import { Thumb } from '../ui/Thumb';
import { fonts, palette, useTheme } from '../ui/theme';

export function ReelsScreen({ onPlay }: { onPlay: (r: ReelRow) => void }) {
  const t = useTheme();
  const [reels, setReels] = useState<ReelRow[]>([]);
  const load = useCallback(() => {
    getReels().then(setReels).catch(() => {});
  }, []);
  useEffect(() => {
    load();
    return onLibraryChanged(load);
  }, [load]);

  return (
    <SafeAreaView style={{ flex: 1, backgroundColor: t.bg }} edges={['top', 'left', 'right']}>
      <FlatList
        data={reels}
        keyExtractor={(r) => r.id}
        numColumns={2}
        columnWrapperStyle={{ gap: 12, paddingHorizontal: 16 }}
        contentContainerStyle={{ gap: 12, paddingBottom: 24 }}
        ListHeaderComponent={
          <View style={{ padding: 16, paddingBottom: 4, gap: 4 }}>
            <H1>רילסים</H1>
            <Body soft>כל מה שיצרתם. נשמר רק בטלפון עד שתבחרו לשתף.</Body>
          </View>
        }
        ListEmptyComponent={
          <View style={{ padding: 16 }}>
            <Body soft>עוד אין רילסים. היכנסו לזיכרון ולחצו על "יצירת ריל".</Body>
          </View>
        }
        renderItem={({ item }) => (
          <Pressable onPress={() => onPlay(item)} accessibilityRole="button" accessibilityLabel={item.title} style={{ flex: 1 / 2, gap: 6 }}>
            <View>
              <Thumb id={item.cover_media_id} size={512} style={s.cover} />
              <View style={s.badge}>
                <Text style={{ fontFamily: fonts.bold, fontSize: 12, color: '#fff', writingDirection: 'ltr' }}>
                  {formatDuration(item.duration_ms)}
                </Text>
              </View>
            </View>
            <Text style={{ fontFamily: fonts.bold, fontSize: 15, color: t.ink }} numberOfLines={1}>{item.title}</Text>
            <Text style={{ fontFamily: fonts.body, fontSize: 13, color: t.soft }} numberOfLines={1}>
              <Text style={{ color: palette.coral }}>{STYLES[item.style].label}</Text> · {timeAgo(item.created_at)}
            </Text>
          </Pressable>
        )}
      />
    </SafeAreaView>
  );
}

const s = StyleSheet.create({
  cover: { width: '100%', aspectRatio: 9 / 16, borderRadius: 18 },
  badge: { position: 'absolute', bottom: 8, start: 8, backgroundColor: 'rgba(0,0,0,0.6)', borderRadius: 99, paddingHorizontal: 8, paddingVertical: 2 },
});
