import { useEffect, useMemo, useState } from 'react';
import { BackHandler, FlatList, Pressable, StyleSheet, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { EventRow, EventVideo, getEventVideos, setEventHidden } from '../services/events';
import { notifyLibraryChanged } from '../services/pipeline';
import { KIND_LABEL, eventDateLine, eventTitle } from '../core/events/title';
import { formatDuration } from '../core/format/format';
import { Body, Button, Card, H1, H2 } from '../ui/components';
import { Thumb } from '../ui/Thumb';
import { fonts, palette, useTheme } from '../ui/theme';

export function EventScreen({ event, onBack }: { event: EventRow; onBack: () => void }) {
  const t = useTheme();
  const [videos, setVideos] = useState<EventVideo[]>([]);

  useEffect(() => {
    getEventVideos(event.id).then(setVideos);
  }, [event.id]);

  useEffect(() => {
    const sub = BackHandler.addEventListener('hardwareBackPress', () => {
      onBack();
      return true;
    });
    return () => sub.remove();
  }, [onBack]);

  const analyzed = videos.filter((v) => v.analyzed && !v.error);
  const top = useMemo(
    () => new Set([...analyzed].sort((a, b) => (b.interest ?? 0) - (a.interest ?? 0)).slice(0, 3).map((v) => v.id)),
    [analyzed]
  );
  const facesMax = analyzed.reduce((m, v) => Math.max(m, v.faces_max ?? 0), 0);

  async function hide() {
    await setEventHidden(event.id, true);
    notifyLibraryChanged();
    onBack();
  }

  const header = (
    <View style={{ gap: 14, paddingHorizontal: 16, paddingBottom: 12 }}>
      <Pressable onPress={onBack} accessibilityRole="button" accessibilityLabel="חזרה" style={s.back}>
        {/* RTL: "back" points right */}
        <Text style={{ fontFamily: fonts.bold, fontSize: 22, color: t.ink }}>→</Text>
        <Text style={{ fontFamily: fonts.medium, fontSize: 16, color: t.ink }}>הזיכרונות</Text>
      </Pressable>

      <Thumb id={event.cover_media_id} size={720} style={s.hero} />

      <View style={{ gap: 4 }}>
        <Text style={{ fontFamily: fonts.bold, color: palette.coral, fontSize: 15 }}>{KIND_LABEL[event.kind]}</Text>
        <H1 style={{ fontSize: 30, lineHeight: 34 }}>{eventTitle(event.kind, event.days)}</H1>
        <Body soft>{eventDateLine(event.start_at, event.end_at, event.days)}</Body>
      </View>

      <Card style={{ flexDirection: 'row', justifyContent: 'space-between', gap: 8 }}>
        <Stat value={String(event.video_count)} label="סרטונים" />
        <Stat value={formatDuration(event.total_ms)} label="אורך כולל" ltr />
        <Stat value={facesMax ? String(facesMax) : '–'} label="אנשים בפריים" />
        {event.away_km != null && <Stat value={`${Math.round(event.away_km)}`} label='ק"מ מהבית' />}
      </Card>

      <View style={{ gap: 2 }}>
        <H2>הסרטונים באירוע</H2>
        <Body soft style={{ fontSize: 14 }}>
          {analyzed.length < videos.length
            ? `נותחו ${analyzed.length} מתוך ${videos.length}. השאר ינותחו בקרוב.`
            : 'מסומנים: שלושת הרגעים הכי טובים, לפי חדות, תאורה, פנים וחיוכים.'}
        </Body>
      </View>
    </View>
  );

  return (
    <SafeAreaView style={{ flex: 1, backgroundColor: t.bg }} edges={['top', 'left', 'right']}>
      <FlatList
        data={videos}
        keyExtractor={(v) => v.id}
        ListHeaderComponent={header}
        renderItem={({ item }) => <VideoRow v={item} top={top.has(item.id)} />}
        ListFooterComponent={
          <View style={{ padding: 16, paddingBottom: 40 }}>
            <Button label="להסתיר את האירוע הזה" kind="secondary" onPress={hide} />
          </View>
        }
      />
    </SafeAreaView>
  );
}

function Stat({ value, label, ltr }: { value: string; label: string; ltr?: boolean }) {
  const t = useTheme();
  return (
    <View style={{ alignItems: 'center', flex: 1 }}>
      <Text style={{ fontFamily: fonts.display, fontSize: 22, color: t.ink, writingDirection: ltr ? 'ltr' : 'auto' }}>
        {value}
      </Text>
      <Text style={{ fontFamily: fonts.body, fontSize: 13, color: t.soft, textAlign: 'center' }}>{label}</Text>
    </View>
  );
}

function VideoRow({ v, top }: { v: EventVideo; top: boolean }) {
  const t = useTheme();
  const time = v.taken_at
    ? new Date(v.taken_at).toLocaleTimeString('he-IL', { hour: '2-digit', minute: '2-digit', hour12: false })
    : '';
  return (
    <View style={[s.row, { borderBottomColor: t.line }]}>
      <Thumb id={v.id} size={256} style={s.thumb} />
      <View style={{ flex: 1, gap: 4 }}>
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: 8 }}>
          <Text style={{ fontFamily: fonts.bold, fontSize: 16, color: t.ink, writingDirection: 'ltr' }}>{time}</Text>
          <Text style={{ fontFamily: fonts.body, fontSize: 14, color: t.soft, writingDirection: 'ltr' }}>
            {formatDuration(v.duration_ms)}
          </Text>
          {top && (
            <View style={s.star}>
              <Text style={{ fontFamily: fonts.bold, fontSize: 12, color: '#14201F' }}>רגע מוביל</Text>
            </View>
          )}
        </View>
        {v.error ? (
          <Body soft style={{ fontSize: 14 }}>לא ניתן לנתח את הסרטון הזה</Body>
        ) : v.analyzed ? (
          <>
            <Meter label="איכות" value={v.quality ?? 0} />
            <Meter label="עניין" value={v.interest ?? 0} />
            <Body soft style={{ fontSize: 13, lineHeight: 18 }}>
              {[
                !v.faces_max ? 'בלי אנשים בפריים' : v.faces_max === 1 ? 'אדם אחד בפריים' : `${v.faces_max} אנשים בפריים`,
                (v.smile_max ?? 0) > 0.6 ? 'יש חיוכים' : null,
                v.best_ms != null ? `הרגע הכי טוב ב-${formatDuration(v.best_ms)}` : null,
              ]
                .filter(Boolean)
                .join(' · ')}
            </Body>
          </>
        ) : (
          <Body soft style={{ fontSize: 14 }}>ממתין לניתוח</Body>
        )}
      </View>
    </View>
  );
}

function Meter({ label, value }: { label: string; value: number }) {
  const t = useTheme();
  return (
    <View style={{ flexDirection: 'row', alignItems: 'center', gap: 8 }}>
      <Text style={{ fontFamily: fonts.body, fontSize: 13, color: t.soft, width: 40 }}>{label}</Text>
      <View style={{ flex: 1, height: 6, borderRadius: 3, backgroundColor: t.line, overflow: 'hidden' }}>
        <View style={{ width: `${Math.round(value * 100)}%`, height: 6, backgroundColor: palette.coral }} />
      </View>
    </View>
  );
}

const s = StyleSheet.create({
  back: { flexDirection: 'row', alignItems: 'center', gap: 8, minHeight: 44, alignSelf: 'flex-start', paddingTop: 4 },
  hero: { width: '100%', aspectRatio: 4 / 3, borderRadius: 24 },
  row: { flexDirection: 'row', gap: 12, paddingHorizontal: 16, paddingVertical: 10, borderBottomWidth: StyleSheet.hairlineWidth },
  thumb: { width: 72, height: 96, borderRadius: 10 },
  star: { backgroundColor: palette.sun, borderRadius: 99, paddingHorizontal: 8, paddingVertical: 1 },
});
