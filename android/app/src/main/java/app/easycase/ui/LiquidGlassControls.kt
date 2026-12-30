package app.easycase.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.easycase.core.AppearanceOptions
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * App switch. In liquid glass mode the track and thumb are transparent glass edges and toggling
 * stretches the thumb like a small water droplet with an expanding ripple ring.
 */
@Composable
fun LiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (LocalGlassStyle.current != AppearanceOptions.GLASS_LIQUID) {
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled, modifier = modifier)
        return
    }
    val animations = LocalAnimationsEnabled.current
    val progress = remember { Animatable(if (checked) 1f else 0f) }
    val stretch = remember { Animatable(0f) }
    val ripple = remember { Animatable(1f) }
    var dragValue by remember { mutableStateOf<Float?>(null) }
    var dragging by remember { mutableStateOf(false) }
    val dragScope = rememberCoroutineScope()
    val travelPx = with(LocalDensity.current) { 22.dp.toPx() }
    val primary = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(50)
    LaunchedEffect(checked, animations) {
        if (!animations) {
            progress.snapTo(if (checked) 1f else 0f)
            stretch.snapTo(0f)
            ripple.snapTo(1f)
        } else {
            launch { progress.animateTo(if (checked) 1f else 0f, spring(dampingRatio = 0.56f, stiffness = 270f)) }
            launch {
                stretch.snapTo(0f)
                stretch.animateTo(1f, tween(105))
                stretch.animateTo(0f, spring(dampingRatio = 0.34f, stiffness = 175f))
            }
            launch {
                ripple.snapTo(0f)
                ripple.animateTo(1f, tween(440))
            }
        }
    }
    val width = 54.dp
    val height = 32.dp
    val thumb = 26.dp
    val pad = 3.dp
    val travel = 22.dp
    Box(
        modifier = modifier
            .size(width, height)
            .clip(shape)
            .background(primary.copy(alpha = if (checked) 0.34f else 0.05f), shape)
            .liquidGlassLens(shape)
            .clickable(
                enabled = enabled,
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { onCheckedChange(!checked) }
            .pointerInput(enabled, checked, travelPx) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragging = true
                        dragValue = if (checked) 1f else 0f
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragValue = ((dragValue ?: 0f) + dragAmount / travelPx).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        val v = dragValue
                        dragging = false
                        dragValue = null
                        val target = (v ?: if (checked) 1f else 0f) >= 0.5f
                        if (target != checked) {
                            onCheckedChange(target)
                        } else {
                            dragScope.launch {
                                progress.animateTo(if (target) 1f else 0f, spring(dampingRatio = 0.56f, stiffness = 270f))
                            }
                        }
                    },
                    onDragCancel = {
                        dragging = false
                        dragValue = null
                        dragScope.launch {
                            progress.animateTo(if (checked) 1f else 0f, spring(dampingRatio = 0.56f, stiffness = 270f))
                        }
                    },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val current = dragValue ?: progress.value
        // Expanding water ripple around the thumb while toggling.
        Box(
            modifier = Modifier
                .offset { IntOffset(pad.roundToPx() + (current * travel.toPx()).roundToInt(), 0) }
                .size(thumb)
                .graphicsLayer {
                    scaleX = 1f + ripple.value * 0.62f
                    scaleY = 1f + ripple.value * 0.30f
                    alpha = (1f - ripple.value) * 0.75f
                }
                .border(1.dp, primary.copy(alpha = 0.55f), CircleShape),
        )
        // Transparent glass droplet thumb with spring stretch.
        Box(
            modifier = Modifier
                .offset { IntOffset(pad.roundToPx() + (current * travel.toPx()).roundToInt(), 0) }
                .size(thumb)
                .graphicsLayer {
                    scaleX = if (dragging) 1.16f else 1f + stretch.value * 0.42f
                    scaleY = if (dragging) 0.92f else 1f - stretch.value * 0.24f
                }
                .clip(CircleShape)
                .background(primary.copy(alpha = if (checked) 0.26f else 0.04f), CircleShape)
                .liquidGlassLens(CircleShape),
        )
    }
}

/** Reusable liquid droplet highlight used for active items in the editor navigation. */
@Composable
fun LiquidDropletHighlight(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    tint: Color = MaterialTheme.colorScheme.primary,
) {
    val animations = LocalAnimationsEnabled.current
    val scale = remember { Animatable(if (animations) 0.72f else 1f) }
    val ripple = remember { Animatable(if (animations) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (animations) {
            launch { scale.animateTo(1f, spring(dampingRatio = 0.52f, stiffness = 260f)) }
            launch {
                ripple.snapTo(0f)
                ripple.animateTo(1f, tween(460))
            }
        }
    }
    Box(modifier) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = 1f + ripple.value * 0.24f
                    scaleY = 1f + ripple.value * 0.12f
                    alpha = (1f - ripple.value) * 0.45f
                }
                .border(1.dp, tint.copy(alpha = 0.55f), shape),
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
                .clip(shape)
                .liquidGlassLens(shape),
        )
    }
}

/** Liquid glass checkbox: transparent glass rounded square with a spring checkmark and water ripple. */
@Composable
fun LiquidGlassCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (LocalGlassStyle.current != AppearanceOptions.GLASS_LIQUID) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange, modifier = modifier, enabled = enabled)
        return
    }
    val animations = LocalAnimationsEnabled.current
    val primary = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(8.dp)
    val checkScale = remember { Animatable(if (checked) 1f else 0f) }
    val ripple = remember { Animatable(1f) }
    val stretch = remember { Animatable(0f) }
    LaunchedEffect(checked, animations) {
        if (!animations) {
            checkScale.snapTo(if (checked) 1f else 0f)
            ripple.snapTo(1f)
            stretch.snapTo(0f)
        } else {
            launch { checkScale.animateTo(if (checked) 1f else 0f, spring(dampingRatio = 0.48f, stiffness = 300f)) }
            launch {
                stretch.snapTo(0f)
                stretch.animateTo(1f, tween(100))
                stretch.animateTo(0f, spring(dampingRatio = 0.34f, stiffness = 180f))
            }
            launch {
                ripple.snapTo(0f)
                ripple.animateTo(1f, tween(430))
            }
        }
    }
    Box(
        modifier = modifier
            .size(24.dp)
            .graphicsLayer {
                scaleX = 1f + stretch.value * 0.16f
                scaleY = 1f - stretch.value * 0.10f
            }
            .clip(shape)
            .background(primary.copy(alpha = if (checked) 0.32f else 0.05f), shape)
            .liquidGlassLens(shape)
            .clickable(
                enabled = enabled,
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { onCheckedChange?.invoke(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = 1f + ripple.value * 0.38f
                    scaleY = 1f + ripple.value * 0.38f
                    alpha = (1f - ripple.value) * 0.65f
                }
                .border(1.dp, primary.copy(alpha = 0.65f), shape),
        )
        if (checkScale.value > 0.01f) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = "已勾选",
                tint = primary,
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer {
                        scaleX = checkScale.value
                        scaleY = checkScale.value
                        alpha = checkScale.value.coerceIn(0f, 1f)
                    },
            )
        }
    }
}
