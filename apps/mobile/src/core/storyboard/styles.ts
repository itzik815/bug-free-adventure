export type ReelStyle = 'cinematic' | 'dynamic' | 'emotional' | 'fun' | 'documentary';

export interface Grade {
  /** -100..100 (HSL saturation adjustment). */
  saturation: number;
  /** -1..1 */
  contrast: number;
  /** RGB channel multipliers for a gentle warm/cool tint. */
  red: number;
  green: number;
  blue: number;
}

export interface StyleSpec {
  label: string;
  description: string;
  /** Target reel length. */
  targetMs: number;
  /** Typical segment length. */
  segmentMs: number;
  /** Segments shorter than this are not used. */
  minSegmentMs: number;
  /** At most this many segments from a single video. */
  maxPerVideo: number;
  grade: Grade;
}

/** Deliberately subtle grades: "professional, not overdone". */
export const STYLES: Record<ReelStyle, StyleSpec> = {
  cinematic: {
    label: 'קולנועי',
    description: 'קטעים ארוכים, צבעים חמים ורכים',
    targetMs: 30_000,
    segmentMs: 3_200,
    minSegmentMs: 1_800,
    maxPerVideo: 2,
    grade: { saturation: -8, contrast: 0.12, red: 1.04, green: 1.0, blue: 0.95 },
  },
  dynamic: {
    label: 'דינמי',
    description: 'חיתוכים מהירים ואנרגיה',
    targetMs: 20_000,
    segmentMs: 1_200,
    minSegmentMs: 700,
    maxPerVideo: 3,
    grade: { saturation: 12, contrast: 0.15, red: 1.0, green: 1.0, blue: 1.0 },
  },
  emotional: {
    label: 'רגשי',
    description: 'איטי ועדין, עם הרבה אנשים',
    targetMs: 35_000,
    segmentMs: 3_800,
    minSegmentMs: 2_000,
    maxPerVideo: 2,
    grade: { saturation: -15, contrast: 0.05, red: 1.05, green: 1.0, blue: 0.94 },
  },
  fun: {
    label: 'קליל',
    description: 'קופצני, עם חיוכים ותנועה',
    targetMs: 20_000,
    segmentMs: 1_600,
    minSegmentMs: 800,
    maxPerVideo: 3,
    grade: { saturation: 18, contrast: 0.08, red: 1.0, green: 1.0, blue: 1.0 },
  },
  documentary: {
    label: 'תיעודי',
    description: 'כל האירוע לפי הסדר',
    targetMs: 45_000,
    segmentMs: 3_000,
    minSegmentMs: 1_500,
    maxPerVideo: 1,
    grade: { saturation: 0, contrast: 0.05, red: 1.0, green: 1.0, blue: 1.0 },
  },
};

export const STYLE_ORDER: ReelStyle[] = ['cinematic', 'dynamic', 'emotional', 'fun', 'documentary'];
