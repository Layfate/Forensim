package com.forensim.app.feature.classes

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forensim.app.core.designsystem.Tone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Banner colors for a class color: [deep] (bottom-left of the gradient, also the progress bar)
 * and [light] (top-right). Rich enough for white text in light and dark mode alike.
 */
data class BannerColors(val deep: Color, val light: Color)

fun bannerColors(color: ClassColor): BannerColors = when (color) {
    ClassColor.DEFAULT -> BannerColors(Color(0xFF7A2A3C), Color(0xFFC0707F)) // brand maroon
    ClassColor.RED -> BannerColors(Color(0xFFA3201C), Color(0xFFE0574C))
    ClassColor.ORANGE -> BannerColors(Color(0xFFB4420E), Color(0xFFEE8B3E))
    ClassColor.YELLOW -> BannerColors(Color(0xFF9E6400), Color(0xFFE0AA22))
    ClassColor.GREEN -> BannerColors(Color(0xFF16703A), Color(0xFF41AE69))
    ClassColor.TEAL -> BannerColors(Color(0xFF0C6963), Color(0xFF28AE9E))
    ClassColor.BLUE -> BannerColors(Color(0xFF1D4CB8), Color(0xFF5B8EEE))
    ClassColor.PURPLE -> BannerColors(Color(0xFF4931B0), Color(0xFF8A6DF0))
    ClassColor.PINK -> BannerColors(Color(0xFFA6134F), Color(0xFFE0508C))
    ClassColor.GRAY -> BannerColors(Color(0xFF383E48), Color(0xFF7B818B))
}

/** The line art over a banner; each class gets one, always the same for the same class. */
enum class BannerPattern {
    WAVES, GRID, PRINT, DOTS, CONTOURS;

    companion object {
        fun forKey(key: String): BannerPattern = entries[abs(key.hashCode() % entries.size)]
    }
}

/**
 * A class's banner: a gradient in its [color] with line art ([BannerPattern], picked by
 * [patternKey]) and a fine grain, or the professor's cover photo under a scrim when there is one.
 * Darker toward the bottom, so a white title there always reads. [content] sits on top.
 */
@Composable
fun ClassBanner(
    color: ClassColor,
    patternKey: String,
    coverPath: String?,
    modifier: Modifier = Modifier,
    height: Dp = 128.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = bannerColors(color)
    val pattern = BannerPattern.forKey(patternKey)
    val cover = rememberClassCover(coverPath)
    val seed = patternKey.hashCode()
    Box(modifier.fillMaxWidth().height(height).drawWithCache {
        val art = patternPath(pattern, size, density, seed)
        val line = Stroke(width = 1.dp.toPx())
        onDrawBehind {
            if (cover == null) {
                drawRect(Brush.linearGradient(listOf(colors.light, lerp(colors.light, colors.deep, 0.55f), colors.deep),
                    start = Offset(size.width, 0f), end = Offset(0f, size.height)))
                // Soft light from the top-right corner.
                drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.20f), Color.Transparent),
                    center = Offset(size.width * 0.9f, 0f), radius = size.width * 0.75f))
                drawPatternArt(pattern, art, line, size)
            }
        }
    }) {
        if (cover != null) {
            Image(cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        }
        // Shade toward the bottom for the title, then the grain.
        Box(Modifier.matchParentSize().drawWithCache {
            val grain = Random(seed xor 0x5f3759df)
            val count = (size.width * size.height / 70f).toInt().coerceAtMost(14_000)
            val light = ArrayList<Offset>(count / 2)
            val dark = ArrayList<Offset>(count / 2)
            repeat(count) {
                val o = Offset(grain.nextFloat() * size.width, grain.nextFloat() * size.height)
                if (grain.nextBoolean()) light += o else dark += o
            }
            val speck = 1.1.dp.toPx()
            val shade = Brush.verticalGradient(
                listOf(Color.Black.copy(alpha = if (cover != null) 0.25f else 0f), Color.Black.copy(alpha = if (cover != null) 0.62f else 0.30f)),
                startY = if (cover != null) 0f else size.height * 0.35f, endY = size.height)
            onDrawBehind {
                drawRect(shade)
                drawPoints(light, PointMode.Points, Color.White.copy(alpha = 0.13f), strokeWidth = speck)
                drawPoints(dark, PointMode.Points, Color.Black.copy(alpha = 0.16f), strokeWidth = speck)
            }
        })
        content()
    }
}

