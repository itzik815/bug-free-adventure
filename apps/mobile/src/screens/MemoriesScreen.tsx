import { useCallback, useEffect, useMemo, useState } from 'react';
import { Pressable, ScrollView, SectionList, StyleSheet, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { EventRow, getEvents } from '../services/events';
import { AnalysisProgress, onAnalysisProgress } from '../services/analysis';
import { onLibraryChanged } from '../services/pipeline';
import { EventKind } from '../core/events/cluster';
import { KIND_LABEL, eventDateLine, eventTitle } from '../core/events/title';
import { countLabel, formatDuration } from '../core/format/format';
import { Body, Card, H1, Logo } from '../ui/components';
import { Thumb } from '../ui/Thumb';
import { fonts, palette, useTheme } from '../ui/theme';

type Filter = 'all' | EventKind;

const FILTERS: { key: Filter; label: string }[] = [
  { key: 'all', label: 'הכול' },
  { key: 'trip', label: 'טיולים' },
  { key: 'outing', label: 'יציאות' },
  { key: 'day', label: 'ימים' },
  { key: 'moment', label: 'רגעים' },
];

const KIND_COLOR: Record<EventKind, string> = {
  trip: palette.coral,
  outing: palette.teal2,
  day: palette.sun,
  moment: '#8A9A98',
};

export function MemoriesScreen({ onOpen }: { onOpen: (e: EventRow) => void }) {
  const t = useTheme();
  const [events, setEvents] = useState<EventRow[] | null>(null);
  const [filter, setFilter] = useState<Filter>('all');
  const [progress, setProgress] = useState<AnalysisProgress | null>(null);

  const load = useCallback(async () => {
    setEvents(await getEvents({ includeMoments: true }));
  }, []);

  useEffect(() => {
    load();
    return onLibraryChanged(load);
  }, [load]);

  // Refresh covers every few analyzed videos.
  useEffect(
    () =>
      onAnalysisProgress((p) => {
        setProgress(p);
        if (p.done % 10 === 0 || !p.running) load();
      }),
    [load]
  );

  const sections = useMemo(() => {
    if (!events) return [];
    const shown = events.filter((e) => (filter === 'all' ? e.kind !== 'moment' : e.kind === filter));
    const byYear = new Map<number, EventRow[]>();
    for (const e of shown) {
      const y = new Date(e.start_at).getFullYear();
      if (!byYear.has(y)) byYear.set(y, []);
      byYear.get(y)!.push(e);
    }
    return [...byYear.entries()].map(([year, data]) => ({ year, data }));
  }, [events, filter]);

  const counts = useMemo(() => {
    const c: Record<EventKind, number> = { trip: 0, outing: 0, day: 0, moment: 0 };
    events?.forEach((e) => c[e.kind]++);
    return c;
  }, [events]);

  const remaining =
    progress && progress.total > progress.done && progress.secPerVideo
      ? Math.ceil(((progress.total - progress.done) * progress.secPerVideo) / 60)
      : null;

  const header = (
    <View style={{ paddingHorizontal: 16, gap: 14, paddingBottom: 8 }}>
      <View style={s.topbar}>
        <Logo />
        <Text style={{ fontFamily: fonts.medium, color: t.soft, fontSize: 14 }}>הזיכרונות שלך</Text>
      </View>

      <View>
        <H1>{events ? `${countLabel(counts.trip + counts.outing + counts.day, 'אירוע', 'אירועים')}` : '…'}</H1>
        {events && (
          <Body soft>
            {countLabel(counts.trip, 'טיול', 'טיולים')} · {countLabel(counts.outing, 'יציאה', 'יציאות', true)} ·{' '}
            {countLabel(counts.day, 'יום', 'ימים')}
          </Body>
        )}
      </View>

      {progress && progress.total > 0 && progress.done < progress.total && (
        <Card style={{ gap: 8, padding: 16 }}>
          <Body style={{ fontFamily: fonts.bodyBold }}>
            {progress.running ? 'מנתח את הסרטונים שלך' : 'הניתוח ממשיך כשהאפליקציה פתוחה'}
          </Body>
          <View style={[s.bar, { backgroundColor: t.line }]}>
            <View style={[s.fill, { width: `${(progress.done / progress.total) * 100}%` }]} />
          </View>
          <Body soft style={{ fontSize: 14 }}>
            {progress.done.toLocaleString('he-IL')} מתוך {progress.total.toLocaleString('he-IL')}
            {remaining != null && progress.running ? ` · עוד כ-${remaining} דקות` : ''}
          </Body>
        </Card>
      )}

      <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ gap: 8 }}>
        {FILTERS.map((f) => {
          const on = filter === f.key;
          return (
            <Pressable
              key={f.key}
              onPress={() => setFilter(f.key)}
              accessibilityRole="button"
              accessibilityState={{ selected: on }}
              style={[s.chip, { backgroundColor: on ? t.ink : t.card }]}
            >
              <Text style={{ fontFamily: fonts.medium, fontSize: 15, color: on ? t.bg : t.ink }}>{f.label}</Text>
            </Pressable>
          );
        })}
      </ScrollView>
    </View>
  );

  return (
    <SafeAreaView style={{ flex: 1, backgroundColor: t.bg }} edges={['top', 'left', 'right']}>
      <SectionList
        sections={sections}
        keyExtractor={(e) => e.id}
        ListHeaderComponent={header}
        stickySectionHeadersEnabled={false}
        renderSectionHeader={({ section }) => (
          <View style={s.year}>
            <Text style={{ fontFamily: fonts.display, fontSize: 28, color: t.ink }}>{section.year}</Text>
            <Body soft style={{ fontSize: 14 }}>{countLabel(section.data.length, 'אירוע', 'אירועים')}</Body>
          </View>
        )}
        renderItem={({ item }) => <EventCard e={item} onPress={() => onOpen(item)} />}
        ListEmptyComponent={
          events ? (
            <Body soft style={{ textAlign: 'center', padding: 32 }}>
              {filter === 'all' ? 'עוד לא נמצאו אירועים. הם יופיעו אחרי הסריקה.' : 'אין אירועים מהסוג הזה.'}
            </Body>
          ) : undefined
        }
        contentContainerStyle={{ paddingBottom: 24 }}
        initialNumToRender={8}
        windowSize={7}
      />
    </SafeAreaView>
  );
}

