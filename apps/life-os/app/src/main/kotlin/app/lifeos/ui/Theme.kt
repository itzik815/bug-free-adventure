package app.lifeos.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lifeos.R
import app.lifeos.data.ThemeMode

val Rubik = FontFamily(
    Font(R.font.rubik_medium, FontWeight.Medium),
    Font(R.font.rubik_bold, FontWeight.Bold),
    Font(R.font.rubik_extrabold, FontWeight.ExtraBold),
)
val Heebo = FontFamily(
    Font(R.font.heebo_regular, FontWeight.Normal),
    Font(R.font.heebo_medium, FontWeight.Medium),
    Font(R.font.heebo_bold, FontWeight.Bold),
)

/** Colors outside the Material scheme: semantic money and calendar colors. */
@Immutable
data class Extra(
    val income: Color,
    val expense: Color,
    val holiday: Color,
    val fast: Color,
    val national: Color,
    val shabbat: Color,
    val gold: Color,
    val muted: Color,
)

val LocalExtra = staticCompositionLocalOf {
    Extra(Color.Green, Color.Red, Color.Blue, Color.Gray, Color.Blue, Color.Blue, Color.Yellow, Color.Gray)
}

private val Light = lightColorScheme(
    primary = Color(0xFF1C2B4A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE3F2),
    onPrimaryContainer = Color(0xFF0E1A33),
    secondary = Color(0xFFA9862F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF3E8C9),
    onSecondaryContainer = Color(0xFF3A2C05),
    tertiary = Color(0xFF2F7D6D),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD3EEE7),
    background = Color(0xFFF6F4EF),
    onBackground = Color(0xFF14161C),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF14161C),
    surfaceVariant = Color(0xFFEFEBE3),
    onSurfaceVariant = Color(0xFF5D6270),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF9F7F3),
    surfaceContainerLow = Color(0xFFFBFAF7),
    outline = Color(0xFFD9D3C7),
    outlineVariant = Color(0xFFE7E2D8),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFD9B65C),
    onPrimary = Color(0xFF1A1405),
    primaryContainer = Color(0xFF3A3017),
    onPrimaryContainer = Color(0xFFF6E3B0),
    secondary = Color(0xFF9DB3E3),
    onSecondary = Color(0xFF0E1A33),
    secondaryContainer = Color(0xFF26324B),
    onSecondaryContainer = Color(0xFFDCE3F2),
    tertiary = Color(0xFF5CC2A8),
    onTertiary = Color(0xFF00382D),
    tertiaryContainer = Color(0xFF16413A),
    background = Color(0xFF0C0F16),
    onBackground = Color(0xFFECEAE4),
    surface = Color(0xFF151A24),
    onSurface = Color(0xFFECEAE4),
    surfaceVariant = Color(0xFF1E2533),
    onSurfaceVariant = Color(0xFFA5ABB8),
    surfaceContainer = Color(0xFF151A24),
    surfaceContainerHigh = Color(0xFF1B2130),
    surfaceContainerLow = Color(0xFF111520),
    outline = Color(0xFF2C3443),
    outlineVariant = Color(0xFF232A38),
    error = Color(0xFFF2B8B5),
)

private val LightExtra = Extra(
    income = Color(0xFF2F7D6D), expense = Color(0xFFB4483A), holiday = Color(0xFF1C2B4A),
    fast = Color(0xFF7A6F63), national = Color(0xFF2B5FA8), shabbat = Color(0xFFA9862F),
    gold = Color(0xFFA9862F), muted = Color(0xFF8A8F9C),
)
private val DarkExtra = Extra(
    income = Color(0xFF5CC2A8), expense = Color(0xFFE58A7C), holiday = Color(0xFFD9B65C),
    fast = Color(0xFFB2A898), national = Color(0xFF8FB3F0), shabbat = Color(0xFFD9B65C),
    gold = Color(0xFFD9B65C), muted = Color(0xFF7D8494),
)

private val base = Typography()
private val AppTypography = Typography(
    displaySmall = base.displaySmall.copy(fontFamily = Rubik, fontWeight = FontWeight.ExtraBold),
    headlineLarge = base.headlineLarge.copy(fontFamily = Rubik, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp),
    headlineMedium = base.headlineMedium.copy(fontFamily = Rubik, fontWeight = FontWeight.Bold, fontSize = 26.sp),
    headlineSmall = base.headlineSmall.copy(fontFamily = Rubik, fontWeight = FontWeight.Bold, fontSize = 22.sp),
    titleLarge = base.titleLarge.copy(fontFamily = Rubik, fontWeight = FontWeight.Bold, fontSize = 20.sp),
    titleMedium = base.titleMedium.copy(fontFamily = Rubik, fontWeight = FontWeight.Medium, fontSize = 17.sp),
    titleSmall = base.titleSmall.copy(fontFamily = Rubik, fontWeight = FontWeight.Medium, fontSize = 15.sp),
    bodyLarge = base.bodyLarge.copy(fontFamily = Heebo, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = base.bodyMedium.copy(fontFamily = Heebo, fontSize = 15.sp, lineHeight = 22.sp),
    bodySmall = base.bodySmall.copy(fontFamily = Heebo, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = base.labelLarge.copy(fontFamily = Heebo, fontWeight = FontWeight.Bold, fontSize = 15.sp),
    labelMedium = base.labelMedium.copy(fontFamily = Heebo, fontWeight = FontWeight.Medium, fontSize = 13.sp),
    labelSmall = base.labelSmall.copy(fontFamily = Heebo, fontWeight = FontWeight.Medium, fontSize = 11.sp),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Numbers in Hebrew text: Heebo with tabular figures. */
val NumberStyle = TextStyle(fontFamily = Heebo, fontFeatureSettings = "tnum")

@Composable
fun LifeTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = AppTypography, shapes = AppShapes) {
        // The whole app is Hebrew: right-to-left regardless of the phone's language.
        CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Rtl,
            LocalExtra provides if (dark) DarkExtra else LightExtra,
            content = content,
        )
    }
}
