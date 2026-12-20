import { requireNativeModule } from 'expo-modules-core';
import type { FrameSample } from '../../../src/core/analysis/score';

export interface AnalyzeResult {
  durationMs: number;
  samples: FrameSample[];
}

interface ReliveAnalyzerNative {
  analyzeVideo(id: string, samples: number): Promise<AnalyzeResult>;
}

export const ReliveAnalyzer = requireNativeModule<ReliveAnalyzerNative>('ReliveAnalyzer');
