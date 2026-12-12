package com.forensim.app.feature.simulation

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.forensim.app.core.designsystem.ForensimTheme
import com.forensim.app.core.designsystem.LocalReducedMotion
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.engine.PhotoFraming
import com.forensim.app.engine.PhotoHud
import com.forensim.app.engine.ShotKind
import com.forensim.app.engine.ShotResult
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** The HUD is always dark, so the viewfinder uses fixed light-on-dark colours. */
private val GOOD = Color(0xFF4ADE80)
private val FAIR = Color(0xFFFBBF24)

/**
 * Camera viewfinder over the 3D scene. Drag to aim, pinch (or the slider / zoom chips) to zoom,
 * shutter to take the photo. Live framing advice is shown only when [PhotoHud.framing] is set
 * (practice and training); graded cases get a plain viewfinder.
 */
@Composable
internal fun PhotoViewfinder(
    photo: PhotoHud,
    zoom: Float,
    onZoom: (Float) -> Unit,
    onLook: (dx: Float, dy: Float) -> Unit,
    shutterEnabled: Boolean,
    onShutter: () -> Unit,
    onClose: () -> Unit,
    leftHanded: Boolean,
    modifier: Modifier = Modifier,
) {
    val framing = photo.framing
    val tint = when {
        framing == null -> Color.White
        framing.good -> GOOD
        framing.usable -> FAIR
        else -> Color.White
    }
    val currentZoom by rememberUpdatedState(zoom)
    Box(modifier.fillMaxSize()) {
        // Gestures over the whole view: one finger aims, two fingers zoom.
        Box(Modifier.fillMaxSize()
            .semantics { contentDescription = "Camera viewfinder. Drag to aim, pinch to zoom." }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoomChange, _ ->
                    onLook(pan.x, pan.y)
                    if (zoomChange != 1f) onZoom((currentZoom * zoomChange).coerceIn(PhotoFraming.MIN_ZOOM, PhotoFraming.MAX_ZOOM))
                }
            })

        // Frame: darkened edges, corner brackets, rule-of-thirds grid and the focus brackets.
        Canvas(Modifier.fillMaxSize()) {
            val edge = 20.dp.toPx()
            drawRect(Color.Black.copy(alpha = 0.35f), size = Size(size.width, edge))
            drawRect(Color.Black.copy(alpha = 0.35f), topLeft = Offset(0f, size.height - edge), size = Size(size.width, edge))
            val grid = Color.White.copy(alpha = 0.22f)
            for (i in 1..2) {
                val x = size.width * i / 3f
                val y = size.height * i / 3f
                drawLine(grid, Offset(x, edge), Offset(x, size.height - edge), 1.dp.toPx())
                drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }
            val inset = 28.dp.toPx(); val arm = 28.dp.toPx(); val w = 3.dp.toPx()
            val white = Color.White.copy(alpha = 0.85f)
            fun corner(x: Float, y: Float, sx: Float, sy: Float) {
                drawLine(white, Offset(x, y), Offset(x + arm * sx, y), w)
                drawLine(white, Offset(x, y), Offset(x, y + arm * sy), w)
            }
            corner(inset, inset, 1f, 1f); corner(size.width - inset, inset, -1f, 1f)
            corner(inset, size.height - inset, 1f, -1f); corner(size.width - inset, size.height - inset, -1f, -1f)
            // Focus brackets in the centre: green when well framed, amber when usable.
            val half = minOf(size.width, size.height) * 0.16f
            val c = center
            val fa = half * 0.4f
            for ((sx, sy) in listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f)) {
                val x = c.x + half * sx; val y = c.y + half * sy
                drawLine(Color.Black.copy(alpha = 0.4f), Offset(x, y), Offset(x - fa * sx, y), w + 2.dp.toPx())
                drawLine(Color.Black.copy(alpha = 0.4f), Offset(x, y), Offset(x, y - fa * sy), w + 2.dp.toPx())
                drawLine(tint, Offset(x, y), Offset(x - fa * sx, y), w)
                drawLine(tint, Offset(x, y), Offset(x, y - fa * sy), w)
            }
            drawCircle(tint, radius = 2.5.dp.toPx(), center = c)
        }

        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(Spacing.sm)) {
            // Top: close, what is being photographed, zoom readout.
            Surface(onClick = onClose, color = ForensimTheme.colors.hudScrim, contentColor = ForensimTheme.colors.onHud, shape = CircleShape,
                modifier = Modifier.align(Alignment.TopStart).size(Spacing.touchTarget).semantics { contentDescription = "Close camera" }) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Close, contentDescription = null) }
            }
            Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(color = ForensimTheme.colors.hudScrim, contentColor = ForensimTheme.colors.onHud, shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(Color(0xFFFF5A5A), CircleShape))
                        Spacer(Modifier.width(8.dp))
                        Text("${photo.label} · ${photo.kind.label}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
                framing?.let { f ->
                    val text = f.issues.firstOrNull()?.hint ?: "Good framing. Take the photo."
                    Surface(color = Color.Black.copy(alpha = 0.55f), contentColor = if (f.good) GOOD else if (f.usable) FAIR else Color.White,
                        shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, tint.copy(alpha = 0.6f)),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                    }
                }
            }
            Surface(color = ForensimTheme.colors.hudScrim, contentColor = ForensimTheme.colors.onHud, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.align(Alignment.TopEnd)) {
                Text("%.1f×".format(zoom), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
            }

            // Shutter on the thumb side.
            ShutterButton(enabled = shutterEnabled, ring = tint, onClick = onShutter,
                modifier = Modifier.align(if (leftHanded) Alignment.CenterStart else Alignment.CenterEnd))

            // Bottom: zoom presets and slider.
            Surface(color = ForensimTheme.colors.hudScrim, contentColor = ForensimTheme.colors.onHud, shape = RoundedCornerShape(16.dp),
                modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = 420.dp)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1f, 2f, 4f, 8f).forEach { z ->
                            val on = (zoom - z) in -0.05f..0.05f
                            Surface(onClick = { onZoom(z) }, shape = CircleShape,
                                color = if (on) Color.White else Color.White.copy(alpha = 0.12f),
                                contentColor = if (on) Color.Black else Color.White,
                                modifier = Modifier.size(width = 44.dp, height = 32.dp).semantics { contentDescription = "Zoom ${z.roundToInt()} times" }) {
                                Box(contentAlignment = Alignment.Center) { Text("${z.roundToInt()}×", style = MaterialTheme.typography.labelMedium) }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.ZoomOut, contentDescription = null, modifier = Modifier.size(18.dp))
                        Slider(
                            value = zoom, onValueChange = onZoom, valueRange = PhotoFraming.MIN_ZOOM..PhotoFraming.MAX_ZOOM,
                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White,
                                inactiveTrackColor = Color.White.copy(alpha = 0.25f)),
                            modifier = Modifier.width(240.dp).semantics { contentDescription = "Zoom" },
                        )
                        Icon(Icons.Outlined.ZoomIn, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ShutterButton(enabled: Boolean, ring: Color, onClick: () -> Unit, modifier: Modifier) {
    Surface(onClick = onClick, enabled = enabled, shape = CircleShape, color = Color.Transparent,
        modifier = modifier.size(80.dp).semantics { contentDescription = "Take photo" }) {
        Box(Modifier.fillMaxSize().border(4.dp, ring, CircleShape).padding(8.dp)) {
            Box(Modifier.fillMaxSize().background(if (enabled) Color.White else Color.White.copy(alpha = 0.4f), CircleShape))
        }
    }
}

/** White flash over the screen when the shutter fires. [trigger] changes on each press. */
@Composable
internal fun ShutterFlash(trigger: Int) {
    val alpha = remember { Animatable(0f) }
    val reduced = LocalReducedMotion.current
    LaunchedEffect(trigger) {
        if (trigger == 0) return@LaunchedEffect
        alpha.snapTo(if (reduced) 0.35f else 0.85f)
        alpha.animateTo(0f, tween(if (reduced) 120 else 320))
    }
    if (alpha.value > 0f) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = alpha.value)))
}

