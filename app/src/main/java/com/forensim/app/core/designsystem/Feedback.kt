package com.forensim.app.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** A short success message that slides in at the top of the screen (e.g. "Quiz published"). */
@Immutable
data class ToastData(
    val title: String,
    val body: String = "",
    val actionLabel: String? = null,
    /** Changes every time, so the same message shown twice still animates in again. */
    val id: Long = System.nanoTime(),
)

/**
 * Shows [toast] at the top of the parent Box for a few seconds, with a light haptic tick.
 * Tapping the action calls [onAction]; tapping elsewhere or waiting dismisses it.
 */
@Composable
fun BoxScope.SuccessToastHost(toast: ToastData?, onDismiss: () -> Unit, onAction: () -> Unit = {}) {
    var shown by remember { mutableStateOf<ToastData?>(null) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(toast?.id) {
        if (toast != null) {
            shown = toast
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            kotlinx.coroutines.delay(4_500)
            onDismiss()
        }
    }
    AnimatedVisibility(
        visible = toast != null,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
    ) {
        val t = shown ?: return@AnimatedVisibility
        val green = ForensimTheme.colors.success
        Surface(
            onClick = onDismiss,
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, green.copy(alpha = 0.45f)),
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().shadow(12.dp, RoundedCornerShape(18.dp))
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Row(Modifier.padding(horizontal = Spacing.md, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(green.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Icon(PhIcons.CheckCircle, contentDescription = null, tint = green, modifier = Modifier.size(24.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (t.body.isNotBlank()) Text(t.body, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                t.actionLabel?.let { label ->
                    TextButton(onClick = { onAction(); onDismiss() }) { Text(label) }
                }
            }
        }
    }
}

/**
 * Numbered square for an item in a sequence (lesson 1, 2, 3 ...). Muted with a lock when the
 * item is locked.
 */
@Composable
fun NumberBadge(number: Int, accent: Accent, modifier: Modifier = Modifier, locked: Boolean = false, size: androidx.compose.ui.unit.Dp = 44.dp) {
    val c = accent.colors()
    val cs = MaterialTheme.colorScheme
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(if (locked) cs.surfaceContainerHighest else c.container),
            contentAlignment = Alignment.Center) {
            Text(number.toString().padStart(2, '0'), style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = TabularNumbers),
                color = if (locked) cs.onSurfaceVariant else c.content)
        }
        if (locked) Box(
            Modifier.align(Alignment.BottomEnd).size(18.dp).clip(CircleShape).background(cs.surface).padding(2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(PhIcons.LockSimple, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(12.dp))
        }
    }
}

/**
 * Fixed-shape list card used for quizzes and lessons. The title always takes two lines and the
 * details one line, so every card in a list is the same height whatever the title length.
 * [tags] is an optional single row under the details (chips), and [highlight] outlines a card the
 * user just created.
 */
@Composable
fun ListItemCard(
    title: String,
    details: String,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    tags: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    highlight: Accent? = null,
    dimmed: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val hl = highlight?.colors()
    ForensimCard(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick, onLongClick = onLongClick, onLongClickLabel = onLongClickLabel,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Spacing.md, vertical = 12.dp),
        containerColor = hl?.card ?: cs.surfaceContainer,
        borderColor = hl?.content?.copy(alpha = 0.7f) ?: cs.outlineVariant,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            leading?.invoke()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (dimmed) cs.onSurfaceVariant else cs.onSurface)
                Text(details, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (tags != null) Row(
                    Modifier.padding(top = 4.dp).horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = tags,
                )
            }
            trailing?.invoke()
        }
    }
}
