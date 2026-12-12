package com.forensim.app.engine

import com.forensim.app.engine.math.Aabb
import com.forensim.app.engine.math.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Scene photographs: [SCENE] is an overall view of the room as found (no item targeted); then, for
 * each item, [OVERALL] shows it in context with its marker and [SCALE] is a close-up with a scale.
 */
enum class ShotKind(val label: String) { SCENE("Scene overview"), OVERALL("Item in context"), SCALE("Close-up with scale") }

/** What the viewfinder is pointed at: the item, plus what must be in the same shot (marker or scale). */
data class PhotoSubject(
    val evidenceId: String,
    val kind: ShotKind,
    /** "Item 2 · Bloodstain" */
    val label: String,
    val item: Aabb,
    /** The marker (overall shot) or the scale (close-up); null when there is none to include. */
    val companion: Aabb?,
    val markerNumber: Int?,
)

enum class FramingIssue(val hint: String, val blocking: Boolean) {
    NOT_IN_VIEW("Aim the camera at the item.", true),
    CUT_OFF("Part of the item is cut off. Zoom out or re-aim.", true),
    TOO_SMALL("Too far to see the item. Zoom in.", true),
    SCALE_MISSING("Get the whole scale into the shot.", true),
    MARKER_MISSING("Keep the item's marker in the shot.", false),
    TOO_FAR("Zoom in so the item fills more of the frame.", false),
    OFF_CENTRE("Centre the item in the frame.", false),
    /** Scene overviews show the whole area: a zoomed-in view isn't an overview. */
    ZOOM_OUT("Zoom out so the photo shows the whole area.", true),
}

/**
 * How well the current view frames a [PhotoSubject]. [fill] is how much of the frame the item and its
 * companion take up (0..1, by the larger of width and height); [issues] lists problems, most
 * important first. A shot with a blocking issue doesn't count as a photograph of the item.
 */
data class Framing(val fill: Float, val offCentre: Float, val issues: List<FramingIssue>) {
    val good: Boolean get() = issues.isEmpty()
    val usable: Boolean get() = issues.none { it.blocking }
    val quality: String get() = if (good) "good" else if (usable) "fair" else "unusable"
}

object PhotoFraming {
    const val MIN_ZOOM = 1f
    const val MAX_ZOOM = 8f

    /** Frame edges (NDC) an item must stay inside to count as fully in the shot. */
    private const val EDGE = 0.96f

    /** Widest zoom that still counts as a scene overview. */
    const val SCENE_MAX_ZOOM = 1.5f

    /** A scene overview: any direction, as long as the lens is wide. */
    fun evaluateScene(zoom: Float): Framing =
        Framing(1f, 0f, if (zoom > SCENE_MAX_ZOOM) listOf(FramingIssue.ZOOM_OUT) else emptyList())

    /** Overall shots show the item in its surroundings; close-ups fill the frame. */
    private fun minUsable(kind: ShotKind) = if (kind == ShotKind.SCALE) 0.22f else 0.05f
    private fun minGood(kind: ShotKind) = if (kind == ShotKind.SCALE) 0.32f else 0.12f

    /** Screen rectangle (NDC, -1..1) of a box, or null when any part of it is behind the camera. */
    private data class Rect(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
        fun inside(e: Float) = x0 >= -e && x1 <= e && y0 >= -e && y1 <= e
        fun overlaps() = x1 > -1f && x0 < 1f && y1 > -1f && y0 < 1f
        fun union(o: Rect) = Rect(min(x0, o.x0), min(y0, o.y0), max(x1, o.x1), max(y1, o.y1))
    }

