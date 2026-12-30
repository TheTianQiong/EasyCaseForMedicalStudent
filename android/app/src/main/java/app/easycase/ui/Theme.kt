package app.easycase.ui

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.easycase.core.AppearanceOptions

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
val LocalGlassStyle = staticCompositionLocalOf { AppearanceOptions.GLASS_CLASSIC }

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

private fun pureBlackScheme(scheme: ColorScheme): ColorScheme = scheme.copy(
    background = Color.Black,
    surface = Color.Black,
    onBackground = Color(0xFFE8E8E8),
    onSurface = Color(0xFFE8E8E8),
    surfaceVariant = Color(0xFF121212),
    onSurfaceVariant = Color(0xFFB8B8B8),
    outline = Color(0xFF727272),
    outlineVariant = Color(0xFF262626),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF050505),
    surfaceContainer = Color(0xFF0A0A0A),
    surfaceContainerHigh = Color(0xFF101010),
    surfaceContainerHighest = Color(0xFF171717),
)

private fun glassScheme(scheme: ColorScheme, dark: Boolean, liquid: Boolean): ColorScheme {
    // Lower alpha = more visible colorful backdrop and stronger frosted/liquid contrast.
    val alpha = if (liquid) {
        if (dark) listOf(0.24f, 0.18f, 0.13f, 0.16f, 0.20f, 0.14f)
        else listOf(0.36f, 0.28f, 0.22f, 0.26f, 0.32f, 0.18f)
    } else {
        if (dark) listOf(0.46f, 0.38f, 0.31f, 0.35f, 0.42f, 0.32f)
        else listOf(0.58f, 0.48f, 0.40f, 0.45f, 0.52f, 0.36f)
    }
    return scheme.copy(
        background = Color.Transparent,
        surface = Color.Transparent,
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = scheme.surfaceContainerLowest.copy(alpha = alpha[0]),
        surfaceContainerLow = scheme.surfaceContainerLow.copy(alpha = alpha[1]),
        surfaceContainer = scheme.surfaceContainer.copy(alpha = alpha[2]),
        surfaceContainerHigh = scheme.surfaceContainerHigh.copy(alpha = alpha[3]),
        surfaceContainerHighest = scheme.surfaceContainerHighest.copy(alpha = alpha[4]),
        surfaceVariant = scheme.surfaceVariant.copy(alpha = alpha[5]),
        outlineVariant = Color.White.copy(alpha = if (dark) (if (liquid) 0.34f else 0.24f) else (if (liquid) 0.85f else 0.70f)),
    )
}

