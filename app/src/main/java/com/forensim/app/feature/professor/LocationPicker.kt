package com.forensim.app.feature.professor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.forensim.app.core.designsystem.Accent
import com.forensim.app.core.designsystem.AccentChip
import com.forensim.app.core.designsystem.PhIcons
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.colors
import com.forensim.app.engine.scene.CaseLocation
import com.forensim.app.engine.scene.CaseLocations
import com.forensim.app.engine.scene.ScenarioTemplate
import kotlin.math.max
import kotlin.math.min

/** One line on what each room is like, for the location picker. */
private val locationBlurbs = mapOf(
    "residence" to "A family living room with a sofa, coffee table and TV. Good for break-ins and domestic cases.",
    "apartment" to "A larger flat with living, dining and sleeping areas in one open space.",
    "office" to "Desks, a meeting table and filing cabinets. Suits theft of documents or after-hours entry.",
    "store" to "Shelves, a counter and display tables. Typical for robbery and theft.",
    "warehouse" to "A wide storage floor with racks, crates and pallets. Room for a large, spread-out scene.",
    "hotel_room" to "A bed, bedside tables, a dresser and a room-service trolley.",
    "kitchen" to "Counters, an island, a fridge and a small table. A compact scene.",
    "garage" to "Workbench, tool chest and tyres. Good for tool marks and trace evidence.",
    "bar" to "A bar counter, high tables, a pool table and a jukebox.",
    "classroom" to "Rows of desks, the teacher's desk and a supply cabinet.",
)

/** Rendered picture of each room (Blender, from the same models as the 3D scene). */
private val locationPictures = mapOf(
    "residence" to com.forensim.app.R.drawable.location_residence,
    "apartment" to com.forensim.app.R.drawable.location_apartment,
    "office" to com.forensim.app.R.drawable.location_office,
    "store" to com.forensim.app.R.drawable.location_store,
    "warehouse" to com.forensim.app.R.drawable.location_warehouse,
    "hotel_room" to com.forensim.app.R.drawable.location_hotel_room,
    "kitchen" to com.forensim.app.R.drawable.location_kitchen,
    "garage" to com.forensim.app.R.drawable.location_garage,
    "bar" to com.forensim.app.R.drawable.location_bar,
    "classroom" to com.forensim.app.R.drawable.location_classroom,
)

/** The room's rendered picture on a dark backdrop; a drawing from its layout if there is no picture. */
@Composable
internal fun LocationPicture(loc: CaseLocation, modifier: Modifier = Modifier) {
    val res = locationPictures[loc.id]
    if (res == null) { RoomIllustration(loc.template, modifier); return }
    Box(modifier.background(Brush.verticalGradient(listOf(Color(0xFF151A22), Color(0xFF262D39)))), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(res),
            contentDescription = "Picture of the ${loc.label.lowercase()}",
            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().padding(4.dp),
        )
    }
}

internal fun CaseLocation.blurb(): String = locationBlurbs[id] ?: "Process the evidence in this room."

private fun hex(c: String, fallback: Color) = runCatching { Color(android.graphics.Color.parseColor(c)) }.getOrDefault(fallback)

/**
 * The room drawn as a cut-away 3D view from its real layout (size, colours, furniture, door), so
 * the professor sees the space students will walk into. Looks in from the south doorway: the
 * north and west walls stand behind the floor; furniture is drawn far to near.
 */
