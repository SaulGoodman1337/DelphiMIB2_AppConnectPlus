package de.mib2mods.aafahrzeug.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Cyan = Color(0xFF00E5FF)
val Violet = Color(0xFF7C4DFF)
val Warn = Color(0xFFFF5252)
val Ok = Color(0xFF00E676)
val Amber = Color(0xFFFFAB40)

private val Dark = darkColorScheme(
    primary = Cyan, onPrimary = Color(0xFF00131A),
    secondary = Violet, onSecondary = Color.White,
    tertiary = Amber,
    background = Color(0xFF0B0F14), onBackground = Color(0xFFE6EBF2),
    surface = Color(0xFF0F141B), onSurface = Color(0xFFE6EBF2),
    surfaceVariant = Color(0xFF1A212B), onSurfaceVariant = Color(0xFFA9B4C2),
    surfaceContainer = Color(0xFF141A22), surfaceContainerHigh = Color(0xFF19202A),
    surfaceContainerLow = Color(0xFF11161D), surfaceContainerHighest = Color(0xFF1E2631),
    outline = Color(0xFF3A4554), error = Warn,
)

private val Light = lightColorScheme(primary = Color(0xFF006A7A), secondary = Color(0xFF5B3CC4), error = Color(0xFFBA1A1A))

/**
 * Material 3. Standard: dunkles Schema in Cyan/Violett (passt zum
 * Dashboard im Auto); auf Android 12+ folgt es den Systemfarben
 * (Material You), wenn in den Werkzeugen eingeschaltet.
 */
@Composable
fun AppTheme(dynamic: Boolean = false, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme() || true
    val ctx = LocalContext.current
    val scheme = when {
        dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    val base = Typography()
    val type = base.copy(
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp),
    )
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}
