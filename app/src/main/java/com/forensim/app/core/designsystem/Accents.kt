package com.forensim.app.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Card accents (2026-12): a small set of colours for cards, stat tiles and icon tiles, so screens
 * aren't grey-on-grey. The brand palette (maroon, neutrals) is unchanged; accents only tint
 * card washes, icons, small labels and numbers.
 *
 * Light: a pastel container with a deep shade for icons and text (AA on the container).
 * Dark: no solid dark tints (they look muddy); a bright accent over a 14% wash of itself on the
 * card colour, with a 30% accent border, like the class colours (see feature/classes/ClassColors).
 */
enum class Accent(internal val deep: Color, internal val pastel: Color, internal val bright: Color) {
    TEAL(Color(0xFF0F766E), Color(0xFFE3F5F2), Color(0xFF2DD4BF)),
    INDIGO(Color(0xFF4338CA), Color(0xFFEAEBFD), Color(0xFF818CF8)),
    AMBER(Color(0xFFB45309), Color(0xFFFFF3DC), Color(0xFFFBBF24)),
    ROSE(Color(0xFFBE123C), Color(0xFFFDE8EC), Color(0xFFFB7185)),
    EMERALD(Color(0xFF047857), Color(0xFFE2F7EE), Color(0xFF34D399)),
    VIOLET(Color(0xFF7E22CE), Color(0xFFF3E8FD), Color(0xFFC084FC)),
    SKY(Color(0xFF0369A1), Color(0xFFE2F2FC), Color(0xFF38BDF8)),
    MAROON(Color(0xFF74293B), Color(0xFFF8E6E9), Color(0xFFD08A99));

    companion object {
        /** Accents used in turn for rows of stats or lists, so neighbours always differ. */
        val cycle = listOf(TEAL, INDIGO, AMBER, ROSE, VIOLET, SKY, EMERALD)
        fun at(index: Int): Accent = cycle[Math.floorMod(index, cycle.size)]
        /** A stable accent for any key (e.g. a subject slug or a class id). */
        fun of(key: String): Accent = at(key.hashCode())
    }
}

@Immutable
data class AccentColors(
    /** Icon tile and chip background. */
    val container: Color,
    /** Icons, small labels and numbers on [container] or on the card. */
    val content: Color,
    /** Card background: a light wash of the accent. */
    val card: Color,
    val border: Color,
)

/** True when the current colour scheme is dark (works for the app's own theme picker too). */
@Composable
fun isDarkScheme(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f

@Composable
fun Accent.colors(): AccentColors {
    val base = MaterialTheme.colorScheme.surfaceContainer
    return if (isDarkScheme()) AccentColors(
        container = bright.copy(alpha = 0.18f).compositeOver(base),
        content = bright,
        card = bright.copy(alpha = 0.08f).compositeOver(base),
        border = bright.copy(alpha = 0.30f),
    ) else AccentColors(
        container = pastel,
        content = deep,
        card = pastel.copy(alpha = 0.55f).compositeOver(base),
        border = deep.copy(alpha = 0.18f),
    )
}

/** [IconTile] in an accent colour. */
@Composable
fun AccentIconTile(icon: ImageVector, accent: Accent, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val c = accent.colors()
    IconTile(icon, modifier, size = size, container = c.container, content = c.content)
}

/** A card tinted with an accent: washed background, accent border and a soft glow in the corner. */
@Composable
fun AccentCard(
    accent: Accent,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(Spacing.md),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = accent.colors()
    ForensimCard(modifier = modifier, onClick = onClick, contentPadding = PaddingValues(0.dp),
        containerColor = c.card, borderColor = c.border) {
        Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(c.container.copy(alpha = 0.55f), Color.Transparent)))) {
            Column(Modifier.padding(contentPadding), content = content)
        }
    }
}

/** Small rounded label in an accent colour (role, question type, category). */
@Composable
fun AccentChip(text: String, accent: Accent, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val c = accent.colors()
    Surface(modifier, shape = CircleShape, color = c.container) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = c.content, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(text, style = MaterialTheme.typography.labelMedium, color = c.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Big-number tile in an accent colour, with an optional icon. */
@Composable
fun AccentStatTile(label: String, value: String, accent: Accent, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val c = accent.colors()
    ForensimCard(modifier = modifier, containerColor = c.card, borderColor = c.border) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (icon != null) Icon(icon, contentDescription = null, tint = c.content, modifier = Modifier.size(16.dp))
            else Box(Modifier.size(8.dp).clip(CircleShape).background(c.content))
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(value, style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = TabularNumbers), color = c.content)
    }
}

/** Thin accent bar, e.g. along the top of a section. */
@Composable
fun AccentBar(accent: Accent, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(accent.colors().content))
}

/** Grey icon tile for lists where colour would be noise (quizzes, admin rows). */
@Composable
fun NeutralIconTile(icon: ImageVector, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    IconTile(icon, modifier, size = size, container = MaterialTheme.colorScheme.surfaceContainerHighest,
        content = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Grey label chip, the quiet counterpart of [AccentChip]. */
@Composable
fun NeutralChip(text: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
        Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}
