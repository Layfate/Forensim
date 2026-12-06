package com.forensim.app.feature.ar.bloodstain

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forensim.app.feature.ar.Caption
import com.forensim.app.feature.ar.DashedRule
import com.forensim.app.feature.ar.HudCyan
import com.forensim.app.feature.ar.HudInk
import com.forensim.app.feature.ar.HudMuted
import com.forensim.app.feature.ar.HudYellow
import com.forensim.app.feature.ar.tagFrame
import kotlin.math.abs

internal val HudGreen = Color(0xFF4BE38A)
private val HudRed = Color(0xFFFF6B6B)
private val Blood = Color(0xFF6B0710)
private val BloodEdge = Color(0xFF3E0308)

/** HUD button: a yellow tag when [primary], otherwise a cyan outline. */
@Composable
internal fun HudButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, primary: Boolean = true) {
    val shape = Modifier.heightIn(min = 46.dp)
    Box(
        modifier.then(shape)
            .then(if (primary) Modifier.drawBehind { if (enabled) tagFrame() else drawRect(HudMuted.copy(alpha = 0.25f)) }
            else Modifier.border(1.5.dp, if (enabled) HudCyan else HudMuted.copy(alpha = 0.4f)).background(Color.Black.copy(alpha = 0.35f)))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text.uppercase(), color = when {
            !enabled -> HudMuted
            primary -> HudInk
            else -> HudCyan
        }, fontWeight = FontWeight.Black, fontSize = 14.sp, letterSpacing = 0.8.sp, textAlign = TextAlign.Center)
    }
}

/** Yellow bracket box with an X. */
@Composable
internal fun HudClose(onClick: () -> Unit, description: String) {
    Box(
        Modifier.size(44.dp).drawBehind {
            val t = 9.dp.toPx(); val s = 2.dp.toPx()
            for ((x, y, dx, dy) in listOf(
                listOf(0f, 0f, 1f, 1f), listOf(size.width, 0f, -1f, 1f), listOf(0f, size.height, 1f, -1f), listOf(size.width, size.height, -1f, -1f),
            )) {
                drawLine(HudYellow, Offset(x, y), Offset(x + t * dx, y), strokeWidth = s)
                drawLine(HudYellow, Offset(x, y), Offset(x, y + t * dy), strokeWidth = s)
            }
        }.clickable(onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Outlined.Close, contentDescription = null, tint = HudYellow) }
}

@Composable
private fun PanelHeader(title: String, subtitle: String, onClose: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, color = HudCyan, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            Text(subtitle, color = HudMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
        }
        onClose?.let { HudClose(it, "Close") }
    }
}

/**
 * Measuring one stain: a magnified view with a millimetre grid and two pairs of caliper lines
 * (cyan for length, yellow for width) the student drags to the edges of the oval body; then which
 * way the drop travelled; then α = sin⁻¹(W ÷ L) worked out from their own numbers.
 */
@Composable
internal fun StainMeasureContent(stain: Stain, existing: StainMeasurement?, onSave: (StainMeasurement) -> Unit, onClose: () -> Unit) {
    // Caliper lines in mm from the centre of the oval body; they start off the edges on purpose.
    val cal = remember(stain.id) {
        if (existing != null) CaliperState(-existing.lengthMm / 2, existing.lengthMm / 2, -existing.widthMm / 2, existing.widthMm / 2)
        else CaliperState(-(stain.lengthMm / 2 + 2.5f), stain.lengthMm / 2 + 4f, -(stain.widthMm / 2 + 2f), stain.widthMm / 2 + 3f)
    }
    var travelRight by remember(stain.id) { mutableStateOf(existing?.travelRight) }
    val length = abs(cal[1] - cal[0])
    val width = abs(cal[3] - cal[2])
    val angle = BloodstainPattern.impactAngle(width, length)

    PanelHeader("STAIN ${stain.id}", "MEASURE · IMPACT ANGLE", onClose)
    Caption("Magnified · drag the lines to the edges of the oval")
    StainCaliper(stain, cal)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Readout("Length (L)", "%.1f mm".format(length), HudCyan, Modifier.weight(1f))
        Readout("Width (W)", "%.1f mm".format(width), HudYellow, Modifier.weight(1f))
    }
    Text("Measure the oval body only, not the tail or the small drop beyond it.", color = HudMuted, fontSize = 12.sp)
    DashedRule()
    Caption("Direction of travel")
    Text("Which way was the drop moving when it hit the wall?", color = Color.White, fontSize = 14.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Choice("◀  Left", travelRight == false, Modifier.weight(1f)) { travelRight = false }
        Choice("Right  ▶", travelRight == true, Modifier.weight(1f)) { travelRight = true }
    }
    DashedRule()
    Caption("Impact angle")
    Text(
        if (angle != null) "α = sin⁻¹(W ÷ L)\n  = sin⁻¹(%.1f ÷ %.1f)\n  = %.1f°".format(width, length, angle)
        else "The width can't be more than the length. Check your lines.",
        color = if (angle != null) Color.White else HudRed, fontFamily = FontFamily.Monospace, fontSize = 15.sp, lineHeight = 21.sp,
    )
    HudButton("Save measurement", enabled = angle != null && travelRight != null, modifier = Modifier.fillMaxWidth(),
        onClick = { onSave(StainMeasurement(length, width, travelRight ?: return@HudButton)) })
}

