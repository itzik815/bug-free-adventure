import { memo, useCallback, useEffect, useState } from 'react';
import {
  FlatList,
  Image,
  Pressable,
  RefreshControl,
  StyleSheet,
  Switch,
  Text,
  View,
  useWindowDimensions,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { ReliveMedia, AccessLevel } from '../../modules/relive-media';
import {
  AlbumRow,
  LibraryStats,
  MediaRow,
  getAlbums,
  getRecentMedia,
  getStats,
  setAlbumSelected,
  setExcluded,
} from '../services/library';
import { refreshAll, onLibraryChanged, notifyLibraryChanged } from '../services/pipeline';
import { rebuildEvents } from '../services/events';
import { requestVideoAccess } from '../services/permissions';
import { countLabel, formatBytes, formatDate, formatDuration, formatTotalDuration, timeAgo } from '../core/format/format';
import { Body, Button, Card, H1, H2, Logo } from '../ui/components';
import { fonts, palette, useTheme } from '../ui/theme';

const COLS = 3;
const GAP = 4;

export function LibraryScreen({
  access,
  onAccessChanged,
}: {
  access: AccessLevel;
  onAccessChanged: (a: AccessLevel) => void;
}) {
  const t = useTheme();
  const { width } = useWindowDimensions();
  const [stats, setStats] = useState<LibraryStats | null>(null);
  const [albums, setAlbums] = useState<AlbumRow[]>([]);
  const [media, setMedia] = useState<MediaRow[]>([]);
  const [scanning, setScanning] = useState(false);
  const [status, setStatus] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [showAlbums, setShowAlbums] = useState(false);

  const reload = useCallback(async () => {
    const [s, a, m] = await Promise.all([getStats(), getAlbums(), getRecentMedia(300)]);
    setStats(s);
    setAlbums(a);
    setMedia(m);
  }, []);

  const scan = useCallback(
    async (forceFull = false) => {
      setScanning(true);
      setError(null);
      try {
        const r = await refreshAll({ forceFull });
        const changes = r.inserted + r.updated + r.deleted;
        setStatus(
          changes === 0
            ? `הכול מעודכן · ${(r.ms / 1000).toFixed(1)} שניות`
            : `${r.inserted} חדשים, ${r.deleted} הוסרו · ${(r.ms / 1000).toFixed(1)} שניות`
        );
        await reload();
      } catch (e) {
        setError(String(e));
      } finally {
        setScanning(false);
      }
    },
    [reload]
  );

  useEffect(() => {
    reload().then(() => scan());
  }, [reload, scan, access]);

  // Locations and analysis finish after the scan; refresh when they report changes.
  useEffect(() => onLibraryChanged(() => reload()), [reload]);

  async function toggleAlbum(a: AlbumRow) {
    await setAlbumSelected(a.id, !a.selected);
    if (!a.selected) await scan(true);
    else {
      await rebuildEvents();
      notifyLibraryChanged();
      await reload();
    }
  }

  async function toggleExcluded(m: MediaRow) {
    await setExcluded(m.id, !m.excluded);
    await rebuildEvents();
    notifyLibraryChanged();
    await reload();
  }

  async function askMore() {
    onAccessChanged(await requestVideoAccess());
  }

  const tile = Math.floor((width - 32 - GAP * (COLS - 1)) / COLS);
  const selectedCount = albums.filter((a) => a.selected).length;

  const header = (
    <View style={{ paddingHorizontal: 16, gap: 16, paddingBottom: 16 }}>
      <View style={s.topbar}>
        <Logo />
        <Text style={{ fontFamily: fonts.medium, color: t.soft, fontSize: 14 }}>הספרייה שלך</Text>
      </View>

      {access === 'partial' && (
        <Card style={{ backgroundColor: palette.sun, gap: 10 }}>
          <Body style={{ color: '#14201F', fontFamily: fonts.bodyBold }}>יש גישה רק לחלק מהסרטונים</Body>
          <Body style={{ color: '#14201F', fontSize: 15 }}>
            כדי שהרילסים היומיים יעבדו, האפליקציה צריכה לראות את כל הסרטונים. הם עדיין לא יוצאים מהטלפון.
          </Body>
          <Button label="לאפשר גישה לכל הסרטונים" onPress={askMore} style={{ backgroundColor: palette.teal, borderColor: palette.teal }} />
        </Card>
      )}

      <Card style={{ backgroundColor: palette.teal, gap: 6 }}>
        <Text style={{ fontFamily: fonts.medium, color: '#CFE2E0', fontSize: 15 }}>בגלריה שלך</Text>
        <H1 style={{ color: '#fff', fontSize: 44, lineHeight: 50 }}>
          {stats ? countLabel(stats.videos, 'סרטון', 'סרטונים') : '…'}
        </H1>
        {stats && stats.videos > 0 && (
          <View style={{ gap: 2, marginTop: 4 }}>
            <Body style={{ color: '#fff' }}>
              {formatTotalDuration(stats.totalMs)} של וידאו · {formatBytes(stats.totalBytes)}
            </Body>
            <Body style={{ color: '#CFE2E0', fontSize: 15 }}>
              מ-{formatDate(stats.oldest)} עד {formatDate(stats.newest)}
            </Body>
            {ReliveMedia.hasLocationAccess() && (
              <Body style={{ color: '#CFE2E0', fontSize: 15 }}>
                {countLabel(stats.withLocation, 'סרטון', 'סרטונים')} עם מיקום
              </Body>
            )}
          </View>
        )}
        <View style={s.scanRow}>
          <Text style={{ fontFamily: fonts.body, color: '#CFE2E0', fontSize: 14, flex: 1 }}>
            {scanning
              ? 'סורק…'
              : status ?? (stats?.lastScan ? `נסרק ${timeAgo(stats.lastScan.finishedAt)}` : '')}
          </Text>
          <Pressable
            onPress={() => scan()}
            disabled={scanning}
            style={({ pressed }) => [s.scanBtn, { opacity: scanning ? 0.5 : pressed ? 0.8 : 1 }]}
            accessibilityRole="button"
          >
            <Text style={{ fontFamily: fonts.bold, color: palette.teal, fontSize: 15 }}>לסרוק עכשיו</Text>
          </Pressable>
        </View>
      </Card>

      {error && (
        <Card style={{ borderWidth: 1, borderColor: palette.coral }}>
          <Body style={{ fontFamily: fonts.bodyBold }}>הסריקה נכשלה</Body>
          <Body soft style={{ fontSize: 14 }}>{error}</Body>
        </Card>
      )}

      <Card style={{ gap: 4, padding: 0 }}>
        <Pressable onPress={() => setShowAlbums((v) => !v)} style={s.albumHead} accessibilityRole="button">
          <View style={{ flex: 1 }}>
            <H2 style={{ fontSize: 18 }}>אלבומים לסריקה</H2>
            <Body soft style={{ fontSize: 14 }}>
              {selectedCount} מתוך {albums.length} פעילים
            </Body>
          </View>
          <Text style={{ fontFamily: fonts.bold, color: t.accent, fontSize: 15 }}>
            {showAlbums ? 'סגירה' : 'עריכה'}
          </Text>
        </Pressable>
        {showAlbums &&
          albums.map((a) => (
            <View key={a.id} style={[s.albumRow, { borderTopColor: t.line }]}>
              <View style={{ flex: 1 }}>
                <Body>{a.name || 'ללא שם'}</Body>
                <Body soft style={{ fontSize: 14 }}>{countLabel(a.count, 'סרטון', 'סרטונים')}</Body>
              </View>
              <Switch
                value={!!a.selected}
                onValueChange={() => toggleAlbum(a)}
                trackColor={{ true: palette.coral, false: t.line }}
                thumbColor="#fff"
              />
            </View>
          ))}
      </Card>

      {media.length > 0 && (
        <View style={{ gap: 2, marginTop: 4 }}>
          <H2>הסרטונים האחרונים</H2>
          <Body soft style={{ fontSize: 14 }}>לחיצה ארוכה מסתירה סרטון מהרילסים</Body>
        </View>
      )}
    </View>
  );

  const empty =
    stats && stats.videos === 0 && !scanning ? (
      <View style={{ padding: 32, alignItems: 'center' }}>
        <Body soft style={{ textAlign: 'center' }}>
          לא נמצאו סרטונים באלבומים שנבחרו.
        </Body>
      </View>
    ) : undefined;

  return (
    <SafeAreaView style={{ flex: 1, backgroundColor: t.bg }} edges={['top', 'left', 'right']}>
      <FlatList
        data={media}
        keyExtractor={(m) => m.id}
        numColumns={COLS}
        ListHeaderComponent={header}
        ListEmptyComponent={empty}
        columnWrapperStyle={{ gap: GAP, paddingHorizontal: 16 }}
        contentContainerStyle={{ gap: GAP, paddingBottom: 40 }}
        renderItem={({ item }) => <Tile item={item} size={tile} onLongPress={() => toggleExcluded(item)} />}
        initialNumToRender={18}
        windowSize={7}
        removeClippedSubviews
        refreshControl={<RefreshControl refreshing={false} onRefresh={() => scan()} colors={[palette.coral]} />}
      />
    </SafeAreaView>
  );
}

const Tile = memo(function Tile({ item, size, onLongPress }: { item: MediaRow; size: number; onLongPress: () => void }) {
  const t = useTheme();
  const [uri, setUri] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    ReliveMedia.getThumbnail(item.id, 256)
      .then((u) => alive && setUri(u))
      .catch(() => {});
    return () => {
      alive = false;
    };
  }, [item.id]);

  return (
    <Pressable
      onLongPress={onLongPress}
      accessibilityLabel={`${item.name ?? 'סרטון'}, ${formatDuration(item.duration_ms)}`}
      style={{ width: size, height: size * 1.3, borderRadius: 12, overflow: 'hidden', backgroundColor: t.card }}
    >
      {uri && <Image source={{ uri }} style={StyleSheet.absoluteFill} resizeMode="cover" />}
      {item.excluded ? (
        <View style={[StyleSheet.absoluteFill, s.excluded]}>
          <Text style={{ fontFamily: fonts.bold, color: '#fff', fontSize: 13 }}>מוסתר</Text>
        </View>
      ) : null}
      <View style={s.dur}>
        <Text style={{ fontFamily: fonts.medium, color: '#fff', fontSize: 12, writingDirection: 'ltr' }}>
          {formatDuration(item.duration_ms)}
        </Text>
      </View>
    </Pressable>
  );
});

const s = StyleSheet.create({
  topbar: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', paddingTop: 8 },
  scanRow: { flexDirection: 'row', alignItems: 'center', gap: 12, marginTop: 14 },
  scanBtn: { backgroundColor: palette.sun, borderRadius: 999, paddingHorizontal: 18, minHeight: 44, justifyContent: 'center' },
  albumHead: { flexDirection: 'row', alignItems: 'center', padding: 20, gap: 12 },
  albumRow: { flexDirection: 'row', alignItems: 'center', paddingHorizontal: 20, paddingVertical: 12, borderTopWidth: 1, gap: 12 },
  dur: { position: 'absolute', bottom: 6, end: 6, backgroundColor: 'rgba(0,0,0,0.5)', borderRadius: 99, paddingHorizontal: 7, paddingVertical: 1 },
  excluded: { backgroundColor: 'rgba(0,0,0,0.6)', alignItems: 'center', justifyContent: 'center' },
});
