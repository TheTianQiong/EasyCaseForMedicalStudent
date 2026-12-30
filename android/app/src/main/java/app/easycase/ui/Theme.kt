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
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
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
val LocalAnimationsEnabled = staticCompositionLocalOf { true }
val LocalLiquidPhase = staticCompositionLocalOf<State<Float>> { mutableStateOf(0.5f) }
val LocalLiquidMotion = staticCompositionLocalOf<State<Float>> { mutableStateOf(0f) }

/**
 * Liquid Glass (iOS 26 / shuding/liquid-glass style) edge refraction & specular layer:
 * bright curved rim, inner thick-glass light band, subtle top inset shadow and a slow moving
 * reflection band. Applied on top of transparent surfaces when glassStyle == liquid.
 */
@Composable
fun Modifier.liquidGlassLens(shape: Shape): Modifier {
    if (LocalGlassStyle.current != AppearanceOptions.GLASS_LIQUID) return this
    val dark = LocalAppDarkTheme.current
    val animationsEnabled = LocalAnimationsEnabled.current
    val phaseState = LocalLiquidPhase.current
    val motionState = LocalLiquidMotion.current
    return drawWithContent {
        drawContent()
        val motion = if (animationsEnabled) motionState.value else 0f
        val basePhase = if (animationsEnabled) phaseState.value else 0.5f
        val flow = ((basePhase + motion * 1.35f) % 1f + 1f) % 1f
        val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithContent)) }
        val w = size.width
        val h = size.height
        // Transparent interior: only edge strokes (refraction bands / specular rim / dark lower edge) are drawn.
        clipPath(path) {
            // Thick glass inner edge band; gradient slides around the rim as the page is swiped
            drawPath(
                path,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (dark) 0.10f else 0.26f),
                        Color.White.copy(alpha = if (dark) 0.34f else 0.72f),
                        Color.White.copy(alpha = if (dark) 0.07f else 0.18f),
                        Color.White.copy(alpha = if (dark) 0.26f else 0.54f),
                    ),
                    start = Offset(w * flow, 0f),
                    end = Offset(w * (1f - flow * 0.45f), h),
                ),
                style = Stroke(width = 7.dp.toPx()),
            )
            // Thin bright refraction ring just inside the outer rim
            drawPath(
                path,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (dark) 0.16f else 0.40f),
                        Color.White.copy(alpha = if (dark) 0.58f else 0.94f),
                        Color.White.copy(alpha = if (dark) 0.10f else 0.28f),
                        Color.White.copy(alpha = if (dark) 0.34f else 0.64f),
                    ),
                    start = Offset(w * (1f - flow), 0f),
                    end = Offset(w * flow, h),
                ),
                style = Stroke(width = 2.4.dp.toPx()),
            )
            // Moving edge-only specular segment (no interior fill or sweep)
            drawPath(
                path,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = if (dark) 0.58f else 0.88f),
                        Color.Transparent,
                    ),
                    start = Offset(w * (flow * 0.55f), h * 0.08f),
                    end = Offset(w * (0.45f + flow * 0.55f), h * 0.92f),
                ),
                style = Stroke(width = 1.9.dp.toPx()),
            )
            // Bottom dark refraction rim for depth
            drawPath(
                path,
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = if (dark) 0.30f else 0.14f)),
                    startY = h * 0.50f,
                    endY = h,
                ),
                style = Stroke(width = 1.2.dp.toPx()),
            )
            // Crisp outer specular rim, brightest toward top-left
            drawPath(
                path,
                Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (dark) 0.72f else 0.98f),
                        Color.White.copy(alpha = if (dark) 0.14f else 0.26f),
                        Color.White.copy(alpha = if (dark) 0.40f else 0.62f),
                    ),
                    start = Offset(w * (motion * 0.25f), 0f),
                    end = Offset(w * (1f + motion * 0.18f), h),
                ),
                style = Stroke(width = 1.15.dp.toPx()),
            )
        }
    }
}

/** Opaque frosted surface for dialogs/bottom sheets: upper windows should obscure the page underneath. */
@Composable
fun overlayPanelColor(): Color {
    val glass = LocalGlassStyle.current
    if (glass == AppearanceOptions.GLASS_CLASSIC) return MaterialTheme.colorScheme.surfaceContainerLowest
    return (if (LocalAppDarkTheme.current) Color(0xFF1C1C1E) else Color(0xFFF4F4F8)).copy(alpha = 0.98f)
}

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
    // iOS-like materials: frosted is a fairly opaque blurred surface, liquid is clearer glass with bright rims.
    val alpha = if (liquid) {
        // Liquid Glass: transparent interior, only edges carry refraction/highlights.
        if (dark) listOf(0.08f, 0.07f, 0.06f, 0.07f, 0.09f, 0.06f)
        else listOf(0.12f, 0.10f, 0.09f, 0.10f, 0.13f, 0.08f)
    } else {
        if (dark) listOf(0.64f, 0.56f, 0.49f, 0.53f, 0.59f, 0.44f)
        else listOf(0.76f, 0.68f, 0.60f, 0.65f, 0.71f, 0.50f)
    }
    return scheme.copy(
        background = Color.Transparent,
        surface = Color.Transparent,
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = scheme.surfaceContainerLowest.copy(alpha = alpha[0]),
        surfaceContainerLow = scheme.surfaceContainerLow.copy(alpha = alpha[1]),
        surfaceContainer = scheme.surfaceContainer.copy(alpha = alpha[2]),
        // Overlays (AlertDialog, chat bubbles, etc.) stay nearly opaque so the page underneath is hard to read.
        surfaceContainerHigh = scheme.surfaceContainerHigh.copy(alpha = 0.96f),
        surfaceContainerHighest = scheme.surfaceContainerHighest.copy(alpha = alpha[4]),
        surfaceVariant = scheme.surfaceVariant.copy(alpha = alpha[5]),
        outlineVariant = Color.White.copy(
            alpha = if (dark) (if (liquid) 0.36f else 0.18f) else (if (liquid) 0.90f else 0.68f)
        ),
    )
}