@Composable
private fun Readout(caption: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        Caption(caption)
        Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }
}

@Composable
internal fun Choice(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 46.dp)
            .border(1.5.dp, if (selected) HudYellow else HudCyan.copy(alpha = 0.45f))
            .background(if (selected) HudYellow.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (selected) HudYellow else Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, textAlign = TextAlign.Center) }
}

/** Caliper line positions in mm from the centre of the oval: 0, 1 the length lines (x), 2, 3 the width lines (y). */
internal class CaliperState(x1: Float, x2: Float, y1: Float, y2: Float) {
    private val v = listOf(mutableFloatStateOf(x1), mutableFloatStateOf(x2), mutableFloatStateOf(y1), mutableFloatStateOf(y2))
    operator fun get(i: Int): Float = v[i].floatValue
    operator fun set(i: Int, value: Float) { v[i].floatValue = value }
}

/** The magnified stain with the caliper lines the student drags. */
@Composable
private fun StainCaliper(stain: Stain, cal: CaliperState) {
    val shape = stain.shape()
    val sign = if (stain.tailRight) 1f else -1f
    val fieldMm = maxOf(stain.lengthMm + 2 * (shape.tailLengthMm + shape.satelliteGapMm + shape.satelliteMm) + 6f, 24f)
    var dragging by remember { mutableIntStateOf(-1) }
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(1.5f)
            .background(Color(0xFF0B171C))
            .border(1.dp, HudCyan.copy(alpha = 0.35f))
            .pointerInput(stain.id) {
                detectDragGestures(
                    onDragStart = { p ->
                        val scale = size.width / fieldMm
                        val cx = size.width / 2f - sign * shape.tailLengthMm / 2 * scale
                        val cy = size.height / 2f
                        val dist = listOf(abs(p.x - (cx + cal[0] * scale)), abs(p.x - (cx + cal[1] * scale)),
                            abs(p.y - (cy + cal[2] * scale)), abs(p.y - (cy + cal[3] * scale)))
                        val best = dist.indices.minBy { dist[it] }
                        dragging = if (dist[best] < 32.dp.toPx()) best else -1
                    },
                    onDragEnd = { dragging = -1 },
                    onDragCancel = { dragging = -1 },
                    onDrag = { change, delta ->
                        if (dragging < 0) return@detectDragGestures
                        change.consume()
                        val scale = size.width / fieldMm
                        val half = if (dragging < 2) fieldMm / 2 else fieldMm / 3
                        cal[dragging] = (cal[dragging] + (if (dragging < 2) delta.x else delta.y) / scale).coerceIn(-half, half)
                    },
                )
            },
    ) {
        val scale = size.width / fieldMm
        val cx = size.width / 2f - sign * shape.tailLengthMm / 2 * scale
        val cy = size.height / 2f
        // Millimetre grid, every fifth line brighter.
        var gx = cx - (cx / scale).toInt() * scale
        while (gx < size.width) {
            val idx = ((gx - cx) / scale).let { kotlin.math.round(it).toInt() }
            drawLine(HudCyan.copy(alpha = if (idx % 5 == 0) 0.18f else 0.07f), Offset(gx, 0f), Offset(gx, size.height), 1f)
            gx += scale
        }
        var gy = cy - (cy / scale).toInt() * scale
        while (gy < size.height) {
            val idx = ((gy - cy) / scale).let { kotlin.math.round(it).toInt() }
            drawLine(HudCyan.copy(alpha = if (idx % 5 == 0) 0.18f else 0.07f), Offset(0f, gy), Offset(size.width, gy), 1f)
            gy += scale
        }
        // The stain: oval body, tapering tail, satellite drop.
        val l = stain.lengthMm * scale
        val w = stain.widthMm * scale
        val tailStart = cx + sign * (l / 2 - w * 0.15f)
        val tailEnd = cx + sign * (l / 2 + shape.tailLengthMm * scale - w * 0.15f)
        val tw = shape.tailWidthMm * scale
        val tail = Path().apply {
            moveTo(tailStart, cy - w * 0.32f)
            quadraticTo(tailStart + sign * (tailEnd - tailStart).let { abs(it) } * 0.5f, cy - tw / 2, tailEnd, cy)
            quadraticTo(tailStart + sign * (tailEnd - tailStart).let { abs(it) } * 0.5f, cy + tw / 2, tailStart, cy + w * 0.32f)
            close()
        }
        drawPath(tail, Blood)
        drawOval(Blood, topLeft = Offset(cx - l / 2, cy - w / 2), size = Size(l, w))
        drawOval(BloodEdge, topLeft = Offset(cx - l / 2, cy - w / 2), size = Size(l, w), style = Stroke(1.5f))
        val satR = shape.satelliteMm * scale / 2
        drawCircle(Blood, satR, Offset(tailEnd + sign * (shape.satelliteGapMm * scale + satR), cy))
        // Calipers.
        val knob = 8.dp.toPx()
        for (i in 0..1) {
            val x = cx + cal[i] * scale
            drawLine(HudCyan, Offset(x, 0f), Offset(x, size.height), strokeWidth = if (dragging == i) 2.5.dp.toPx() else 1.5.dp.toPx())
            drawCircle(HudCyan, knob, Offset(x, size.height - knob - 4.dp.toPx()))
        }
        for (i in 2..3) {
            val y = cy + cal[i] * scale
            drawLine(HudYellow, Offset(0f, y), Offset(size.width, y), strokeWidth = if (dragging == i) 2.5.dp.toPx() else 1.5.dp.toPx())
            drawCircle(HudYellow, knob, Offset(size.width - knob - 4.dp.toPx(), y))
        }
    }
    Text("One small square = 1 mm", color = HudMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
}

