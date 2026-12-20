import { requireNativeModule, EventSubscription } from 'expo-modules-core';
import type { Grade } from '../../../src/core/storyboard/styles';

export interface RenderSpec {
  id: string;
  outputPath: string;
  width: number;
  height: number;
  title: string;
  subtitle: string;
  grade: Grade;
  segments: { uri: string; startMs: number; endMs: number }[];
}

export interface RenderResult {
  path: string;
  durationMs: number;
  sizeBytes: number;
}

interface ReliveRendererNative {
  reelsDir(): string;
  renderReel(spec: RenderSpec): Promise<RenderResult>;
  cancelRender(): Promise<void>;
  saveToGallery(path: string, displayName: string): Promise<string>;
  share(contentUri: string, title: string): Promise<void>;
  deleteFile(path: string): Promise<boolean>;
  addListener(event: 'onRenderProgress', cb: (e: { id: string; progress: number }) => void): EventSubscription;
}

export const ReliveRenderer = requireNativeModule<ReliveRendererNative>('ReliveRenderer');
