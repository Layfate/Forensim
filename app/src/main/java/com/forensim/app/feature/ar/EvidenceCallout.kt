package com.forensim.app.feature.ar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.engine.scene.EvidenceType
import com.forensim.app.engine.scene.SpecimenCategory
import com.forensim.app.engine.scene.collectTip
import com.forensim.app.engine.scene.packagingTip
import kotlin.math.roundToInt

/** Forensic HUD colours for the AR overlay. */
internal val HudCyan = Color(0xFF3DE3F2)
internal val HudYellow = Color(0xFFF4DC3C)
internal val HudInk = Color(0xFF12161A)
internal val HudPanel = Color(0xF20A1419)
internal val HudMuted = Color(0xFF8FB3BA)

/**
 * The callout on the specimen in the camera/AR view: a pulsing ring on the item, a leader line,
 * and a yellow "INSPECT …" tag that follows it on screen. Tapping the tag calls [onOpen].
 * [point] is where the top of the specimen is (pixels, from the renderer); null hides it.
 * While the evidence file stands above the item ([open]), the tag moves below it and reads
 * "CLOSE FILE".
 */
@Composable
internal fun EvidenceCallout(point: ScreenPoint?, type: EvidenceType, onOpen: () -> Unit, modifier: Modifier = Modifier, open: Boolean = false) {
    val density = LocalDensity.current
    var labelSize by remember { mutableStateOf(IntSize.Zero) }
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "ring",
    )
    BoxWithConstraints(modifier.fillMaxSize()) {
        val p = point ?: return@BoxWithConstraints
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        with(density) {
            val margin = Spacing.md.toPx()
            // Keep clear of the top bar and the bottom panel.
            val top = 150.dp.toPx()
            val bottom = h - 230.dp.toPx()
            val lw = labelSize.width.toFloat()
            val lh = labelSize.height.toFloat()
            val reach = 44.dp.toPx()
            // Up and to the right of the item; to the left when there's no room on the right.
            val right = p.x + reach + lw + margin <= w
            val lx = (if (right) p.x + reach else p.x - reach - lw).coerceIn(margin, (w - lw - margin).coerceAtLeast(margin))
            // Above the item, or below it while the file card stands above it.
            val ly = (if (open) p.y + 56.dp.toPx() else p.y - 96.dp.toPx() - lh).coerceIn(top, bottom.coerceAtLeast(top))
            // The line meets the tag's corner nearest the item.
            val attach = Offset(if (right) lx else lx + lw, if (open) ly else ly + lh)
            val dot = Offset(p.x, p.y)

            Canvas(Modifier.fillMaxSize()) {
                // Pulsing ring and dot on the item.
                drawCircle(HudYellow.copy(alpha = 0.9f * (1f - pulse)), radius = 6.dp.toPx() + 16.dp.toPx() * pulse, center = dot,
                    style = Stroke(1.5.dp.toPx()))
                drawCircle(HudYellow, radius = 3.5.dp.toPx(), center = dot)
                // Leader line: up from the item, then across to the tag.
                val elbow = Offset(dot.x + (attach.x - dot.x) * 0.25f, attach.y)
                drawLine(HudYellow, dot, elbow, strokeWidth = 1.5.dp.toPx())
                drawLine(HudYellow, elbow, attach, strokeWidth = 1.5.dp.toPx())
            }

            Box(
                Modifier.offset { IntOffset(lx.roundToInt(), ly.roundToInt()) }
                    .onSizeChanged { labelSize = it }
                    .widthIn(max = 240.dp)
                    .drawBehind { tagFrame() }
                    .clickable(onClick = onOpen)
                    .semantics { role = Role.Button
                        contentDescription = if (open) "Close the evidence file" else "Inspect ${type.displayName}: open the evidence file" }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Text(if (open) "✕ CLOSE FILE" else "INSPECT ${type.displayName.uppercase()}", color = HudInk, fontWeight = FontWeight.Black,
                    fontSize = 16.sp, letterSpacing = 0.6.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Yellow tag with a thin dark inner line and corner ticks. */
internal fun DrawScope.tagFrame() {
    drawRect(HudYellow)
    val i = 3.dp.toPx()
    drawRect(HudInk.copy(alpha = 0.55f), topLeft = Offset(i, i), size = Size(size.width - 2 * i, size.height - 2 * i),
        style = Stroke(1.dp.toPx()))
    val t = 7.dp.toPx()
    val s = 1.5.dp.toPx()
    for ((x, y, dx, dy) in listOf(
        listOf(0f, 0f, 1f, 1f), listOf(size.width, 0f, -1f, 1f), listOf(0f, size.height, 1f, -1f), listOf(size.width, size.height, -1f, -1f),
    )) {
        drawLine(HudInk, Offset(x, y), Offset(x + t * dx, y), strokeWidth = s)
        drawLine(HudInk, Offset(x, y), Offset(x, y + t * dy), strokeWidth = s)
    }
}

/** Dark glass panel with a faint cyan outline and bright cyan corner brackets. */
internal fun DrawScope.hudFrame(fill: Color = HudPanel) {
    drawRect(fill)
    drawRect(HudCyan.copy(alpha = 0.35f), style = Stroke(1.dp.toPx()))
    val t = 22.dp.toPx()
    val s = 2.5.dp.toPx()
    for ((x, y, dx, dy) in listOf(
        listOf(0f, 0f, 1f, 1f), listOf(size.width, 0f, -1f, 1f), listOf(0f, size.height, 1f, -1f), listOf(size.width, size.height, -1f, -1f),
    )) {
        drawLine(HudCyan, Offset(x, y), Offset(x + t * dx, y), strokeWidth = s)
        drawLine(HudCyan, Offset(x, y), Offset(x, y + t * dy), strokeWidth = s)
    }
}

/**
 * Shows [type]'s evidence file as a hologram card in [renderer]'s scene (none when null), and
 * lets Back close it ([onClose]).
 */
@Composable
internal fun EvidenceFileInScene(renderer: SpecimenRenderer, type: EvidenceType?, onClose: () -> Unit) {
    androidx.activity.compose.BackHandler(enabled = type != null, onBack = onClose)
    androidx.compose.runtime.LaunchedEffect(renderer, type) {
        val art = type?.let { t -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { HoloCardArt.render(evidenceCardContent(t)) } }
        renderer.showFile(art)
    }
}

/**
 * The evidence file for [t], for the hologram card in the AR scene: what the item is, its
 * category and size, how to recognise it, and how to collect and package it.
 */
internal fun evidenceCardContent(t: EvidenceType) = HoloCardContent(
    title = t.displayName,
    kicker = "Evidence file · ${SpecimenCategory.of(t).label}",
    description = t.description,
    facts = listOf("Category" to SpecimenCategory.of(t).label, "Approx. size" to sizeText(t)),
    bullets = specimenFeatures[t].orEmpty(),
    notes = listOf(
        "Collect with: ${t.recommendedCollect.label}" to t.collectTip,
        "Package in: ${t.recommendedPackaging.joinToString(" or ") { it.label.lowercase() }}" to t.packagingTip,
    ),
)

@Composable
internal fun Caption(text: String) {
    Text(text.uppercase(), color = HudCyan.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
}

@Composable
internal fun Field(caption: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Caption(caption)
        Text(value, color = Color.White, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(2.dp))
        DashedRule()
    }
}

@Composable
internal fun DashedRule() {
    Canvas(Modifier.fillMaxWidth().height(1.dp)) {
        drawLine(HudCyan.copy(alpha = 0.35f), Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f)))
    }
}

/** "9 × 2 × 2 cm" from the specimen's real size (metres). */
private fun sizeText(t: EvidenceType): String {
    val (w, h, d) = t.size
    fun cm(v: Float) = if (v * 100 < 1f) "<1" else "%.0f".format(v * 100)
    return "${cm(w)} × ${cm(d)} × ${cm(h)} cm"
}
