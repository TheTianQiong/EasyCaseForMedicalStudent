package app.easycase.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

@Composable
fun EasyCaseTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = AppShapes,
        typography = AppTypography,
        content = content,
    )
}

@Composable
fun CriticalColor(): Color = if (isSystemInDarkTheme()) Color(0xFFF87171) else Color(0xFFDC2626)
@Composable
fun CriticalContainer(): Color = if (isSystemInDarkTheme()) Color(0xFF4A1515) else Color(0xFFFEE2E2)
@Composable
fun WarningColor(): Color = if (isSystemInDarkTheme()) Color(0xFFFBBF24) else Color(0xFFD97706)
@Composable
fun InfoColor(): Color = if (isSystemInDarkTheme()) Color(0xFF60A5FA) else Color(0xFF2563EB)
@Composable
fun SuccessColor(): Color = if (isSystemInDarkTheme()) Color(0xFF4ADE80) else Color(0xFF15803D)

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
