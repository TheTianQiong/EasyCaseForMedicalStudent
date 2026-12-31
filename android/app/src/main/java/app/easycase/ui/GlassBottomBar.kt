package app.easycase.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.easycase.core.AppearanceOptions
import kotlinx.coroutines.launch

/**
 * Glass style bottom navigation.
 * - frosted: full-width slightly translucent frosted iOS tab bar with a subtle selected pill.
 * - liquid: floating capsule (long bar with fully rounded short edges); selected position is an
 *   animated ellipse that stretches/springs like a water droplet when switching tabs; the rim
 *   refracts and shifts in real time while the page is scrolled/swiped (LocalLiquidMotion).
 */
@Composable
fun GlassBottomBar(
    tabs: List<TabItem>,
    selected: Screen,
    glassStyle: String,
    animationsEnabled: Boolean,
    onSelect: (TabItem) -> Unit,
    onInteraction: (Boolean) -> Unit = {},
) {
    val liquid = glassStyle == AppearanceOptions.GLASS_LIQUID
    val dark = LocalAppDarkTheme.current
    val selectedIndex = tabs.indexOfFirst { it.screen == selected }.coerceAtLeast(0)
    val shape = if (liquid) RoundedCornerShape(50) else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val surface = MaterialTheme.colorScheme.surfaceContainerLowest
    val outerModifier = if (liquid) {
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            // Align capsule edges with the 16dp page card margins.
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 14.dp)
    } else {
        Modifier.fillMaxWidth().navigationBarsPadding()
    }
    val shadowColor = Color.Black.copy(alpha = if (dark) 0.68f else 0.30f)
    val indicatorIndex = remember { Animatable(selectedIndex.toFloat()) }
    val stretch = remember { Animatable(0f) }
    val ripple = remember { Animatable(1f) }
    var dragX by remember { mutableStateOf<Float?>(null) }
    var dragging by remember { mutableStateOf(false) }
    val dragScope = rememberCoroutineScope()
    LaunchedEffect(selectedIndex, animationsEnabled) {
        if (!animationsEnabled) {
            indicatorIndex.snapTo(selectedIndex.toFloat())
            stretch.snapTo(0f)
            ripple.snapTo(1f)
        } else {
            launch { indicatorIndex.animateTo(selectedIndex.toFloat(), spring(dampingRatio = 0.56f, stiffness = 280f)) }
            launch {
                stretch.snapTo(0f)
                stretch.animateTo(1f, tween(110, easing = FastOutSlowInEasing))
                stretch.animateTo(0f, spring(dampingRatio = 0.34f, stiffness = 170f))
            }
            launch {
                ripple.snapTo(0f)
                ripple.animateTo(1f, tween(460, easing = FastOutSlowInEasing))
            }
        }
    }
    Box(
        modifier = outerModifier.pointerInput(liquid) {
            if (!liquid) return@pointerInput
            awaitPointerEventScope {
                while (true) {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    onInteraction(true)
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.none { it.pressed }) break
                        }
                    } finally {
                        onInteraction(false)
                    }
                }
            }
        },
        contentAlignment = Alignment.BottomCenter,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (liquid) 66.dp else 70.dp)
                .then(
                    if (liquid) Modifier.pointerInput(liquid, selected, tabs) {
                        val pad = 6.dp.toPx()
                        val gap = 2.dp.toPx()
                        val count = tabs.size.coerceAtLeast(1)
                        val tw = ((size.width - pad * 2f - gap * (count - 1)) / count).coerceAtLeast(1f)
                        fun nearestIndex(x: Float): Int {
                            val raw = ((x - pad) / (tw + gap)).toInt()
                            return raw.coerceIn(0, count - 1)
                        }
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                dragging = true
                                dragX = offset.x.coerceIn(pad, size.width - pad)
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                dragX = ((dragX ?: change.position.x) + dragAmount).coerceIn(pad, size.width - pad)
                            },
                            onDragEnd = {
                                val x = dragX
                                dragging = false
                                if (x != null) {
                                    val continuous = ((x - pad) / (tw + gap)).coerceIn(0f, (count - 1).toFloat())
                                    val idx = nearestIndex(x)
                                    val tab = tabs.getOrNull(idx)
                                    dragScope.launch {
                                        indicatorIndex.snapTo(continuous)
                                        dragX = null
                                        if (tab != null && tab.screen != selected) {
                                            onSelect(tab)
                                        } else {
                                            indicatorIndex.animateTo(selectedIndex.toFloat(), spring(dampingRatio = 0.5f, stiffness = 260f))
                                        }
                                    }
                                } else {
                                    dragX = null
                                }
                            },
                            onDragCancel = {
                                dragging = false
                                dragX = null
                                dragScope.launch {
                                    indicatorIndex.animateTo(selectedIndex.toFloat(), spring(dampingRatio = 0.5f, stiffness = 260f))
                                }
                            },
                        )
                    } else Modifier
                )
                .then(
                    if (liquid) {
                        // Floating Liquid Glass capsule: transparent interior + thin refracting edges.
                        // A soft, low-alpha shadow lifts it slightly above the page content.
                        Modifier
                            .shadow(8.dp, shape, clip = false, ambientColor = shadowColor, spotColor = shadowColor)
                            .clip(shape)
                            .liquidGlassLens(shape)
                    } else {
                        Modifier
                            .shadow(8.dp, shape, clip = false, ambientColor = shadowColor, spotColor = shadowColor)
                            .clip(shape)
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        surface.copy(alpha = if (dark) 0.78f else 0.86f),
                                        surface.copy(alpha = if (dark) 0.60f else 0.68f),
                                    )
                                ),
                                shape,
                            )
                            .border(
                                BorderStroke(1.dp, Color.White.copy(alpha = if (dark) 0.20f else 0.72f)),
                                shape,
                            )
                    }
                ),
        ) {
            val density = LocalDensity.current
            val barWidthPx = constraints.maxWidth.toFloat()
            val barHeightPx = constraints.maxHeight.toFloat()
            val tabCount = tabs.size.coerceAtLeast(1)
            // Must match the Row below: 6dp horizontal padding and 2dp spacing between tab slots.
            val rowPaddingPx = with(density) { 6.dp.toPx() }
            val rowGapPx = with(density) { 2.dp.toPx() }
            val tabWidthPx = ((barWidthPx - rowPaddingPx * 2f - rowGapPx * (tabCount - 1)) / tabCount).coerceAtLeast(0f)
            val indicatorWidthPx = with(density) { 84.dp.toPx() }
            val indicatorHeightPx = with(density) { 56.dp.toPx() }
            if (liquid) {
                val baseDropletX = { rowPaddingPx + indicatorIndex.value * (tabWidthPx + rowGapPx) + tabWidthPx / 2f - indicatorWidthPx / 2f }
                // Water ripple ring behind the selected droplet
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .width(84.dp)
                        .height(56.dp)
                        .graphicsLayer {
                            translationX = dragX?.let { (it - indicatorWidthPx / 2f).coerceIn(rowPaddingPx, barWidthPx - rowPaddingPx - indicatorWidthPx) } ?: baseDropletX()
                            translationY = (barHeightPx - indicatorHeightPx) / 2f
                            val p = ripple.value
                            scaleX = 1f + p * 0.36f
                            scaleY = 1f + p * 0.16f
                            alpha = if (dragging) 0.30f else (1f - p) * if (dark) 0.30f else 0.38f
                        }
                        .border(1.dp, Color.White.copy(alpha = if (dark) 0.45f else 0.60f), CircleShape),
                )
                // Elliptical selected position (circle/ellipse) with spring stretch
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .width(84.dp)
                        .height(56.dp)
                        .graphicsLayer {
                            translationX = dragX?.let { (it - indicatorWidthPx / 2f).coerceIn(rowPaddingPx, barWidthPx - rowPaddingPx - indicatorWidthPx) } ?: baseDropletX()
                            translationY = (barHeightPx - indicatorHeightPx) / 2f
                            scaleX = if (dragging) 1.18f else 1f + stretch.value * 0.26f
                            scaleY = if (dragging) 0.90f else 1f - stretch.value * 0.12f
                        }
                        .clip(CircleShape)
                        .liquidGlassLens(CircleShape),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (liquid) 6.dp else 6.dp, vertical = if (liquid) 7.dp else 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                tabs.forEachIndexed { index, tab ->
                    val tabSelected = index == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .then(
                                if (!liquid) {
                                    Modifier.background(
                                        if (tabSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (dark) 0.42f else 0.50f)
                                        else Color.Transparent,
                                        RoundedCornerShape(50),
                                    )
                                } else Modifier
                            )
                            .pressScale()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onSelect(tab) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                tab.icon,
                                contentDescription = tab.label,
                                tint = if (tabSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(if (liquid) 21.dp else 22.dp),
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                tab.label,
                                fontSize = if (liquid) 10.sp else 11.sp,
                                fontWeight = if (tabSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (tabSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}