/** The graded result, pinned to the area of origin in the scene. */
@Composable
internal fun StringingResultContent(result: StringingResult, onNewPattern: () -> Unit, onDone: () -> Unit) {
    PanelHeader("RESULTS", "BLOODSTAIN STRINGING · AREA OF ORIGIN", onClose = null)
    Row(verticalAlignment = Alignment.Bottom) {
        Text("${result.score}", color = if (result.score >= 75) HudGreen else if (result.score >= 50) HudYellow else HudRed,
            fontSize = 48.sp, fontWeight = FontWeight.Black)
        Text(" / 100", color = HudMuted, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
    }
    DashedRule()
    ScoreRow("Stain measurements", buildString {
        append("${result.measuredCount} stains · directions right ${result.directionsCorrect}/${result.measuredCount}")
        result.meanAngleError?.let { append(" · angles off by %.1f° on average".format(it)) }
    }, result.measurementPoints, StringingGrader.MEASUREMENT_MAX)
    ScoreRow("Area of convergence", "${result.convergenceErrorCm} cm from the true point", result.convergencePoints, StringingGrader.CONVERGENCE_MAX)
    ScoreRow("Area of origin", "You: ${result.userDistanceCm} cm out from the wall · actual: ${result.trueDistanceCm} cm",
        result.originPoints, StringingGrader.ORIGIN_MAX)
    ScoreRow("Interpretation", "You said ${result.answer.label.lowercase()} · it was ${result.correctPosition.label.lowercase()} " +
        "(source %.2f m above the floor)".format(result.trueHeightCm / 100f), result.interpretationPoints, StringingGrader.INTERPRETATION_MAX)
    result.tangentEstimateCm?.let {
        Text("Check: your own angles put the origin about $it cm from the wall (d × tan α, averaged over your stains).",
            color = Color.White, fontSize = 13.sp)
    }
    if (result.directionsCorrect < result.measuredCount) {
        Text("A stain's tail points the way the drop was travelling, away from the source. Reading it backwards sends that stain's line the wrong way.",
            color = HudYellow, fontSize = 13.sp)
    }
    Text("Green on the wall is the true convergence and origin. In real cases drops fly in curves, not straight lines, so stringing gives an area of origin, not an exact point.",
        color = HudMuted, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HudButton("New pattern", onClick = onNewPattern, modifier = Modifier.weight(1f))
        HudButton("Done", onClick = onDone, modifier = Modifier.weight(1f), primary = false)
    }
}

@Composable
private fun ScoreRow(label: String, detail: String, points: Int, max: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label.uppercase(), color = HudCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
            Text("$points/$max", color = if (points == max) HudGreen else if (points == 0) HudRed else HudYellow,
                fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        }
        Text(detail, color = Color.White, fontSize = 13.sp)
    }
}