@Composable
internal fun RoomIllustration(template: ScenarioTemplate, modifier: Modifier = Modifier) {
    val room = template.room
    val floor = hex(room.floorColor, Color(0xFF4A3F35))
    val wall = hex(room.wallColor, Color(0xFF3A4558))
    val doorColor = Accent.AMBER.bright
    Canvas(modifier.background(Brush.verticalGradient(listOf(Color(0xFF151A22), Color(0xFF232A35))))) {
        val w = room.width
        val d = room.depth
        val wallH = min(room.height, 1.7f) // shorter than real so the room isn't hidden behind them
        val cos = 0.866f
        val sin = 0.5f
        fun raw(x: Float, z: Float, y: Float) = Offset((x - z) * cos, (x + z) * sin - y)
        // Fit the whole room (floor + wall tops) into the canvas with a margin.
        val pts = listOf(raw(0f, 0f, wallH), raw(w, 0f, wallH), raw(0f, d, wallH), raw(w, d, 0f), raw(w, 0f, 0f), raw(0f, d, 0f))
        val minX = pts.minOf { it.x }; val maxX = pts.maxOf { it.x }
        val minY = pts.minOf { it.y }; val maxY = pts.maxOf { it.y }
        val margin = size.minDimension * 0.08f
        val scale = min((size.width - 2 * margin) / (maxX - minX), (size.height - 2 * margin) / (maxY - minY))
        val ox = (size.width - (maxX - minX) * scale) / 2 - minX * scale
        val oy = (size.height - (maxY - minY) * scale) / 2 - minY * scale
        fun p(x: Float, z: Float, y: Float = 0f) = raw(x, z, y).let { Offset(it.x * scale + ox, it.y * scale + oy) }
        fun poly(color: Color, a: Offset, b: Offset, c: Offset, e: Offset) {
            val path = Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); lineTo(e.x, e.y); close() }
            drawPath(path, color)
        }

        // Floor with a faint 1 m grid.
        poly(floor, p(0f, 0f), p(w, 0f), p(w, d), p(0f, d))
        val grid = Color.Black.copy(alpha = 0.12f)
        for (i in 1 until w.toInt() + 1) if (i < w) drawLine(grid, p(i.toFloat(), 0f), p(i.toFloat(), d), 1f)
        for (j in 1 until d.toInt() + 1) if (j < d) drawLine(grid, p(0f, j.toFloat()), p(w, j.toFloat()), 1f)
        // Back walls: west (x = 0) darker, north (z = 0) lighter, with a skirting line.
        poly(lerp(wall, Color.Black, 0.25f), p(0f, 0f), p(0f, d), p(0f, d, wallH), p(0f, 0f, wallH))
        poly(lerp(wall, Color.White, 0.08f), p(0f, 0f), p(w, 0f), p(w, 0f, wallH), p(0f, 0f, wallH))
        drawLine(Color.Black.copy(alpha = 0.25f), p(0f, d), p(0f, 0f), 2f)
        drawLine(Color.Black.copy(alpha = 0.25f), p(0f, 0f), p(w, 0f), 2f)

        // Furniture boxes, far (small x + z) to near, so nearer pieces cover farther ones.
        template.furniture.sortedBy { it.x + it.z }.forEach { f ->
            val base = hex(f.color, Color(0xFF6B4E3D))
            val x0 = (f.x - f.w / 2).coerceIn(0f, w); val x1 = (f.x + f.w / 2).coerceIn(0f, w)
            val z0 = (f.z - f.d / 2).coerceIn(0f, d); val z1 = (f.z + f.d / 2).coerceIn(0f, d)
            val h = max(f.h, 0.04f)
            // Soft shadow on the floor.
            poly(Color.Black.copy(alpha = 0.22f), p(x0 + 0.08f, z0 + 0.08f), p(x1 + 0.12f, z0 + 0.08f), p(x1 + 0.12f, z1 + 0.12f), p(x0 + 0.08f, z1 + 0.12f))
            poly(lerp(base, Color.Black, 0.35f), p(x0, z1), p(x1, z1), p(x1, z1, h), p(x0, z1, h))   // south face
            poly(lerp(base, Color.Black, 0.18f), p(x1, z0), p(x1, z1), p(x1, z1, h), p(x1, z0, h))   // east face
            poly(lerp(base, Color.White, 0.12f), p(x0, z0, h), p(x1, z0, h), p(x1, z1, h), p(x0, z1, h)) // top
        }

        // The doorway on the near (south) edge: where students enter.
        val dw = template.door
        if (dw.wall == "south") {
            drawDoor(p(dw.offset - dw.width / 2, d), p(dw.offset + dw.width / 2, d), doorColor)
        } else if (dw.wall == "north") {
            drawDoor(p(dw.offset - dw.width / 2, 0f), p(dw.offset + dw.width / 2, 0f), doorColor)
        }
    }
}

private fun DrawScope.drawDoor(a: Offset, b: Offset, color: Color) {
    drawLine(color, a, b, strokeWidth = 7f, cap = StrokeCap.Round)
    val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2)
    drawCircle(color, radius = 5f, center = mid + Offset(0f, 12f))
    drawCircle(color.copy(alpha = 0.35f), radius = 10f, center = mid + Offset(0f, 12f), style = Stroke(2f))
}

/** The Location field on Generate a case: the chosen room's picture, name and a Change button. */
@Composable
internal fun LocationField(location: CaseLocation, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Location: ${location.label}. Tap to choose another." },
    ) {
        Column {
            Box {
                LocationPicture(location, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.55f), contentColor = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.sm)) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(PhIcons.CubeFocus, contentDescription = null, modifier = Modifier.size(14.dp))
                        Text("${location.template.room.width.toInt()} × ${location.template.room.depth.toInt()} m", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Row(Modifier.padding(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(location.label, style = MaterialTheme.typography.titleMedium)
                    Text(location.blurb(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.size(Spacing.sm))
                AccentChip("Change", Accent.INDIGO)
            }
        }
    }
}

/** Pop-up list of every location, each with its room picture, to choose where the case happens. */
@Composable
internal fun LocationPickerDialog(selected: CaseLocation, onPick: (CaseLocation) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = 720.dp),
        ) {
            Column {
                Row(Modifier.padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.md, bottom = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Choose a location", style = MaterialTheme.typography.titleLarge)
                        Text("Each picture shows the room as students will see it in 3D, with its real furniture. Students enter from the front.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                LazyColumn(
                    Modifier.fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    items(CaseLocations.all, key = { it.id }) { loc -> LocationOption(loc, loc.id == selected.id) { onPick(loc) } }
                }
            }
        }
    }
}

@Composable
private fun LocationOption(loc: CaseLocation, isSelected: Boolean, onClick: () -> Unit) {
    val accent = Accent.INDIGO.colors()
    val furniture = remember(loc.id) { loc.template.furniture.map { it.displayName }.distinct() }
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = if (isSelected) accent.card else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) accent.content else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().semantics { this.selected = isSelected },
    ) {
        Column {
            Box {
                LocationPicture(loc, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)))
                if (isSelected) Surface(shape = CircleShape, color = accent.content, contentColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.sm)) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(PhIcons.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                        Text("Selected", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Column(Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(loc.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text("${loc.template.room.width.toInt()} × ${loc.template.room.depth.toInt()} m", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(loc.blurb(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (furniture.isNotEmpty()) Text("In the room: " + furniture.take(6).joinToString(", "),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}
