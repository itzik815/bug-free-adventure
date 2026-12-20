import { useCallback, useEffect, useState } from 'react';
import { AppState, View, ActivityIndicator } from 'react-native';
import { StatusBar } from 'expo-status-bar';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { useFonts } from 'expo-font';
import { Rubik_500Medium } from '@expo-google-fonts/rubik/500Medium';
import { Rubik_700Bold } from '@expo-google-fonts/rubik/700Bold';
import { Rubik_800ExtraBold } from '@expo-google-fonts/rubik/800ExtraBold';
import { Heebo_400Regular } from '@expo-google-fonts/heebo/400Regular';
import { Heebo_700Bold } from '@expo-google-fonts/heebo/700Bold';
import type { AccessLevel } from './modules/relive-media';
import { getAccessLevel } from './src/services/permissions';
import { WelcomeScreen } from './src/screens/WelcomeScreen';
import { LibraryScreen } from './src/screens/LibraryScreen';
import { useTheme } from './src/ui/theme';

export default function App() {
  const theme = useTheme();
  const [fontsLoaded] = useFonts({
    Rubik_500Medium,
    Rubik_700Bold,
    Rubik_800ExtraBold,
    Heebo_400Regular,
    Heebo_700Bold,
  });
  const [access, setAccess] = useState<AccessLevel>(() => getAccessLevel());

  const refreshAccess = useCallback(() => setAccess(getAccessLevel()), []);

  // The user may change permissions in system settings while the app is in the background.
  useEffect(() => {
    const sub = AppState.addEventListener('change', (s) => s === 'active' && refreshAccess());
    return () => sub.remove();
  }, [refreshAccess]);

  return (
    <SafeAreaProvider>
      <StatusBar style={theme.dark ? 'light' : 'dark'} />
      {!fontsLoaded ? (
        <View style={{ flex: 1, backgroundColor: theme.bg, justifyContent: 'center' }}>
          <ActivityIndicator color={theme.accent} />
        </View>
      ) : access === 'none' ? (
        <WelcomeScreen onAccessChanged={setAccess} />
      ) : (
        <LibraryScreen access={access} onAccessChanged={setAccess} />
      )}
    </SafeAreaProvider>
  );
}