@Composable
private fun GlassBackdrop(dark: Boolean, liquid: Boolean, pureBlack: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val animationsEnabled = LocalAnimationsEnabled.current
    val baseTop = when {
        pureBlack && dark -> Color.Black
        dark -> Color(0xFF101014)
        else -> Color(0xFFF5F5F7)
    }
    val baseBottom = when {
        pureBlack && dark -> Color.Black
        dark -> Color(0xFF1B1B20)
        else -> Color(0xFFE9E9EF)
    }
    val phase = if (liquid && animationsEnabled) {
        val transition = rememberInfiniteTransition(label = "liquidBackdrop")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Reverse),
            label = "liquidPhase",
        )
        value
    } else 0.5f
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val t = phase
        val shift = if (liquid && animationsEnabled) (t - 0.5f) * 2f else 0f
        val scale = if (pureBlack && dark) 0.35f else 1f
        drawRect(Brush.verticalGradient(listOf(baseTop, baseBottom)))
        fun glow(cx: Float, cy: Float, radius: Float, color: Color, alpha: Float) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        color.copy(alpha = (alpha * scale).coerceIn(0f, 1f)),
                        color.copy(alpha = (alpha * 0.5f * scale).coerceIn(0f, 1f)),
                        Color.Transparent,
                    ),
                    center = Offset(cx, cy),
                    radius = radius,
                ),
                radius = radius,
                center = Offset(cx, cy),
            )
        }
        // Subtle iOS-style pastel background: low saturation, large soft blurs, no neon or rings.
        if (dark) {
            glow(w * (0.18f + shift * 0.06f), h * (0.18f + shift * 0.03f), w * 0.82f, Color(0xFF5B8DEF), 0.30f * (if (liquid) 1.15f else 1f))
            glow(w * (0.88f - shift * 0.05f), h * (0.24f), w * 0.72f, Color(0xFF9B7BF0), 0.20f * (if (liquid) 1.15f else 1f))
            glow(w * (0.22f), h * (0.86f + shift * 0.03f), w * 0.78f, scheme.primary, 0.18f * (if (liquid) 1.15f else 1f))
            glow(w * (0.84f), h * (0.82f - shift * 0.04f), w * 0.68f, Color(0xFFE8799E), 0.10f * (if (liquid) 1.15f else 1f))
        } else {
            glow(w * (0.16f + shift * 0.05f), h * (0.14f + shift * 0.03f), w * 0.84f, Color(0xFF8DB8FF), 0.20f * (if (liquid) 1.12f else 1f))
            glow(w * (0.88f - shift * 0.04f), h * (0.22f), w * 0.72f, Color(0xFFC3ADFF), 0.16f * (if (liquid) 1.12f else 1f))
            glow(w * (0.20f), h * (0.88f + shift * 0.02f), w * 0.80f, Color(0xFFFFB8C8), 0.14f * (if (liquid) 1.12f else 1f))
            glow(w * (0.86f), h * (0.84f - shift * 0.04f), w * 0.70f, Color(0xFF9BE2D0), 0.10f * (if (liquid) 1.12f else 1f))
        }
        if (liquid) {
            // Liquid glass: clear top highlight / thin specular edge light, very subtle movement.
            drawRect(
                Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (dark) 0.10f else 0.34f),
                        Color.White.copy(alpha = if (dark) 0.03f else 0.10f),
                        Color.Transparent,
                    ),
                    startY = 0f,
                    endY = h * 0.42f,
                )
            )
            drawRect(
                Brush.linearGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = if (dark) 0.07f else 0.20f), Color.Transparent),
                    start = Offset(w * (-0.2f + t * 0.9f), 0f),
                    end = Offset(w * (0.15f + t * 0.9f), h),
                )
            )
        } else {
            // Frosted glass: gentle top light diffusion, static and calm.
            drawRect(
                Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = if (dark) 0.05f else 0.30f), Color.Transparent),
                    startY = 0f,
                    endY = h * 0.36f,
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
    animationsEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dark = isAppDarkTheme(themeMode)
    val context = LocalContext.current
    val glass = AppearanceOptions.normalizeGlass(glassStyle)
    val liquidPhase: State<Float> = if (glass == AppearanceOptions.GLASS_LIQUID && animationsEnabled) {
        val transition = rememberInfiniteTransition(label = "liquidGlassSurface")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(11000, easing = LinearEasing), RepeatMode.Reverse),
            label = "liquidSurfacePhase",
        )
    } else remember { mutableStateOf(0.5f) }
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
        LocalAnimationsEnabled provides animationsEnabled,
        LocalLiquidPhase provides liquidPhase,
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
