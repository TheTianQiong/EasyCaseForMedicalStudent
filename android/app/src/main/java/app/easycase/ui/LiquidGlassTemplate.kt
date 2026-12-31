package app.easycase.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.easycase.core.AppearanceOptions
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Reusable Liquid Glass template elements (button, container, tag) with:
 *  - a soft ripple that starts at the exact touch position, and
 *  - a small wave/droplet refraction running along the rounded border.
 * Non-liquid glass styles fall back to the regular Material components.
 */

/** Draws top/bottom/left/right sine waves along an inset border to mimic water ripples on glass edges. */
internal fun DrawScope.drawLiquidWaveEdge(
    w: Float,
    h: Float,
    phase: Float,
    amplitude: Float,
    alpha: Float,
    color: Color = Color.White,
) {
    if (w <= 1f || h <= 1f || alpha <= 0.005f) return
    val amp = amplitude.coerceAtMost(minOf(w, h) * 0.12f)
    val inset = 1.8.dp.toPx().coerceAtMost(minOf(w, h) * 0.15f)
    val step = 5.dp.toPx().coerceAtLeast(2f)
    val phaseRad = phase * 2f * PI.toFloat()
    // Top edge
    val top = Path()
    var x = 0f
    var first = true
    while (x <= w + step) {
        val cx = x.coerceAtMost(w)
        val y = inset + sin(cx / (26.dp.toPx().coerceAtLeast(4f)) + phaseRad) * amp
        if (first) { top.moveTo(cx, y); first = false } else top.lineTo(cx, y)
        if (x > w) break
        x += step
    }
    drawPath(top, color.copy(alpha = alpha), style = Stroke(width = 1.1.dp.toPx()))
    // Bottom edge
    val bottom = Path()
    x = 0f
    first = true
    while (x <= w + step) {
        val cx = x.coerceAtMost(w)
        val y = h - inset + sin(cx / (22.dp.toPx().coerceAtLeast(4f)) + phaseRad + 1.9f) * amp
        if (first) { bottom.moveTo(cx, y); first = false } else bottom.lineTo(cx, y)
        if (x > w) break
        x += step
    }
    drawPath(bottom, color.copy(alpha = alpha * 0.82f), style = Stroke(width = 1.0.dp.toPx()))
    // Left / right edge (short vertical ripples)
    if (h > 40.dp.toPx()) {
        val left = Path()
        val right = Path()
        var y = inset
        first = true
        while (y <= h - inset + step) {
            val cy = y.coerceAtMost(h - inset)
            val lx = inset + sin(cy / (20.dp.toPx().coerceAtLeast(4f)) + phaseRad + 0.8f) * amp * 0.7f
            val rx = w - inset + sin(cy / (18.dp.toPx().coerceAtLeast(4f)) + phaseRad + 2.6f) * amp * 0.7f
            if (first) { left.moveTo(lx, cy); right.moveTo(rx, cy); first = false } else { left.lineTo(lx, cy); right.lineTo(rx, cy) }
            if (y >= h - inset) break
            y += step
        }
        drawPath(left, color.copy(alpha = alpha * 0.65f), style = Stroke(width = 0.9.dp.toPx()))
        drawPath(right, color.copy(alpha = alpha * 0.65f), style = Stroke(width = 0.9.dp.toPx()))
    }
}

/**
 * Liquid glass touch layer: draws a click-position ripple + border water wave inside [shape].
 * The pointer listener only observes events (Initial pass) so existing clickable/buttons keep working.
 */
