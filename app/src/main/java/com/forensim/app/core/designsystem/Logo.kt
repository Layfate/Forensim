package com.forensim.app.core.designsystem

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forensim.app.R

/**
 * The ForenSim mark, shaped like a profile avatar. Dark theme: white detective in a dark circle.
 * Light theme: black detective in a white circle. A faint hairline ring keeps the circle from
 * melting into the page in either theme.
 */
@Composable
fun ForensimMark(size: Dp, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val darkTheme = cs.background.luminance() < 0.5f
    val ring = if (darkTheme) Modifier.border(1.dp, cs.outline.copy(alpha = 0.6f), CircleShape)
        else Modifier.border(1.dp, cs.outlineVariant, CircleShape)
    Image(
        painter = painterResource(if (darkTheme) R.drawable.forensim_badge_dark else R.drawable.forensim_badge_light),
        contentDescription = null,
        modifier = modifier.size(size).then(ring),
    )
}

/**
 * The launcher icon as a rounded tile (maroon gradient + detective), so the sign-in screens show
 * the same mark the user just tapped on the home screen. Built from the adaptive icon's layers:
 * the foreground is drawn on a 108-unit canvas with a 72-unit safe zone, so it is scaled 1.5x and
 * cropped by the tile, the same way the launcher does.
 */
@Composable
fun ForensimAppIcon(size: Dp, modifier: Modifier = Modifier) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(size * 0.24f)
    androidx.compose.foundation.layout.Box(
        modifier.size(size).clip(shape).clearAndSetSemantics { contentDescription = "ForenSim" },
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.ic_launcher_background), contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize())
        Image(painterResource(R.mipmap.ic_launcher_foreground), contentDescription = null,
            modifier = Modifier.requiredSize(size * 1.5f))
    }
}

/** Mark + wordmark. The wordmark colour follows the theme like the mark. */
@Composable
fun ForensimLogo(
    modifier: Modifier = Modifier,
    markSize: Dp = 40.dp,
    textStyle: TextStyle = MaterialTheme.typography.headlineMedium,
    color: Color = MaterialTheme.colorScheme.onBackground,
) {
    Row(modifier.clearAndSetSemantics { contentDescription = "ForenSim" }, verticalAlignment = Alignment.CenterVertically) {
        ForensimMark(markSize)
        Spacer(Modifier.width(markSize * 0.25f))
        Text("ForenSim", style = textStyle, color = color)
    }
}