/**
 * The photo just taken, shown like a print for a few seconds: the captured image, its photo number,
 * what it shows and how good the framing was. Tap to dismiss.
 */
@Composable
internal fun PhotoPrint(shot: ShotResult?, image: ByteArray?, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf<ShotResult?>(null) }
    LaunchedEffect(shot?.id) {
        if (shot != null && shot.recorded) { shown = shot; delay(3500); shown = null }
    }
    val reduced = LocalReducedMotion.current
    AnimatedVisibility(shown != null, modifier = modifier,
        enter = if (reduced) fadeIn() else fadeIn() + scaleIn(initialScale = 0.85f),
        exit = fadeOut()) {
        val s = shown ?: return@AnimatedVisibility
        val bitmap = remember(image) { image?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() } }
        Surface(onClick = { shown = null }, color = Color(0xFFF7F5F0), contentColor = Color(0xFF1A1A1A), shape = RoundedCornerShape(4.dp),
            shadowElevation = 8.dp, modifier = Modifier.width(240.dp).rotate(if (reduced) 0f else -2.5f)
                .semantics { contentDescription = "Photo ${s.photoNumber} taken: ${s.label}, ${s.kind.label}. Tap to dismiss." }) {
            Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 10.dp)) {
                if (bitmap != null) {
                    Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                } else {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color(0xFF2A2A2A)))
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Photo ${s.photoNumber}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    val good = s.quality == "good"
                    Surface(color = if (good) Color(0xFFDCF5E3) else Color(0xFFFFF1D6), contentColor = if (good) Color(0xFF14632F) else Color(0xFF7A4A00),
                        shape = RoundedCornerShape(8.dp)) {
                        Text(if (good) "Well framed" else "Usable", style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
                Text("${s.label} · ${when (s.kind) { ShotKind.SCENE -> "scene overview"; ShotKind.OVERALL -> "in context"; ShotKind.SCALE -> "close-up with scale" }}", style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF555555))
                s.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFF7A4A00), modifier = Modifier.padding(top = 2.dp)) }
            }
        }
    }
}
