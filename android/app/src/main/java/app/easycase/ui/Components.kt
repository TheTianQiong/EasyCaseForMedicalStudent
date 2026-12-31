package app.easycase.ui

import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.snap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Female
import androidx.compose.material.icons.rounded.Healing
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.PregnantWoman
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.easycase.core.AppearanceOptions
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

fun templateIcon(icon: String): ImageVector = when (icon) {
    "lung" -> Icons.Rounded.Air
    "heart" -> Icons.Rounded.Favorite
    "stomach" -> Icons.Rounded.Restaurant
    "brain" -> Icons.Rounded.Psychology
    "thyroid" -> Icons.Rounded.Science
    "surgery" -> Icons.Rounded.Healing
    "bone" -> Icons.Rounded.AccessibilityNew
    "gyne" -> Icons.Rounded.Female
    "ob" -> Icons.Rounded.PregnantWoman
    "child" -> Icons.Rounded.ChildCare
    "emergency" -> Icons.Rounded.Warning
    else -> Icons.Rounded.LocalHospital
}

/** Soft tinted circle that carries the department icon and accent colour. */
@Composable
fun TemplateAvatar(accentHex: String, icon: String, size: Dp = 44.dp) {
    val accent = parseHexColor(accentHex)
    Box(
        modifier = Modifier
            .size(size)
            .background(accent.copy(alpha = 0.14f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            templateIcon(icon),
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(size * 0.52f),
        )
    }
}

/** Subtle spring scale feedback for clickable surfaces/buttons (used alongside Material ripple). */
@Composable
fun Modifier.pressScale(enabled: Boolean = true): Modifier {
    if (!enabled || !LocalAnimationsEnabled.current) return this
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 650f),
        label = "pressScale",
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.any { it.pressed }) {
                        pressed = true
                        try {
                            while (true) {
                                val next = awaitPointerEvent(PointerEventPass.Initial)
                                if (next.changes.none { it.pressed }) break
                            }
                        } finally {
                            pressed = false
                        }
                    }
                }
            }
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val liquid = LocalGlassStyle.current == AppearanceOptions.GLASS_LIQUID
    if (!liquid) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.pressScale(enabled),
            shape = RoundedCornerShape(10.dp),
            color = if (enabled) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
            else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f),
            contentColor = if (enabled) MaterialTheme.colorScheme.onSecondaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        ) {
            Text(
                text,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        return
    }
    val shape = RoundedCornerShape(50)
    val secondary = MaterialTheme.colorScheme.secondaryContainer
    val contentColor = if (enabled) MaterialTheme.colorScheme.onSecondaryContainer
    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    val baseColor = if (enabled) secondary.copy(alpha = 0.78f) else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.40f)
    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                // Fill the whole capsule (same outline as the liquid lens), not an inner recessed area.
                drawRect(baseColor)
                if (enabled && size.width > 0f && size.height > 0f) {
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                secondary.copy(alpha = 0.88f),
                                secondary.copy(alpha = 0.66f),
                            ),
                            start = Offset.Zero,
                            end = Offset(size.width, size.height),
                        ),
                    )
                }
            }
            .liquidGlassLens(shape)
            .liquidGlassTouch(shape, enabled)
            .pressScale(enabled)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val liquid = LocalGlassStyle.current == AppearanceOptions.GLASS_LIQUID
    if (!liquid) {
        Surface(
            onClick = onClick,
            modifier = modifier.pressScale(),
            shape = RoundedCornerShape(10.dp),
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Always reserve the checkmark slot so selecting/deselecting does not shift the chip width.
                Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
                    if (selected) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                    }
                }
                Text(
                    text,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        return
    }

    val animations = LocalAnimationsEnabled.current
    val shape = RoundedCornerShape(50)
    val primary = MaterialTheme.colorScheme.primary
    val contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val baseColor = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.30f)
    // Smooth gradient fill in/out when selection changes (covers the whole capsule).
    val fillProgress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (animations) tween(280, easing = FastOutSlowInEasing) else snap(),
        label = "chipFill",
    )
    // Checkmark pops in with the same spring droplet feel as LiquidGlassCheckbox.
    val checkScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (animations) spring(dampingRatio = 0.48f, stiffness = 300f) else snap(),
        label = "chipCheck",
    )
    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                // Base glass tint first.
                drawRect(baseColor)
                // Selected theme color gradient fills the entire capsule outline (same shape as the glass lens).
                val p = fillProgress
                if (p > 0f && size.width > 0f && size.height > 0f) {
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                primary.copy(alpha = 0.92f * p),
                                primary.copy(alpha = 0.78f * p),
                                primary.copy(alpha = 0.66f * p),
                            ),
                            start = Offset.Zero,
                            end = Offset(size.width, size.height),
                        ),
                    )
                }
            }
            .liquidGlassLens(shape)
            .liquidGlassTouch(shape)
            .pressScale()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Reserved 14dp checkmark slot: animated check scales inside it, width never changes.
            Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
                if (checkScale > 0.01f) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier
                            .size(14.dp)
                            .graphicsLayer {
                                scaleX = checkScale
                                scaleY = checkScale
                                alpha = checkScale.coerceIn(0f, 1f)
                            },
                    )
                }
            }
            Text(
                text,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun StatusBadge(text: String, background: Color, foreground: Color, modifier: Modifier = Modifier) {
    val liquid = LocalGlassStyle.current == AppearanceOptions.GLASS_LIQUID
    val shape = RoundedCornerShape(999.dp)
    Surface(
        modifier = modifier.liquidGlassLens(shape),
        shape = shape,
        color = if (liquid) background.copy(alpha = minOf(background.alpha, 0.30f)) else background,
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = foreground,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
fun SeverityBadge(severity: String) {
    val color = severityColor(severity)
    val label = when (severity) {
        "critical" -> "临床警示"
        "warning" -> "待完善"
        else -> "提示"
    }
    StatusBadge(label, color.copy(alpha = 0.14f), color)
}

@Composable
fun BulletLine(text: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .padding(top = 7.dp)
                .size(5.dp)
                .background(color.copy(alpha = 0.7f), CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

fun formatUpdated(iso: String): String {
    if (iso.isBlank()) return ""
    return try {
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val date = parser.parse(iso) ?: return iso
        val out = SimpleDateFormat("MM-dd HH:mm", Locale.US)
        out.format(date)
    } catch (_: Exception) {
        iso.take(16).replace('T', ' ')
    }
}

fun confidenceLabel(confidence: String): String = when (confidence) {
    "high" -> "把握较高"
    "low" -> "把握较低 · 需重点核实"
    else -> "把握中等 · 需核实"
}