function EventCard({ e, onPress }: { e: EventRow; onPress: () => void }) {
  const t = useTheme();
  return (
    <Pressable
      onPress={onPress}
      accessibilityRole="button"
      style={({ pressed }) => [s.card, { backgroundColor: t.card, opacity: pressed ? 0.9 : 1 }]}
    >
      <Thumb id={e.cover_media_id} size={384} style={s.cover} />
      <View style={{ flex: 1, gap: 4, paddingVertical: 4 }}>
        <View style={[s.badge, { backgroundColor: KIND_COLOR[e.kind] }]}>
          <Text style={{ fontFamily: fonts.bold, fontSize: 12, color: e.kind === 'day' ? '#14201F' : '#fff' }}>
            {KIND_LABEL[e.kind]}
          </Text>
        </View>
        <Text style={{ fontFamily: fonts.bold, fontSize: 17, color: t.ink }} numberOfLines={1}>
          {eventTitle(e.kind, e.days)}
        </Text>
        <Body soft style={{ fontSize: 14, lineHeight: 20 }} >{eventDateLine(e.start_at, e.end_at, e.days)}</Body>
        <Body soft style={{ fontSize: 14, lineHeight: 20 }}>
          {countLabel(e.video_count, 'סרטון', 'סרטונים')} · {formatDuration(e.total_ms)}
        </Body>
      </View>
    </Pressable>
  );
}

const s = StyleSheet.create({
  topbar: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', paddingTop: 8 },
  bar: { height: 8, borderRadius: 4, overflow: 'hidden' },
  fill: { height: 8, backgroundColor: palette.coral, borderRadius: 4 },
  chip: { borderRadius: 999, paddingHorizontal: 16, minHeight: 40, justifyContent: 'center' },
  year: { flexDirection: 'row', alignItems: 'baseline', gap: 10, paddingHorizontal: 16, paddingTop: 22, paddingBottom: 10 },
  card: { flexDirection: 'row', gap: 14, marginHorizontal: 16, marginBottom: 10, borderRadius: 20, padding: 10 },
  cover: { width: 96, height: 124, borderRadius: 14 },
  badge: { alignSelf: 'flex-start', borderRadius: 99, paddingHorizontal: 10, paddingVertical: 2 },
});
