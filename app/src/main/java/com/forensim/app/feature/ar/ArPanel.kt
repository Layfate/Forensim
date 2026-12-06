package com.forensim.app.feature.ar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlin.math.roundToInt

/**
 * A HUD panel pinned to a point in the AR scene. [anchor] is that point on screen (pixels, from
 * the renderer); the panel sits beside it (or above / below it on a narrow screen), joined to it
 * by a leader line, and follows it smoothly as the phone moves. It holds still while a finger is
 * on it, so its controls are easy to use. When the point leaves the screen the panel stays where
 * it was. It appears with a holographic sweep, top to bottom.
 *
 * [onDismiss], when given, is called for a tap anywhere outside the panel.
 */
@Composable
internal fun ArAnchoredPanel(
    visible: Boolean,
    anchor: ScreenPoint?,
    onDismiss: (() -> Unit)?,
    modifier: Modifier = Modifier,
    width: Dp = 320.dp,
    topInset: Dp = 72.dp,
    bottomInset: Dp = 16.dp,
    accent: Color = HudCyan,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    var panelSize by remember { mutableStateOf(IntSize.Zero) }
    var held by remember { mutableStateOf(false) }
    var pinned by remember { mutableStateOf(anchor) }
    if (anchor != null && !held && anchor != pinned) pinned = anchor
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) { sweep.snapTo(0f); sweep.animateTo(1f, tween(480, easing = FastOutSlowInEasing)) }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val panelWidth = min(width, maxWidth - 24.dp)
        val maxPanelHeight = (maxHeight - topInset - bottomInset).coerceAtLeast(120.dp)
        val target = with(density) {
            val pw = if (panelSize.width > 0) panelSize.width.toFloat() else panelWidth.toPx()
            val ph = if (panelSize.height > 0) panelSize.height.toFloat() else 280.dp.toPx()
            val gap = 30.dp.toPx()
            val margin = 12.dp.toPx()
            val top = topInset.toPx()
            val bottom = h - bottomInset.toPx()
            val a = pinned
            val (x, y) = when {
                a == null -> (w - pw) / 2 to top
                a.x + gap + pw + margin <= w -> a.x + gap to a.y - ph / 2
                a.x - gap - pw >= margin -> a.x - gap - pw to a.y - ph / 2
                a.y - gap - ph >= top -> (w - pw) / 2 to a.y - gap - ph
                else -> (w - pw) / 2 to a.y + gap
            }
            IntOffset(
                x.coerceIn(margin, (w - pw - margin).coerceAtLeast(margin)).roundToInt(),
                y.coerceIn(top, (bottom - ph).coerceAtLeast(top)).roundToInt(),
            )
        }
        val pos by animateIntOffsetAsState(target, spring(stiffness = Spring.StiffnessMediumLow), label = "panel")

        if (visible && onDismiss != null) {
            Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss))
        }

        val origin = pinned?.takeIf { panelSize.width > 0 && panelSize.height > 0 }?.let {
            TransformOrigin(((it.x - pos.x) / panelSize.width).coerceIn(0f, 1f), ((it.y - pos.y) / panelSize.height).coerceIn(0f, 1f))
        } ?: TransformOrigin.Center
        AnimatedVisibility(visible, enter = fadeIn(tween(160)) + scaleIn(initialScale = 0.8f, transformOrigin = origin),
            exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.9f, transformOrigin = origin)) {
            Box(Modifier.fillMaxSize()) {
                // Leader line from the point in the scene to the nearest edge of the panel.
                anchor?.let { a ->
                    Canvas(Modifier.fillMaxSize()) {
                        val px = a.x.coerceIn(pos.x.toFloat(), (pos.x + panelSize.width).toFloat())
                        val py = a.y.coerceIn(pos.y.toFloat(), (pos.y + panelSize.height).toFloat())
                        val dot = Offset(a.x, a.y)
                        drawLine(accent.copy(alpha = 0.85f), dot, Offset(px, py), strokeWidth = 1.5.dp.toPx())
                        drawCircle(accent, radius = 3.5.dp.toPx(), center = dot)
                        drawCircle(accent.copy(alpha = 0.6f), radius = 9.dp.toPx(), center = dot, style = Stroke(1.dp.toPx()))
                    }
                }
                Column(
                    Modifier.offset { pos }
                        .width(panelWidth)
                        .heightIn(max = maxPanelHeight)
                        .onSizeChanged { panelSize = it }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                held = true
                                do {
                                    val e = awaitPointerEvent(PointerEventPass.Initial)
                                } while (e.changes.any { it.pressed })
                                held = false
                            }
                        }
                        // Taps on the panel itself don't dismiss it.
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                        .drawWithContent {
                            val s = sweep.value
                            val edge = size.height * s
                            clipRect(bottom = edge) { this@drawWithContent.drawContent() }
                            if (s < 1f) {
                                drawRect(Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.35f)),
                                    startY = edge - 36.dp.toPx(), endY = edge),
                                    topLeft = Offset(0f, (edge - 36.dp.toPx()).coerceAtLeast(0f)),
                                    size = Size(size.width, minOf(36.dp.toPx(), edge)))
                                drawLine(accent, Offset(0f, edge), Offset(size.width, edge), strokeWidth = 2.dp.toPx())
                            }
                        }
                        .drawBehind { hudFrame() }
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
            }
        }
    }
}
