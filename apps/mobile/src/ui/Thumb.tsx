import { useEffect, useState } from 'react';
import { Image, ImageStyle, StyleProp, View, ViewStyle } from 'react-native';
import { ReliveMedia } from '../../modules/relive-media';
import { useTheme } from './theme';

/** Lazily loaded, disk-cached video thumbnail. */
export function useThumbnail(id: string | null | undefined, size = 256): string | null {
  const [uri, setUri] = useState<string | null>(null);
  useEffect(() => {
    if (!id) return;
    let alive = true;
    ReliveMedia.getThumbnail(id, size)
      .then((u) => alive && setUri(u))
      .catch(() => {});
    return () => {
      alive = false;
    };
  }, [id, size]);
  return uri;
}

export function Thumb({
  id,
  size = 256,
  style,
}: {
  id: string | null | undefined;
  size?: number;
  style?: StyleProp<ViewStyle>;
}) {
  const t = useTheme();
  const uri = useThumbnail(id, size);
  return (
    <View style={[{ backgroundColor: t.card, overflow: 'hidden' }, style]}>
      {uri && <Image source={{ uri }} style={{ width: '100%', height: '100%' } as ImageStyle} resizeMode="cover" />}
    </View>
  );
}
