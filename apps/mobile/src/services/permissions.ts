import { PermissionsAndroid, Platform, Linking } from 'react-native';
import { ReliveMedia, AccessLevel } from '../../modules/relive-media';

const P = PermissionsAndroid.PERMISSIONS as Record<string, string>;

/** Permissions to request for reading videos, by Android version. */
function videoPermissions(): string[] {
  const sdk = Number(Platform.Version);
  if (sdk >= 34) return [P.READ_MEDIA_VIDEO, P.READ_MEDIA_VISUAL_USER_SELECTED ?? 'android.permission.READ_MEDIA_VISUAL_USER_SELECTED'];
  if (sdk >= 33) return [P.READ_MEDIA_VIDEO];
  return [P.READ_EXTERNAL_STORAGE];
}

export function getAccessLevel(): AccessLevel {
  return ReliveMedia.getAccessLevel();
}

/**
 * Shows the system dialog. On Android 14+ the user can pick "allow all" or
 * "select videos" (partial access); calling this again lets them pick more.
 */
export async function requestVideoAccess(): Promise<AccessLevel> {
  await PermissionsAndroid.requestMultiple(videoPermissions() as any);
  const level = ReliveMedia.getAccessLevel();
  if (level !== 'none' && !ReliveMedia.hasLocationAccess()) {
    // Lets us read where a video was filmed. Optional: scanning works without it.
    try {
      await PermissionsAndroid.request(P.ACCESS_MEDIA_LOCATION as any);
    } catch {
      // ignore
    }
  }
  return level;
}

export function openAppSettings() {
  Linking.openSettings();
}
