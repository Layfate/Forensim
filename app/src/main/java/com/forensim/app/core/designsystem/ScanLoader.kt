package com.forensim.app.core.designsystem

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The loading mark: a fingerprint that traces itself ridge by ridge inside scanner corner brackets,
 * while a scan beam sweeps over it and lights up the ridges it passes. Drawn in Compose (not Lottie)
 * so it stays crisp at any size and follows the theme: neutral ink, with the brand colour only on the beam.
 * With Reduced motion on, it shows the finished print and no beam.
 */
@Composable
fun ScanLoader(modifier: Modifier = Modifier, size: Dp = 104.dp) {
    val reduced = LocalReducedMotion.current
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    val ridges = remember { fingerprintRidges() }
    val measure = remember { PathMeasure() }
    val scratch = remember { Path() }

    val transition = rememberInfiniteTransition(label = "scan")
    // One cycle: trace in (inner ridge first), hold, then wipe away and start again.
    val cycle by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "trace")
    val beam by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "beam")

    Canvas(modifier.size(size).clearAndSetSemantics { }) {
        scale(this.size.minDimension / UNITS, pivot = Offset.Zero) {
            corners(ink.copy(alpha = 0.30f))
            // The whole print stays faintly visible, so the shape reads even between cycles.
            ridges.forEach { drawPath(it.path, ink.copy(alpha = 0.10f), style = RIDGE) }
            if (reduced) {
                ridges.forEach { drawPath(it.path, ink.copy(alpha = 0.72f), style = RIDGE) }
                return@scale
            }
            fun traced(color: Color) = ridges.forEach { r ->
                val (from, to) = r.window(cycle)
                if (to <= from) return@forEach
                measure.setPath(r.path, false)
                scratch.reset()
                measure.getSegment(from * measure.length, to * measure.length, scratch, true)
                drawPath(scratch, color, style = RIDGE)
            }
            traced(ink.copy(alpha = 0.72f))

            val y = 10f + beam * 80f
            // Ridges inside the beam's band glow in the accent colour.
            clipRect(top = y - 6f, bottom = y + 6f) { traced(accent) }
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.14f), Color.Transparent), startY = y - 9f, endY = y + 9f),
                topLeft = Offset(12f, y - 9f), size = androidx.compose.ui.geometry.Size(76f, 18f),
            )
            drawLine(
                Brush.horizontalGradient(listOf(Color.Transparent, accent, accent, Color.Transparent), startX = 8f, endX = 92f),
                Offset(8f, y), Offset(92f, y), strokeWidth = 1.6f, cap = StrokeCap.Round,
            )
        }
    }
}

/** Drawing space: 100 x 100 units, scaled to the composable's size. */
private const val UNITS = 100f
private val RIDGE = Stroke(width = 2.6f, cap = StrokeCap.Round)

private class Ridge(val path: Path, val index: Int) {
    /** The traced part of this ridge (fractions of its length) at [cycle] 0..1. */
    fun window(cycle: Float): Pair<Float, Float> {
        val drawn = FastOutSlowInEasing.transform(((cycle - index * 0.05f) / 0.42f).coerceIn(0f, 1f))
        val wiped = FastOutSlowInEasing.transform(((cycle - 0.80f - index * 0.012f) / 0.16f).coerceIn(0f, 1f))
        return wiped to drawn
    }
}

/**
 * A loop-pattern print: nested ovals open towards the bottom, broken in a few places like real
 * ridges. Each entry is (radius, start angle, sweep) in degrees, 0 = 3 o'clock, clockwise.
 */
private fun fingerprintRidges(): List<Ridge> {
    val segments = listOf(
        listOf(Triple(5f, 180f, 270f)),
        listOf(Triple(10.5f, 150f, 300f)),
        listOf(Triple(16f, 165f, 215f), Triple(16f, 40f, 75f)),
        listOf(Triple(21.5f, 140f, 300f)),
        listOf(Triple(27f, 200f, 190f), Triple(27f, 50f, 60f), Triple(27f, 135f, 45f)),
        listOf(Triple(32.5f, 160f, 220f), Triple(32.5f, 35f, 30f)),
    )
    val cx = 50f
    val cy = 51f
    val stretch = 1.16f
    return segments.flatMapIndexed { i, parts ->
        parts.map { (r, start, sweep) ->
            Ridge(Path().apply { arcTo(Rect(cx - r, cy - r * stretch, cx + r, cy + r * stretch), start, sweep, true) }, i)
        }
    }
}

/** Scanner viewfinder corners. */
private fun DrawScope.corners(color: Color) {
    val inset = 3f
    val len = 15f
    val far = UNITS - inset
    val stroke = 2.2f
    listOf(
        Offset(inset, inset) to Offset(1f, 1f), Offset(far, inset) to Offset(-1f, 1f),
        Offset(inset, far) to Offset(1f, -1f), Offset(far, far) to Offset(-1f, -1f),
    ).forEach { (p, d) ->
        drawLine(color, p, Offset(p.x + d.x * len, p.y), stroke, StrokeCap.Round)
        drawLine(color, p, Offset(p.x, p.y + d.y * len), stroke, StrokeCap.Round)
    }
}