@Composable
fun Modifier.liquidGlassTouch(shape: Shape, enabled: Boolean = true): Modifier {
    if (!enabled || LocalGlassStyle.current != AppearanceOptions.GLASS_LIQUID) return this
    val animations = LocalAnimationsEnabled.current
    val scope = rememberCoroutineScope()
    var pressCenter by remember { mutableStateOf<Offset?>(null) }
    val ripple = remember { Animatable(1f) }
    val edgeBoost = remember { Animatable(0f) }
    return this
        .pointerInput(enabled) {
            awaitPointerEventScope {
                var wasPressed = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pressed = event.changes.firstOrNull { it.pressed }
                    if (pressed != null && !wasPressed) {
                        wasPressed = true
                        pressCenter = pressed.position
                        if (animations) {
                            scope.launch {
                                ripple.snapTo(0f)
                                edgeBoost.snapTo(0f)
                                launch { ripple.animateTo(1f, tween(500, easing = FastOutSlowInEasing)) }
                                launch {
                                    edgeBoost.animateTo(1f, tween(110))
                                    edgeBoost.animateTo(0f, tween(520, easing = FastOutSlowInEasing))
                                }
                            }
                        } else {
                            scope.launch {
                                ripple.snapTo(1f)
                                edgeBoost.snapTo(0f)
                            }
                        }
                    } else if (pressed == null && wasPressed) {
                        wasPressed = false
                        if (!animations) pressCenter = null
                    }
                }
            }
        }
        .then(
            Modifier.drawWithContent {
                drawContent()
                val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithContent)) }
                val w = size.width
                val h = size.height
                val rp = ripple.value
                val center = pressCenter
                clipPath(path) {
                    if (center != null && rp < 1f) {
                        // 1) Touch ripple expanding from the click position.
                        val maxR = hypot(w.toDouble(), h.toDouble()).toFloat().coerceAtLeast(1f)
                        val radius = (maxR * 0.92f * rp).coerceAtLeast(1f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = (1f - rp) * 0.42f),
                                    Color.White.copy(alpha = (1f - rp) * 0.16f),
                                    Color.Transparent,
                                ),
                                center = center,
                                radius = radius,
                            ),
                            radius = radius,
                            center = center,
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = (1f - rp) * 0.48f),
                            radius = radius * 0.72f,
                            center = center,
                            style = Stroke(width = 1.2.dp.toPx()),
                        )
                        // 2) Water ripple running along the rounded capsule border, only triggered by the click.
                        val fade = (1f - rp).coerceIn(0f, 1f)
                        drawPath(
                            path,
                            color = Color.White.copy(alpha = fade * 0.52f),
                            style = Stroke(width = (1.2f + 1.6f * rp).dp.toPx()),
                        )
                        val measure = PathMeasure()
                        measure.setPath(path, false)
                        val length = measure.length
                        if (length > 0f) {
                            val beads = 10
                            val swell = sin(PI * rp).toFloat()
                            for (i in 0 until beads) {
                                val t = ((i.toFloat() / beads + rp * 0.55f) % 1f + 1f) % 1f
                                val pos = measure.getPosition(t * length)
                                val beadAlpha = fade * (0.35f + 0.35f * (if (i % 2 == 0) 1f else 0.6f))
                                val beadRadius = (1.1f + 2.0f * swell * (if (i % 2 == 0) 1f else 0.65f)).dp.toPx()
                                drawCircle(
                                    color = Color.White.copy(alpha = beadAlpha),
                                    radius = beadRadius,
                                    center = pos,
                                )
                                drawCircle(
                                    color = Color.White.copy(alpha = beadAlpha * 0.35f),
                                    radius = beadRadius * 1.9f,
                                    center = pos,
                                )
                            }
                        }
                    }
                }
            }
        )
}

/** Liquid glass primary button with touch ripple + wavy border. */
@Composable
fun LiquidGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(50),
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) {
    if (LocalGlassStyle.current != AppearanceOptions.GLASS_LIQUID) {
        Button(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = shape,
            contentPadding = contentPadding,
            content = content,
        )
        return
    }
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val contentColor = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(shape)
            .background(primary.copy(alpha = if (enabled) 0.26f else 0.08f), shape)
            .liquidGlassLens(shape)
            .liquidGlassTouch(shape, enabled)
            .pressScale(enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
    }
}

/** Liquid glass container/card with wavy refraction edge; optional [onClick] adds touch ripple. */
@Composable
fun LiquidGlassContainer(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(50),
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val liquid = LocalGlassStyle.current == AppearanceOptions.GLASS_LIQUID
    if (!liquid) {
        Surface(
            modifier = modifier,
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
        ) {
            Box(content = content)
        }
        return
    }
    val surface = MaterialTheme.colorScheme.surfaceContainerLowest
    Box(
        modifier = modifier
            .clip(shape)
            .background(surface.copy(alpha = 0.34f), shape)
            .liquidGlassLens(shape)
            .then(
                if (onClick != null) Modifier
                    .liquidGlassTouch(shape)
                    .pressScale()
                    .clickable(onClick = onClick)
                else Modifier
            ),
        content = content,
    )
}

/** Liquid glass tag/capsule (primary = 标签容器, secondary = 次要标签). */
@Composable
fun LiquidGlassTag(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(50)
    if (LocalGlassStyle.current != AppearanceOptions.GLASS_LIQUID) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (primary) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
            modifier = modifier,
        ) {
            Text(
                text,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color = if (primary) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        return
    }
    val bg = if (primary) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
    val fg = if (primary) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Box(
        modifier = modifier
            .clip(shape)
            .background(bg.copy(alpha = 0.28f), shape)
            .liquidGlassLens(shape)
            .then(
                if (onClick != null) Modifier
                    .liquidGlassTouch(shape)
                    .pressScale()
                    .clickable(onClick = onClick)
                else Modifier.liquidGlassTouch(shape)
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}
