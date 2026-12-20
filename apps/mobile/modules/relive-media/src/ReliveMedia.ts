import { requireNativeModule } from 'expo-modules-core';

export type AccessLevel = 'full' | 'partial' | 'none';

export interface NativeAlbum {
  id: string;
  name: string;
  count: number;
}

/** One video row as MediaStore reports it. Times are ms since epoch. */
export interface NativeVideo {
  id: string;
  uri: string;
  name: string | null;
  albumId: string | null;
  albumName: string | null;
  takenAt: number | null;
  modifiedAt: number | null;
  durationMs: number | null;
  width: number | null;
  height: number | null;
  rotation: number | null;
  sizeBytes: number | null;
  mime: string | null;
  generation: number | null;
}

export interface StoreState {
  /** Changes when the MediaStore database is rebuilt; generations are only comparable within one version. */
  version: string;
  /** Monotonic change counter (Android 11+), null on older versions. */
  generation: number | null;
  sdk: number;
}

interface ReliveMediaNative {
  getAccessLevel(): AccessLevel;
  hasLocationAccess(): boolean;
  getStoreState(): StoreState;
  listAlbums(): Promise<NativeAlbum[]>;
  listIds(): Promise<string[]>;
  scanVideos(sinceGeneration: number | null): Promise<NativeVideo[]>;
  readLocations(ids: string[]): Promise<Record<string, { lat: number; lng: number }>>;
  getThumbnail(id: string, size: number): Promise<string | null>;
}

export const ReliveMedia = requireNativeModule<ReliveMediaNative>('ReliveMedia');