/** The pattern's lines, built once per banner size. */
private fun patternPath(pattern: BannerPattern, size: Size, density: Float, seed: Int): Path {
    val w = size.width
    val h = size.height
    val dp = density
    val rnd = Random(seed)
    val path = Path()
    when (pattern) {
        BannerPattern.WAVES -> {
            // Long flowing lines across the banner, slowly changing phase like silk.
            val lines = 16
            for (i in 0 until lines) {
                val y0 = -h * 0.2f + i * (h * 1.4f / lines)
                val steps = 40
                for (s in 0..steps) {
                    val x = w * s / steps
                    val t = x / w
                    val y = y0 + sin(t * 2.6 * PI + i * 0.38).toFloat() * h * 0.07f + t * h * 0.18f
                    if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
            }
        }
        BannerPattern.GRID -> {
            val step = 22f * dp
            var x = 0f
            while (x <= w) { path.moveTo(x, 0f); path.lineTo(x, h); x += step }
            var y = 0f
            while (y <= h) { path.moveTo(0f, y); path.lineTo(w, y); y += step }
        }
        BannerPattern.PRINT -> {
            // A fingerprint whorl: broken concentric ridges round a point near the right edge.
            val cx = w * (0.72f + rnd.nextFloat() * 0.12f)
            val cy = h * 0.45f
            var r = 6f * dp
            while (r < w * 0.55f) {
                val start = rnd.nextFloat() * 360f
                val sweep = 250f + rnd.nextFloat() * 90f
                path.addArc(androidx.compose.ui.geometry.Rect(cx - r * 1.25f, cy - r, cx + r * 1.25f, cy + r), start, sweep)
                r += 7f * dp
            }
        }
        BannerPattern.DOTS -> Unit // drawn as circles in drawPatternArt
        BannerPattern.CONTOURS -> {
            // Topographic lines round a point off the bottom-right corner.
            val cx = w * 1.02f
            val cy = h * 1.05f
            for (k in 1..18) {
                val base = k * 14f * dp
                val steps = 90
                for (s in 0..steps) {
                    val a = 2 * PI * s / steps
                    val wobble = 1f + 0.08f * sin(a * 3 + k * 0.7).toFloat() + 0.05f * cos(a * 5 + k * 1.3).toFloat()
                    val x = cx + cos(a).toFloat() * base * 1.3f * wobble
                    val y = cy + sin(a).toFloat() * base * wobble
                    if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
            }
        }
    }
    return path
}

private fun DrawScope.drawPatternArt(pattern: BannerPattern, art: Path, line: Stroke, size: Size) {
    val ink = Color.White.copy(alpha = 0.16f)
    when (pattern) {
        BannerPattern.DOTS -> {
            // Halftone: dots grow toward the top-right.
            val step = 13.dp.toPx()
            var y = step / 2
            while (y < size.height) {
                var x = step / 2
                while (x < size.width) {
                    val t = (x / size.width) * 0.7f + (1f - y / size.height) * 0.3f
                    drawCircle(ink, radius = 0.6.dp.toPx() + 2.6.dp.toPx() * t * t, center = Offset(x, y))
                    x += step
                }
                y += step
            }
        }
        BannerPattern.GRID -> {
            drawPath(art, Color.White.copy(alpha = 0.10f), style = line)
            // A couple of brighter frames, like marks on an evidence grid.
            val s = 22.dp.toPx()
            drawRect(Color.White.copy(alpha = 0.28f), topLeft = Offset(size.width - s * 5, s), size = Size(s * 3, s * 3), style = line)
            drawRect(Color.White.copy(alpha = 0.22f), topLeft = Offset(size.width - s * 3, s * 2), size = Size(s * 2, s * 2), style = line)
        }
        else -> drawPath(art, ink, style = line)
    }
}

/** Small dark tag on a banner: the section (e.g. "CRIM 3A"), in a typewriter face. */
@Composable
fun BannerTag(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp,
        letterSpacing = 0.5.sp, maxLines = 1,
        modifier = modifier.background(Color.Black.copy(alpha = 0.26f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp))
}

/** White pill on a banner (e.g. "Open", "2 requests") with a dot in the status's colour. */
@Composable
fun BannerPill(text: String, tone: Tone, modifier: Modifier = Modifier) {
    val dot = when (tone) {
        Tone.SUCCESS -> Color(0xFF16A34A)
        Tone.ATTENTION -> Color(0xFFD97706)
        Tone.ERROR -> Color(0xFFDC2626)
        Tone.PRIMARY -> Color(0xFF7A2A3C)
        Tone.NEUTRAL -> Color(0xFF6B7280)
    }
    Row(modifier.background(Color.White, CircleShape).padding(start = 9.dp, end = 11.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(7.dp).background(dot, CircleShape))
        Text(text, color = Color(0xFF1F1F22), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
