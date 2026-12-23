import type { EqPresetId, ReverbPreset, StudioThemePack } from './types';

export interface HeadphoneCurve {
  modelName: string;
  matchTokens: string[];
  tenBandDb: [number, number, number, number, number, number, number, number, number, number];
}

// 10 bands: 31Hz, 62Hz, 125Hz, 250Hz, 500Hz, 1kHz, 2kHz, 4kHz, 8kHz, 16kHz
export const EQ_FREQUENCIES = [31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000] as const;
export const FIVE_BAND_INDICES = [1, 3, 5, 7, 9] as const; // Maps 62Hz, 250Hz, 1kHz, 4kHz, 16kHz onto 10-band curve
export const FIVE_BAND_LABELS = ['60Hz', '230Hz', '910Hz', '3.6kHz', '14kHz'] as const;

export const HEADPHONE_CURVES: HeadphoneCurve[] = [
  {
    modelName: 'Samsung Galaxy Buds3 Pro',
    matchTokens: ['buds3', 'buds 3', 'galaxy buds'],
    tenBandDb: [2.2, 1.5, -0.5, -1.2, 0.2, 1.4, 2.5, 1.2, -1.5, 0.8],
  },
  {
    modelName: 'Sony WH-1000XM5',
    matchTokens: ['wh-1000xm5', 'xm5', 'sony'],
    tenBandDb: [-1.8, -2.5, -3.2, -1.5, 0.6, 2.0, 3.2, 4.1, 2.5, 1.8],
  },
  {
    modelName: 'Apple AirPods Pro 2',
    matchTokens: ['airpods', 'pods pro'],
    tenBandDb: [2.0, 1.4, 0.0, -0.8, 0.4, 1.2, 1.8, 0.5, -0.8, 1.4],
  },
  {
    modelName: 'Nothing Ear / CMF Buds',
    matchTokens: ['nothing ear', 'cmf', 'ear ('],
    tenBandDb: [-1.0, -1.5, -1.8, -0.5, 1.2, 2.2, 2.8, 1.6, -1.0, 1.0],
  },
  {
    modelName: 'OnePlus / Oppo Enco Buds',
    matchTokens: ['oneplus', 'enco', 'nord buds'],
    tenBandDb: [-1.5, -2.0, -1.6, 0.0, 1.5, 2.4, 3.0, 2.0, -0.5, 1.2],
  },
  {
    modelName: 'Bose QuietComfort Ultra',
    matchTokens: ['bose', 'quietcomfort', 'qc '],
    tenBandDb: [-2.0, -2.2, -1.2, 0.4, 1.0, 1.8, 2.4, 3.0, 1.2, 0.8],
  },
  {
    modelName: 'Sennheiser Momentum / HD Series',
    matchTokens: ['sennheiser', 'momentum', 'hd 6'],
    tenBandDb: [3.0, 2.2, 0.5, -0.6, 0.0, 0.8, 1.5, 2.0, 1.2, 1.6],
  },
  {
    modelName: 'JBL Tune / Live Bluetooth',
    matchTokens: ['jbl', 'tune', 'live '],
    tenBandDb: [-2.2, -2.6, -1.8, 0.0, 1.6, 2.6, 2.8, 1.5, -1.2, 0.6],
  },
  {
    modelName: 'Studio Harman Reference (Generic)',
    matchTokens: ['wired', 'usb', 'dac', 'realtek', 'headset', 'bluetooth', 'headphones'],
    tenBandDb: [2.4, 2.0, 0.4, -0.8, 0.0, 1.0, 2.2, 2.6, 1.6, 1.2],
  },
];

export function matchHeadphoneCurve(deviceName?: string | null): HeadphoneCurve | null {
  if (!deviceName) return null;
  const lower = deviceName.toLowerCase();
  return HEADPHONE_CURVES.find((c) => c.matchTokens.some((tok) => lower.includes(tok))) || null;
}

export interface EqPresetDefinition {
  id: Exclude<EqPresetId, 'CUSTOM'>;
  label: string;
  accent: string;
  ink: string;
  bass: number; // 0..100
  reverb: ReverbPreset;
  bands: [number, number, number, number, number, number, number, number, number, number];
}

