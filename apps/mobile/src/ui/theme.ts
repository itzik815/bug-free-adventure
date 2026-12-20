import { useColorScheme } from 'react-native';

export const palette = {
  coral: '#FF5A3C',
  coralSoft: '#FF7A5C',
  teal: '#0F3D3E',
  teal2: '#16595A',
  sun: '#FFD23F',
};

export interface Theme {
  dark: boolean;
  bg: string;
  card: string;
  ink: string;
  soft: string;
  line: string;
  accent: string;
  onAccent: string;
}

const light: Theme = {
  dark: false,
  bg: '#FFFFFF',
  card: '#F4F7F6',
  ink: '#14201F',
  soft: '#4B5B5A',
  line: '#DFE7E5',
  accent: palette.coral,
  onAccent: '#FFFFFF',
};

const dark: Theme = {
  dark: true,
  bg: '#0E1414',
  card: '#162020',
  ink: '#EEF3F2',
  soft: '#A9B8B6',
  line: '#243332',
  accent: palette.coral,
  onAccent: '#FFFFFF',
};

export function useTheme(): Theme {
  return useColorScheme() === 'dark' ? dark : light;
}

export const fonts = {
  display: 'Rubik_800ExtraBold',
  bold: 'Rubik_700Bold',
  medium: 'Rubik_500Medium',
  body: 'Heebo_400Regular',
  bodyBold: 'Heebo_700Bold',
};
