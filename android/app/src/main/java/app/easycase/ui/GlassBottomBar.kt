package app.easycase.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
            .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 10.dp)
    } else {
        Modifier.fillMaxWidth().navigationBarsPadding()
    }
    Box(modifier = outerModifier, contentAlignment = Alignment.BottomCenter) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (liquid) 66.dp else 70.dp)
                .shadow(if (liquid) 14.dp else 9.dp, shape, clip = false)
                .clip(shape)
                .then(
                    if (liquid) {
                        Modifier
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.White.copy(alpha = if (dark) 0.13f else 0.34f),
                                        Color.White.copy(alpha = if (dark) 0.04f else 0.10f),
                                    )
                                ),
                                shape,
                            )
                            .liquidGlassLens(shape)
                    } else {
                        Modifier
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
            val tabWidthPx = barWidthPx / tabs.size.coerceAtLeast(1)
            val indicatorWidthPx = with(density) { 66.dp.toPx() }
            val indicatorHeightPx = with(density) { 44.dp.toPx() }
            if (liquid) {
                val indicatorIndex = remember { Animatable(selectedIndex.toFloat()) }
                val stretch = remember { Animatable(0f) }
                val ripple = remember { Animatable(1f) }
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
                // Water ripple ring behind the selected droplet
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .width(66.dp)
                        .height(44.dp)
                        .graphicsLayer {
                            translationX = indicatorIndex.value * tabWidthPx + (tabWidthPx - indicatorWidthPx) / 2f
                            translationY = (barHeightPx - indicatorHeightPx) / 2f
                            val p = ripple.value
                            scaleX = 1f + p * 0.42f
                            scaleY = 1f + p * 0.18f
                            alpha = (1f - p) * if (dark) 0.35f else 0.45f
                        }
                        .clip(CircleShape)
                        .background(Color.White, CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape),
                )
                // Elliptical selected position (circle/ellipse) with spring stretch
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .width(66.dp)
                        .height(44.dp)
                        .graphicsLayer {
                            translationX = indicatorIndex.value * tabWidthPx + (tabWidthPx - indicatorWidthPx) / 2f
                            translationY = (barHeightPx - indicatorHeightPx) / 2f
                            scaleX = 1f + stretch.value * 0.32f
                            scaleY = 1f - stretch.value * 0.14f
                        }
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = if (dark) 0.30f else 0.68f),
                                    Color.White.copy(alpha = if (dark) 0.12f else 0.30f),
                                )
                            ),
                            CircleShape,
                        )
                        .border(1.2.dp, Color.White.copy(alpha = if (dark) 0.46f else 0.92f), CircleShape)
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
                            .clickable { onSelect(tab) },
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