// Aligned 1:1 with Android EqualizerPreset enum for cloud sync fidelity
export const EQ_PRESETS: EqPresetDefinition[] = [
  {
    id: 'STUDIO',
    label: 'Studio Hifi',
    accent: '#F0674A',
    ink: '#FF8E77',
    bass: 22,
    reverb: 'NONE',
    bands: [2.0, 2.0, 1.0, 0.5, 0.0, 1.0, 2.0, 3.0, 4.0, 4.0],
  },
  {
    id: 'FLAT',
    label: 'Flat',
    accent: '#5C7CF2',
    ink: '#88A2FF',
    bass: 0,
    reverb: 'NONE',
    bands: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
  },
  {
    id: 'BASS_BOOST',
    label: 'Deep Bass',
    accent: '#34C98F',
    ink: '#5FDDAA',
    bass: 68,
    reverb: 'SMALL_ROOM',
    bands: [8.0, 7.5, 6.0, 3.5, 1.0, 0.5, 1.0, 1.5, 2.0, 2.0],
  },
  {
    id: 'VOCAL_CLARITY',
    label: 'Vocal',
    accent: '#2FC2B4',
    ink: '#5CE0D3',
    bass: 15,
    reverb: 'NONE',
    bands: [-2.0, -1.5, 0.0, 1.5, 3.5, 4.5, 5.2, 4.5, 3.0, 2.0],
  },
  {
    id: 'ELECTRONIC',
    label: 'Electronic',
    accent: '#9E7CF4',
    ink: '#BC9FFF',
    bass: 52,
    reverb: 'NONE',
    bands: [6.5, 6.0, 4.2, 1.8, -1.0, 1.5, 4.0, 5.0, 6.2, 6.5],
  },
  {
    id: 'ROCK',
    label: 'Rock',
    accent: '#F2AE3D',
    ink: '#FFC870',
    bass: 40,
    reverb: 'NONE',
    bands: [5.5, 4.8, 3.2, 1.2, -1.5, 0.8, 3.5, 4.8, 5.5, 5.0],
  },
  {
    id: 'LATE_NIGHT',
    label: 'Late Night',
    accent: '#EE6890',
    ink: '#FF8DAE',
    bass: 32,
    reverb: 'MEDIUM_HALL',
    bands: [4.2, 3.8, 2.5, 1.5, 1.0, 1.8, 2.5, 1.2, -1.2, -1.5],
  },
];

export interface AcousticMacro {
  id: 'SLOWED_REVERB' | 'NIGHTCORE';
  label: string;
  accent: string;
  speed: number;
  pitch: number;
  reverb: ReverbPreset;
  bass: number;
  bands: [number, number, number, number, number, number, number, number, number, number];
}

export const ACOUSTIC_MACROS: AcousticMacro[] = [
  {
    id: 'SLOWED_REVERB',
    label: 'Slowed + Reverb',
    accent: '#9E7CF4',
    speed: 0.84,
    pitch: 0.86,
    reverb: 'LARGE_HALL',
    bass: 44,
    bands: [4.5, 4.0, 2.5, 1.5, 1.0, 1.5, 2.0, 1.0, -1.0, -2.0],
  },
  {
    id: 'NIGHTCORE',
    label: 'Nightcore',
    accent: '#F2AE3D',
    speed: 1.22,
    pitch: 1.22,
    reverb: 'NONE',
    bass: 46,
    bands: [5.0, 4.0, 2.5, 0.5, -1.0, 1.0, 3.5, 5.0, 6.5, 7.0],
  },
];

export const STUDIO_THEME_PACKS: {
  id: StudioThemePack;
  label: string;
  hue: number | null;
  sat: string | null;
  accent: string | null;
  ink: string | null;
}[] = [
  { id: 'DYNAMIC_ALBUM', label: 'Off-white', hue: 35, sat: '32%', accent: '#B9835A', ink: '#8E6040' },
  { id: 'MONOCHROME_INK', label: 'Mocha night', hue: 24, sat: '28%', accent: '#B9835A', ink: '#D3A57D' },
  { id: 'ANALOG_GOLD', label: 'Sandstone', hue: 34, sat: '38%', accent: '#A2704A', ink: '#6E4A2F' },
  { id: 'OBSIDIAN_EMERALD', label: 'Sage kiln', hue: 98, sat: '22%', accent: '#6E8B5B', ink: '#536B44' },
  { id: 'CYBER_VIOLET', label: 'Roast mocha', hue: 24, sat: '30%', accent: '#5C4332', ink: '#5C4332' },
];