@Composable
private fun GlassBackdrop(dark: Boolean, liquid: Boolean, pureBlack: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val baseTop = if (pureBlack && dark) Color.Black else if (dark) Color(0xFF070B18) else Color(0xFFE8F3FF)
    val baseBottom = if (pureBlack && dark) Color.Black else if (dark) Color(0xFF03050C) else Color(0xFFF5E9FF)
    val phase = if (liquid) {
        val transition = rememberInfiniteTransition(label = "liquidBackdrop")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse),
            label = "liquidPhase",
        )
        value
    } else 0.5f
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val t = phase
        val liquidShift = if (liquid) (t - 0.5f) * 2f else 0f
        val scale = if (pureBlack && dark) 0.42f else 1f
        drawRect(Brush.verticalGradient(listOf(baseTop, baseBottom)))
        fun glow(cx: Float, cy: Float, radius: Float, color: Color, alpha: Float) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = (alpha * scale).coerceIn(0f, 1f)), color.copy(alpha = (alpha * 0.55f * scale).coerceIn(0f, 1f)), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = radius,
                ),
                radius = radius,
                center = Offset(cx, cy),
            )
        }
        val base = if (liquid) 1.22f else 1f
        // Theme-driven orbs
        glow(w * (0.12f + liquidShift * 0.10f), h * (0.14f + liquidShift * 0.06f), w * 0.82f, scheme.primary, 0.80f * base)
        glow(w * (0.92f - liquidShift * 0.08f), h * (0.20f + liquidShift * 0.05f), w * 0.72f, scheme.secondary, 0.66f * base)
        glow(w * (0.18f - liquidShift * 0.08f), h * (0.86f + liquidShift * 0.04f), w * 0.86f, scheme.tertiary, 0.55f * base)
        // Vivid complementary orbs make glass panels clearly translucent
        glow(w * (0.80f + liquidShift * 0.10f), h * (0.78f - liquidShift * 0.08f), w * 0.72f, Color(0xFF8B5CF6), 0.62f * base)
        glow(w * (0.48f - liquidShift * 0.12f), h * (0.44f + liquidShift * 0.08f), w * 0.58f, Color(0xFF06B6D4), 0.48f * base)
        if (!pureBlack) {
            glow(w * 0.06f, h * 0.55f, w * 0.55f, Color(0xFFF472B6), 0.34f * base)
            glow(w * 0.96f, h * 0.48f, w * 0.52f, Color(0xFFF59E0B), 0.30f * base)
        }
        // Diagonal glass sheen (static for frosted, sweeping for liquid)
        val sheenAlpha = if (dark) 0.10f else 0.26f
        drawRect(
            Brush.linearGradient(
                colors = listOf(Color.Transparent, Color.White.copy(alpha = sheenAlpha), Color.Transparent),
                start = Offset(-w * 0.4f + t * w * 1.3f, 0f),
                end = Offset(w * 0.05f + t * w * 1.3f, h),
            )
        )
        if (liquid) {
            // Specular rings / flowing liquid highlights
            val cx = w * (0.30f + liquidShift * 0.18f)
            val cy = h * (0.26f + liquidShift * 0.10f)
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(Color.White.copy(alpha = if (dark) 0.28f else 0.55f), Color.Transparent, Color.White.copy(alpha = if (dark) 0.12f else 0.30f)),
                    start = Offset(cx - w * 0.4f, cy - h * 0.28f),
                    end = Offset(cx + w * 0.42f, cy + h * 0.30f),
                ),
                radius = w * 0.36f,
                center = Offset(cx, cy),
                style = Stroke(width = 10.dp.toPx()),
            )
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = if (dark) 0.16f else 0.40f), Color.Transparent),
                    start = Offset(w * (0.55f - liquidShift * 0.12f), h * 0.58f),
                    end = Offset(w * 1.08f, h * (0.90f + liquidShift * 0.05f)),
                ),
                radius = w * 0.48f,
                center = Offset(w * (0.82f - liquidShift * 0.10f), h * (0.72f + liquidShift * 0.06f)),
                style = Stroke(width = 16.dp.toPx()),
            )
            // Moving highlight ribbon
            drawRect(
                Brush.linearGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = if (dark) 0.09f else 0.22f), Color.Transparent),
                    start = Offset(w * (0.95f - t * 1.2f), 0f),
                    end = Offset(w * (0.45f - t * 1.2f), h),
                )
            )
        } else {
            // Frosted soft top glow
            drawRect(
                Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = if (dark) 0.06f else 0.22f), Color.Transparent),
                    startY = 0f,
                    endY = h * 0.45f,
                )
            )
        }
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
    pureBlack: Boolean = false,
    glassStyle: String = AppearanceOptions.GLASS_CLASSIC,
    content: @Composable () -> Unit,
) {
    val dark = isAppDarkTheme(themeMode)
    val context = LocalContext.current
    val glass = AppearanceOptions.normalizeGlass(glassStyle)
    val scheme = remember(dark, colorId, pureBlack, glass) {
        var base = when {
            colorId == "system" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            else -> schemeFromSeed(themeSeedFor(colorId) ?: Color(0xFF0F766E), dark)
        }
        if (dark && pureBlack) base = pureBlackScheme(base)
        if (glass != AppearanceOptions.GLASS_CLASSIC) {
            base = glassScheme(base, dark, glass == AppearanceOptions.GLASS_LIQUID)
        }
        base
    }
    CompositionLocalProvider(
        LocalAppDarkTheme provides dark,
        LocalGlassStyle provides glass,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = AppShapes,
            typography = AppTypography,
        ) {
            if (glass != AppearanceOptions.GLASS_CLASSIC) {
                Box(Modifier.fillMaxSize()) {
                    GlassBackdrop(dark = dark, liquid = glass == AppearanceOptions.GLASS_LIQUID, pureBlack = pureBlack)
                    content()
                }
            } else {
                content()
            }
        }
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
