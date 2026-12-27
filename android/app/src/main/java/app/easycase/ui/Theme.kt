package app.easycase.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Appearance presets shared by the settings UI and Theme. `system` follows the Android 12+ wallpaper colors. */
data class ThemeColorPreset(val id: String, val label: String, val seedHex: String)

val ThemeColorPresets = listOf(
    ThemeColorPreset("teal", "青黛", "#0F766E"),
    ThemeColorPreset("blue", "晴蓝", "#2563EB"),
    ThemeColorPreset("indigo", "靛青", "#4F46E5"),
    ThemeColorPreset("green", "松绿", "#15803D"),
    ThemeColorPreset("orange", "琥珀", "#C2410C"),
    ThemeColorPreset("rose", "绯红", "#BE123C"),
    ThemeColorPreset("purple", "紫藤", "#6D28D9"),
    ThemeColorPreset("system", "跟随系统", ""),
)

val LocalAppDarkTheme = staticCompositionLocalOf { false }

private val LightColors = lightColorScheme(
    primary = Color(0xFF0F766E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF003731),
    secondary = Color(0xFF3F6C64),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC7EBE4),
    onSecondaryContainer = Color(0xFF08201C),
    tertiary = Color(0xFFB45309),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF451A03),
    background = Color(0xFFF5F9F8),
    onBackground = Color(0xFF17201E),
    surface = Color(0xFFF5F9F8),
    onSurface = Color(0xFF17201E),
    surfaceVariant = Color(0xFFE1ECE9),
    onSurfaceVariant = Color(0xFF4B5F5A),
    outline = Color(0xFF8AA19C),
    outlineVariant = Color(0xFFD3E0DC),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F6F4),
    surfaceContainer = Color(0xFFEBF3F1),
    surfaceContainerHigh = Color(0xFFE5EEEB),
    surfaceContainerHighest = Color(0xFFDFE9E6),
    inverseSurface = Color(0xFF2B3533),
    inverseOnSurface = Color(0xFFECF2F0),
    inversePrimary = Color(0xFF5EEAD4),
    scrim = Color(0xFF000000),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF5EEAD4),
    onPrimary = Color(0xFF003731),
    primaryContainer = Color(0xFF005048),
    onPrimaryContainer = Color(0xFF9FF2E8),
    secondary = Color(0xFFA6CCC4),
    onSecondary = Color(0xFF12332D),
    secondaryContainer = Color(0xFF2B4B46),
    onSecondaryContainer = Color(0xFFC7EBE4),
    tertiary = Color(0xFFFBBF24),
    onTertiary = Color(0xFF422C00),
    tertiaryContainer = Color(0xFF5F4100),
    onTertiaryContainer = Color(0xFFFFE0A3),
    background = Color(0xFF0E1514),
    onBackground = Color(0xFFDDE5E2),
    surface = Color(0xFF0E1514),
    onSurface = Color(0xFFDDE5E2),
    surfaceVariant = Color(0xFF3B4A47),
    onSurfaceVariant = Color(0xFFB4C5C0),
    outline = Color(0xFF7E918C),
    outlineVariant = Color(0xFF33423F),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    surfaceContainerLowest = Color(0xFF0A100F),
    surfaceContainerLow = Color(0xFF131B1A),
    surfaceContainer = Color(0xFF17201F),
    surfaceContainerHigh = Color(0xFF1D2726),
    surfaceContainerHighest = Color(0xFF253130),
    inverseSurface = Color(0xFFDDE5E2),
    inverseOnSurface = Color(0xFF2B3533),
    inversePrimary = Color(0xFF0F766E),
    scrim = Color(0xFF000000),
)

private fun blend(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = 1f,
)

/** Builds a Material 3-style tonal scheme from a single seed color, keeping neutral surfaces. */
fun schemeFromSeed(seed: Color, dark: Boolean): ColorScheme {
    val base = if (dark) DarkColors else LightColors
    val white = Color.White
    val black = Color.Black
    return if (dark) {
        base.copy(
            primary = blend(seed, white, 0.55f),
            onPrimary = blend(seed, black, 0.72f),
            primaryContainer = blend(seed, black, 0.55f),
            onPrimaryContainer = blend(seed, white, 0.82f),
            secondary = blend(seed, white, 0.66f),
            onSecondary = blend(seed, black, 0.66f),
            secondaryContainer = blend(seed, black, 0.45f),
            onSecondaryContainer = blend(seed, white, 0.84f),
            inversePrimary = seed,
        )
    } else {
        base.copy(
            primary = blend(seed, black, 0.06f),
            onPrimary = white,
            primaryContainer = blend(seed, white, 0.84f),
            onPrimaryContainer = blend(seed, black, 0.58f),
            secondary = blend(seed, Color(0xFF4B5563), 0.35f),
            onSecondary = white,
            secondaryContainer = blend(seed, white, 0.80f),
            onSecondaryContainer = blend(seed, black, 0.64f),
            inversePrimary = blend(seed, white, 0.55f),
        )
    }
}

fun themeSeedFor(colorId: String): Color? =
    ThemeColorPresets.firstOrNull { it.id == colorId && it.seedHex.isNotEmpty() }
        ?.let { parseHexColor(it.seedHex) }

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
)

/** Resolves whether the app should render dark given the user's theme mode (system | light | dark). */
@Composable
fun isAppDarkTheme(themeMode: String): Boolean {
    val systemDark = isSystemInDarkTheme()
    return when (themeMode) {
        "light" -> false
        "dark" -> true
        else -> systemDark
    }
}

@Composable
fun EasyCaseTheme(
    themeMode: String = "system",
    colorId: String = "teal",
    content: @Composable () -> Unit,
) {
    val dark = isAppDarkTheme(themeMode)
    val context = LocalContext.current
    val scheme = remember(dark, colorId) {
        when {
            colorId == "system" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            else -> schemeFromSeed(themeSeedFor(colorId) ?: Color(0xFF0F766E), dark)
        }
    }
    CompositionLocalProvider(LocalAppDarkTheme provides dark) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = AppShapes,
            typography = AppTypography,
            content = content,
        )
    }
}

@Composable
private fun appDark(): Boolean = LocalAppDarkTheme.current

@Composable
fun CriticalColor(): Color = if (appDark()) Color(0xFFF87171) else Color(0xFFDC2626)
@Composable
fun CriticalContainer(): Color = if (appDark()) Color(0xFF4A1515) else Color(0xFFFEE2E2)
@Composable
fun WarningColor(): Color = if (appDark()) Color(0xFFFBBF24) else Color(0xFFD97706)
@Composable
fun InfoColor(): Color = if (appDark()) Color(0xFF60A5FA) else Color(0xFF2563EB)
@Composable
fun SuccessColor(): Color = if (appDark()) Color(0xFF4ADE80) else Color(0xFF15803D)

@Composable
fun severityColor(severity: String): Color = when (severity) {
    "critical" -> CriticalColor()
    "warning" -> WarningColor()
    else -> InfoColor()
}

fun parseHexColor(hex: String, fallback: Color = Color(0xFF0F766E)): Color = try {
    Color(android.graphics.Color.parseColor(hex))
} catch (_: Exception) {
    fallback
}
