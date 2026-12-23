package app.myvibe.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import app.myvibe.R

private val Heebo = FontFamily(
    Font(R.font.heebo_light, FontWeight.Light), Font(R.font.heebo_regular, FontWeight.Normal),
    Font(R.font.heebo_medium, FontWeight.Medium), Font(R.font.heebo_semibold, FontWeight.SemiBold),
)

private fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Heebo, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

/** Hebrew app: always right to left, whatever the phone's language. */
@Composable
fun VibeTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Color.White, onPrimary = Color(0xFF14182A), surface = Color(0xFF14182A), onSurface = Color.White,
        surfaceContainerLow = Color(0xFF14182A), onSurfaceVariant = Color(0xFFC6CBDB), background = Color(0xFF0B1120), onBackground = Color.White,
    ),
    typography = Typography(
        headlineMedium = type(27, 35), titleLarge = type(20, 26, FontWeight.Medium), titleMedium = type(17, 23, FontWeight.Medium),
        bodyLarge = type(16, 23), bodyMedium = type(15, 21), bodySmall = type(13, 18), labelLarge = type(15, 20, FontWeight.Medium),
    ),
) { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content) }