    /**
     * @param yaw / pitch the camera direction (see PlayerController.forward).
     * @param horizontalFovDeg the zoomed horizontal field of view; @param aspect width / height.
     */
    fun evaluate(eye: Vec3, yaw: Float, pitch: Float, horizontalFovDeg: Float, aspect: Float, s: PhotoSubject): Framing {
        val tanH = tan(Math.toRadians(horizontalFovDeg / 2.0)).toFloat()
        val tanV = tanH / aspect.coerceAtLeast(0.1f)
        val sy = sin(yaw); val cy = cos(yaw); val sp = sin(pitch); val cp = cos(pitch)
        fun project(b: Aabb): Rect? {
            var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
            for (i in 0 until 8) {
                val px = if (i and 1 == 0) b.min.x else b.max.x
                val py = if (i and 2 == 0) b.min.y else b.max.y
                val pz = if (i and 4 == 0) b.min.z else b.max.z
                val dx = px - eye.x; val dy = py - eye.y; val dz = pz - eye.z
                // Camera basis: right, up, forward (same as the guide overlay).
                val camX = dx * cy + dz * sy
                val camY = -dx * sy * sp + dy * cp + dz * cy * sp
                val camZ = dx * sy * cp + dy * sp - dz * cy * cp
                if (camZ < 0.05f) return null
                val nx = camX / camZ / tanH
                val ny = camY / camZ / tanV
                x0 = min(x0, nx); x1 = max(x1, nx); y0 = min(y0, ny); y1 = max(y1, ny)
            }
            return Rect(x0, y0, x1, y1)
        }
        val item = project(s.item)
        if (item == null || !item.overlaps()) return Framing(0f, 1f, listOf(FramingIssue.NOT_IN_VIEW))
        val companion = s.companion?.let(::project)
        val companionIn = companion?.inside(EDGE) ?: false
        val whole = if (companion != null && companionIn) item.union(companion) else item
        val fill = max((whole.x1 - whole.x0) / 2f, (whole.y1 - whole.y0) / 2f).coerceIn(0f, 1f)
        val cx = (whole.x0 + whole.x1) / 2f; val cyN = (whole.y0 + whole.y1) / 2f
        val offCentre = sqrt(cx * cx + cyN * cyN)
        val issues = buildList {
            if (!item.inside(EDGE)) add(FramingIssue.CUT_OFF)
            if (s.companion != null && !companionIn) add(if (s.kind == ShotKind.SCALE) FramingIssue.SCALE_MISSING else FramingIssue.MARKER_MISSING)
            if (fill < minUsable(s.kind)) add(FramingIssue.TOO_SMALL)
            else if (fill < minGood(s.kind)) add(FramingIssue.TOO_FAR)
            if (abs(cx) > 0.45f || abs(cyN) > 0.45f) add(FramingIssue.OFF_CENTRE)
        }.sortedBy { if (it.blocking) 0 else 1 }
        return Framing(fill, offCentre, issues)
    }
}

/**
 * Parts of an L-shaped forensic photo scale (white strips with black centimetre ticks) laid on the
 * surface beside an item, away from its marker. Pure geometry so the renderer just draws boxes.
 */
object PhotoScale {
    const val LENGTH = 0.15f
    private const val WIDTH = 0.022f
    private const val THICK = 0.003f

    data class Part(val box: Aabb, val dark: Boolean)

    /** The scale's outline (both arms), for framing checks. */
    fun bounds(item: Aabb): Aabb {
        val y = item.min.y
        val x0 = item.min.x - 0.03f - WIDTH
        val z1 = item.max.z + 0.03f + WIDTH
        return Aabb(Vec3(x0, y, z1 - LENGTH), Vec3(x0 + LENGTH, y + THICK, z1))
    }

    fun parts(item: Aabb): List<Part> {
        val y = item.min.y + 0.001f
        val x0 = item.min.x - 0.03f - WIDTH   // inner corner of the L sits just off the item's front-left
        val z1 = item.max.z + 0.03f + WIDTH
        val out = ArrayList<Part>()
        // Arm along x (in front of the item) and arm along z (to its left).
        out += Part(Aabb(Vec3(x0, y, z1 - WIDTH), Vec3(x0 + LENGTH, y + THICK, z1)), false)
        out += Part(Aabb(Vec3(x0, y, z1 - LENGTH), Vec3(x0 + WIDTH, y + THICK, z1 - WIDTH)), false)
        val top = y + THICK
        for (cm in 1 until (LENGTH * 100).toInt()) {
            val d = cm / 100f
            val long = cm % 5 == 0
            val len = if (long) WIDTH * 0.6f else WIDTH * 0.35f
            // Ticks on the outer edge of each arm.
            out += Part(Aabb(Vec3(x0 + d - 0.0012f, top, z1 - len), Vec3(x0 + d + 0.0012f, top + 0.0006f, z1)), true)
            out += Part(Aabb(Vec3(x0, top, z1 - d - 0.0012f), Vec3(x0 + len, top + 0.0006f, z1 - d + 0.0012f)), true)
        }
        return out
    }
}
