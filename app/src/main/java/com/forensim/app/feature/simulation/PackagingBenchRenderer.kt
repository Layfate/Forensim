package com.forensim.app.feature.simulation

import android.content.res.AssetManager
import android.opengl.Matrix
import com.forensim.app.engine.PackagingSubject
import com.forensim.app.engine.interaction.Tool
import com.forensim.app.engine.math.Vec3
import com.forensim.app.engine.renderer.GlesRenderer
import com.forensim.app.engine.renderer.ModelPaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The steps of packaging one item on the bench, in order. */
enum class BenchStage { CHOOSE, PLACE, SEAL, TAPE, SIGN, LABEL, DONE }

/** A spot on screen in pixels, with a radius (the item to drag). */
data class BenchPoint(val x: Int, val y: Int, val r: Int)

/** A rectangle on screen in pixels (the seal to sign across). */
data class BenchRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

/**
 * The evidence packaging bench: a lab bench with the three containers (paper bag, plastic evidence
 * bag, evidence box) built from simple parts so they can open, fold and close, and the collected
 * item (its real model, or the swab / lift card / cast that was taken from it).
 *
 * The UI drives it with [stage], [selected], [viewShift] and the progress values; the item is dragged with
 * [touch]. Everything is in metres with the bench top at y = 0 and the camera looking down -z.
 */
class PackagingBenchRenderer(assets: AssetManager, private val subject: PackagingSubject) : GlesRenderer(assets) {
    val containers: List<Tool> = Tool.packaging

    @Volatile var stage = BenchStage.CHOOSE
    /** The container picked on the carousel (index into [containers]); the bench glides to it. */
    @Volatile var selected = 0
    /**
     * Where on screen the work sits, in -1..1 of the width from the centre: positive moves it right,
     * clear of a panel on the left (the container list), negative clear of one on the right (the label).
     */
    @Volatile var viewShift = 0f
    /** The carousel position the camera is at, easing towards [selected]. */
    private var carousel = 0f
    @Volatile var chosen: Tool = containers.first()
    /** Fold / press / close, 0..1. */
    @Volatile var sealProgress = 0f
    /** Evidence tape laid across the seal, 0..1. */
    @Volatile var tapeProgress = 0f
    /** Label filled in and stuck on, 0..1. */
    @Volatile var labelProgress = 0f
    /** Signature strokes as (u, v) points: u 0..1 along the seal band, v 0..1 across it (beyond = on the package). */
    @Volatile var strokes: List<List<FloatArray>> = emptyList()

    private val _placed = MutableStateFlow(false)
    /** The item is inside the chosen container. */
    val placed: StateFlow<Boolean> = _placed
    private val _misses = MutableStateFlow(0)
    /** Drops that missed the opening (the item goes back to the tray). */
    val misses: StateFlow<Int> = _misses
    private val _itemHint = MutableStateFlow<BenchPoint?>(null)
    /** Where the item waits on the tray, while it can be picked up. */
    val itemHint: StateFlow<BenchPoint?> = _itemHint
    private val _sealArea = MutableStateFlow<BenchRect?>(null)
    /** The seal band (tape or seal strip) on screen, once the container faces the camera. */
    val sealArea: StateFlow<BenchRect?> = _sealArea

    private val touches = ConcurrentLinkedQueue<FloatArray>()

    /** A finger on the bench view: [kind] 0 down, 1 move, 2 up; pixels. */
    fun touch(kind: Int, x: Float, y: Float) { touches.add(floatArrayOf(kind.toFloat(), x, y)) }

    // ------------------------------------------------------------------ the item

    private enum class ItemKind { MODEL, SWAB, LIFT_CARD, CAST }

    private val itemKind = when (subject.collectTool) {
        Tool.SWAB_KIT -> ItemKind.SWAB
        Tool.PRINT_KIT -> ItemKind.LIFT_CARD
        Tool.CASTING_KIT -> ItemKind.CAST
        else -> ItemKind.MODEL
    }
    private val itemPath = ModelPaths.evidence(subject.type)

    /** Item bounds in its own frame (min x, y, z, max x, y, z). */
    private val bounds: FloatArray = when (itemKind) {
        ItemKind.SWAB -> floatArrayOf(-0.085f, -0.007f, -0.007f, 0.085f, 0.007f, 0.007f)
        ItemKind.LIFT_CARD -> floatArrayOf(-0.064f, -0.0015f, -0.038f, 0.064f, 0.0015f, 0.038f)
        ItemKind.CAST -> floatArrayOf(-0.14f, -0.016f, -0.055f, 0.14f, 0.016f, 0.055f)
        ItemKind.MODEL -> modelBounds(itemPath) ?: subject.type.size.let { (w, h, d) -> floatArrayOf(-w / 2, 0f, -d / 2, w / 2, h, d / 2) }
    }
    private val ext = floatArrayOf(bounds[3] - bounds[0], bounds[4] - bounds[1], bounds[5] - bounds[2])
    private val centre = floatArrayOf((bounds[0] + bounds[3]) / 2, (bounds[1] + bounds[4]) / 2, (bounds[2] + bounds[5]) / 2)
    private val longest = max(ext[0], max(ext[1], ext[2]))

    /** A quarter turn that stands the item on end (bags) or lays it flat along x (box): axis 0/1/2 and degrees. */
    private class Turn(val axis: Int, val degrees: Float, val size: FloatArray)

    private val upright: Turn = when (longest) {
        ext[1] -> Turn(1, 0f, ext.copyOf())
        ext[0] -> Turn(2, 90f, floatArrayOf(ext[1], ext[0], ext[2]))
        else -> Turn(0, -90f, floatArrayOf(ext[0], ext[2], ext[1]))
    }
    private val flat: Turn = when (longest) {
        ext[0] -> Turn(1, 0f, ext.copyOf())
        ext[2] -> Turn(1, 90f, floatArrayOf(ext[2], ext[1], ext[0]))
        else -> Turn(2, 90f, floatArrayOf(ext[1], ext[0], ext[2]))
    }
    private fun insertTurn(tool: Tool) = if (tool == Tool.EVIDENCE_BOX) flat else upright

    // ------------------------------------------------------------------ container sizes

    /** Each container is drawn at a base size and scaled up when the item would not fit. */
    private fun scaleFor(tool: Tool): Float = when (tool) {
        Tool.PAPER_BAG -> max(1f, max((upright.size[1] + 0.06f) / PAPER_H, (max(upright.size[0], upright.size[2]) + 0.04f) / PAPER_W))
        Tool.PLASTIC_BAG -> max(1f, max((upright.size[1] + 0.07f) / PLASTIC_H, (upright.size[0] + 0.05f) / PLASTIC_W))
        else -> max(1f, maxOf((flat.size[0] + 0.03f) / BOX_W, (flat.size[2] + 0.03f) / BOX_D, (flat.size[1] + 0.025f) / BOX_H))
    }
    private val scales = containers.associateWith(::scaleFor)
    private val spacing = 0.62f * (scales.values.maxOrNull() ?: 1f)
    private fun slotX(tool: Tool) = containers.indexOf(tool) * spacing

    /** The plastic bag puffs out to the item's thickness (base units). */
    private val plasticDepth = max(0.022f, (min(upright.size[0], upright.size[2]) + 0.012f) / (scales[Tool.PLASTIC_BAG] ?: 1f))

    // ------------------------------------------------------------------ item motion

    private enum class Hold { TRAY, HELD, RETURNING, INSERTING, INSIDE }

    private var hold = Hold.TRAY
    private var pos = Vec3.ZERO
    private var turn = 0f
    private var grab = Vec3.ZERO
    private var insertT = 0f
    private var insertFrom = Vec3.ZERO
    private var lastStage: BenchStage? = null
    private var lastChosen: Tool? = null

    private fun trayPos(): Vec3 {
        val s = scales.getValue(chosen)
        val half = containerHalfWidth(chosen) * s
        // [pos] is the item's centre; lying as modelled, its bottom touches the bench.
        return Vec3(slotX(chosen) - half - 0.07f - longest / 2, ext[1] / 2, 0.07f)
    }

    private fun containerHalfWidth(tool: Tool) = when (tool) {
        Tool.PAPER_BAG -> PAPER_W / 2
        Tool.PLASTIC_BAG -> PLASTIC_W / 2
        else -> BOX_W / 2
    }

    private fun containerHeight(tool: Tool) = when (tool) {
        Tool.PAPER_BAG -> PAPER_H
        Tool.PLASTIC_BAG -> PLASTIC_H
        else -> BOX_H
    }

    // ------------------------------------------------------------------ camera

    private var camX = 0f
    private var camY = 0.17f
    private var camDist = 1f
    private var yaw = 0f
    /** Each container's own turn on the carousel: the one in front spins, the others ease back to rest. */
    private val yaws = FloatArray(Tool.packaging.size) { REST_YAW }
    private var shift = 0f
    private var time = 0f
    private val vp = FloatArray(16)
    private val inv = FloatArray(16)

    init {
        clearColor = floatArrayOf(0.055f, 0.065f, 0.08f)
        ambient = 0.44f
        flashlight = 0.62f
    }

    override fun fieldOfView() = 40f
    override fun clipRange(): Pair<Float, Float> = 0.03f to 20f
    override fun preloadModels() = if (itemKind == ItemKind.MODEL) listOf(itemPath) else emptyList()

    override fun update(dt: Float) {
        val d = min(dt, 0.05f)
        time += d
        val st = stage
        if (st != lastStage || chosen != lastChosen) onStageChanged(st)

        carousel += (selected.coerceIn(0, containers.size - 1) - carousel) * min(1f, d * 6f)
        // Camera aim for this step, eased so moving between steps glides.
        val s = scales.getValue(chosen)
        var tx: Float; var ty: Float; var dist: Float
        when (st) {
            BenchStage.CHOOSE -> {
                val i = carousel.coerceIn(0f, containers.size - 1f)
                val near = containers[Math.round(i)]
                val sc = scales.getValue(near)
                tx = i * spacing; ty = 0.15f * sc; dist = 1.0f * sc
            }
            BenchStage.PLACE -> {
                val tray = trayPos()
                val left = tray.x - longest / 2 - 0.03f
                val right = slotX(chosen) + containerHalfWidth(chosen) * s + 0.03f
                tx = (left + right) / 2; ty = 0.15f * s
                dist = max(0.95f * s, (right - left) * 0.78f)
            }
            BenchStage.DONE -> { tx = slotX(chosen); ty = 0.16f * s; dist = 0.95f * s }
            else -> {
                tx = slotX(chosen)
                ty = sealBand(chosen).let { (it[2] + it[3]) / 2 } * s
                dist = (if (chosen == Tool.EVIDENCE_BOX) 0.85f else 0.72f) * s
            }
        }
        val k = min(1f, d * 4.5f)
        val lift = if (chosen == Tool.EVIDENCE_BOX && st >= BenchStage.SEAL) 0.55f else 0.34f
        // Slide the view sideways so the package sits in the part of the screen no panel covers.
        shift += (viewShift - shift) * k
        val halfWidth = kotlin.math.tan(Math.toRadians(fieldOfView() / 2.0)).toFloat() * aspect * dist * kotlin.math.hypot(lift, 0.94f)
        tx -= shift * halfWidth
        camX += (tx - camX) * k; camY += (ty - camY) * k; camDist += (dist - camDist) * k
        setCamera(Vec3(camX, camY + lift * camDist, 0.94f * camDist), Vec3(camX, camY, 0f))
        roomLight = Vec3(camX + 0.5f, 1.5f, 0.9f)
        Matrix.multiplyMM(vp, 0, projection, 0, view, 0)
        Matrix.invertM(inv, 0, vp, 0)

        // The chosen container spins on the carousel and when finished; faces the camera to be worked on.
        if (st == BenchStage.CHOOSE) {
            val focus = Math.round(carousel.coerceIn(0f, containers.size - 1f))
            for (i in yaws.indices) {
                yaws[i] = if (i == focus) (yaws[i] + d * 32f) % 360f
                    else yaws[i] + shortest(yaws[i], REST_YAW) * min(1f, d * 4f)
            }
            yaw = yaws[containers.indexOf(chosen)]
        } else {
            yaw = when (st) {
                BenchStage.DONE -> (yaw + d * 32f) % 360f
                else -> yaw + (shortest(yaw, 0f)) * min(1f, d * 5f)
            }
            yaws[containers.indexOf(chosen)] = yaw
        }

        if (st == BenchStage.PLACE) moveItem(d) else touches.clear()
        publish(st)
    }

    private fun shortest(from: Float, to: Float): Float {
        var delta = (to - from) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }

    private fun onStageChanged(st: BenchStage) {
        if (st == BenchStage.PLACE && (lastStage == BenchStage.CHOOSE || lastStage == null || chosen != lastChosen)) {
            hold = Hold.TRAY; pos = trayPos(); turn = 0f; _placed.value = false
        }
        if (st == BenchStage.CHOOSE) { hold = Hold.TRAY; _placed.value = false }
        if (lastStage == BenchStage.CHOOSE && st != BenchStage.CHOOSE) yaw %= 360f
        lastStage = st
        lastChosen = chosen
    }

    private fun moveItem(d: Float) {
        while (true) {
            val t = touches.poll() ?: break
            val kind = t[0].toInt()
            when {
                kind == 0 && hold == Hold.TRAY -> {
                    val hit = rayToPlane(t[1], t[2], pos.z) ?: continue
                    val reach = max(0.07f, longest * 0.6f)
                    if ((hit - pos).length() < reach) { hold = Hold.HELD; grab = pos - hit }
                }
                kind == 1 && hold == Hold.HELD -> {
                    val hit = rayToPlane(t[1], t[2], pos.z) ?: continue
                    val p = hit + grab
                    pos = Vec3(p.x, max(p.y, 0.02f), pos.z)
                }
                kind == 2 && hold == Hold.HELD -> {
                    if (overOpening()) { hold = Hold.INSERTING; insertT = 0f; insertFrom = pos } else { hold = Hold.RETURNING; _misses.value += 1 }
                }
            }
        }
        val turnTarget = if (hold == Hold.HELD || hold == Hold.INSERTING || hold == Hold.INSIDE) 1f else 0f
        turn += (turnTarget - turn) * min(1f, d * 7f)
        when (hold) {
            Hold.RETURNING -> {
                val home = trayPos()
                pos += (home - pos) * min(1f, d * 7f)
                if ((home - pos).length() < 0.003f) { pos = home; hold = Hold.TRAY }
            }
            Hold.INSERTING -> {
                insertT += d / 0.85f
                val above = aboveOpening()
                val rest = restInside()
                pos = if (insertT < 0.35f) {
                    val f = ease(insertT / 0.35f); insertFrom + (above - insertFrom) * f
                } else {
                    val f = ease(((insertT - 0.35f) / 0.65f).coerceAtMost(1f)); above + (rest - above) * f
                }
                if (insertT >= 1f) { pos = rest; hold = Hold.INSIDE; _placed.value = true }
            }
            else -> Unit
        }
    }

    private fun ease(t: Float) = t * t * (3 - 2 * t)

    private fun overOpening(): Boolean {
        val s = scales.getValue(chosen)
        val dx = abs(pos.x - slotX(chosen))
        val top = containerHeight(chosen) * s
        return if (chosen == Tool.EVIDENCE_BOX) dx < BOX_W * s * 0.75f && pos.y > top * 0.3f
        else dx < containerHalfWidth(chosen) * s * 1.5f && pos.y > top * 0.55f && pos.y < top + longest + 0.35f
    }

    private fun aboveOpening(): Vec3 {
        val s = scales.getValue(chosen)
        val tsize = insertTurn(chosen).size
        return Vec3(slotX(chosen), containerHeight(chosen) * s + tsize[1] / 2 + 0.04f, 0f)
    }

    private fun restInside(): Vec3 {
        val s = scales.getValue(chosen)
        val tsize = insertTurn(chosen).size
        val floor = if (chosen == Tool.EVIDENCE_BOX) BOX_T * s else 0.012f * s
        return Vec3(slotX(chosen), floor + tsize[1] / 2 + 0.002f, 0f)
    }

    // ------------------------------------------------------------------ screen <-> world

    private val v4 = FloatArray(4)
    private val o4 = FloatArray(4)

    private fun project(x: Float, y: Float, z: Float): FloatArray? {
        v4[0] = x; v4[1] = y; v4[2] = z; v4[3] = 1f
        Matrix.multiplyMV(o4, 0, vp, 0, v4, 0)
        if (o4[3] <= 1e-5f) return null
        val nx = o4[0] / o4[3]; val ny = o4[1] / o4[3]
        return floatArrayOf((nx + 1f) / 2f * surfaceWidth, (1f - ny) / 2f * surfaceHeight)
    }

    private fun unproject(nx: Float, ny: Float, nz: Float): Vec3 {
        v4[0] = nx; v4[1] = ny; v4[2] = nz; v4[3] = 1f
        Matrix.multiplyMV(o4, 0, inv, 0, v4, 0)
        return Vec3(o4[0] / o4[3], o4[1] / o4[3], o4[2] / o4[3])
    }

    private fun rayToPlane(px: Float, py: Float, planeZ: Float): Vec3? {
        val nx = px / surfaceWidth * 2f - 1f
        val ny = 1f - py / surfaceHeight * 2f
        val a = unproject(nx, ny, -1f)
        val b = unproject(nx, ny, 1f)
        val dir = b - a
        if (abs(dir.z) < 1e-6f) return null
        val t = (planeZ - a.z) / dir.z
        return if (t < 0f) null else a + dir * t
    }

    private fun publish(st: BenchStage) {
        _itemHint.value = if (st == BenchStage.PLACE && hold == Hold.TRAY) {
            project(pos.x, pos.y, pos.z)?.let { p ->
                val edge = project(pos.x + longest / 2, pos.y, pos.z)
                val r = edge?.let { abs(it[0] - p[0]) } ?: 60f
                BenchPoint(p[0].toInt(), p[1].toInt(), max(48f, r).toInt())
            }
        } else null
        _sealArea.value = if (st == BenchStage.TAPE || st == BenchStage.SIGN) {
            val s = scales.getValue(chosen)
            val b = sealBand(chosen)
            val x0 = slotX(chosen) + b[0] * s; val x1 = slotX(chosen) + b[1] * s
            val p0 = project(x0, b[3] * s, b[4] * s)
            val p1 = project(x1, b[2] * s, b[4] * s)
            if (p0 == null || p1 == null) null
            else BenchRect(min(p0[0], p1[0]).toInt(), min(p0[1], p1[1]).toInt(), max(p0[0], p1[0]).toInt(), max(p0[1], p1[1]).toInt())
        } else null
    }

    /** The band that is taped and signed, in base units: x0, x1, y bottom, y top, z of its face. */
    private fun sealBand(tool: Tool): FloatArray = when (tool) {
        Tool.PAPER_BAG -> floatArrayOf(-PAPER_W / 2 - 0.004f, PAPER_W / 2 + 0.004f, PAPER_H - PAPER_FLAP - 0.02f, PAPER_H - PAPER_FLAP + 0.02f, PAPER_D / 2 + 0.0135f)
        Tool.PLASTIC_BAG -> floatArrayOf(-PLASTIC_W / 2, PLASTIC_W / 2, PLASTIC_H - 0.042f, PLASTIC_H - 0.016f, plasticDepth / 2 + 0.0016f)
        else -> floatArrayOf(-BOX_W / 2, BOX_W / 2, BOX_H - 0.04f, BOX_H + BOX_T, BOX_D / 2 + 0.0105f)
    }

    /**
     * Where a pen point at height [y] on the front lands on the closed package (base units): on the
     * folded flap or the bag below it, on the seal strip, or over the box lid's edge onto its top.
     */
    private fun penPoint(tool: Tool, x: Float, y: Float): Vec3 = when (tool) {
        Tool.PAPER_BAG ->
            if (y >= PAPER_H - PAPER_FLAP - 0.021f) Vec3(x, min(y, PAPER_H + 0.004f), PAPER_D / 2 + 0.0148f)
            else Vec3(x, max(y, 0.01f), PAPER_D / 2 + 0.0012f)
        Tool.PLASTIC_BAG -> Vec3(x, y.coerceIn(0.01f, PLASTIC_H), plasticDepth / 2 + 0.0028f)
        else -> {
            val top = BOX_H + BOX_T
            val front = BOX_D / 2 + 0.0105f + 0.0012f
            when {
                y > top -> Vec3(x, top + 0.0012f, front - min(y - top, BOX_D * 0.6f))
                y < BOX_H - 0.032f -> Vec3(x, max(y, 0.01f), BOX_D / 2 + 0.0012f)
                else -> Vec3(x, y, front)
            }
        }
    }

    // ------------------------------------------------------------------ drawing

    private val base = FloatArray(16)
    private val hinge = FloatArray(16)
    private val local = FloatArray(16)
    private val out = FloatArray(16)

    override fun draw() {
        drawBench()
        val st = stage
        val shown = if (st == BenchStage.CHOOSE) containers else listOf(chosen)
        val focus = containers[Math.round(carousel.coerceIn(0f, containers.size - 1f))]
        for (tool in shown) {
            val spin = if (st == BenchStage.CHOOSE) yaws[containers.indexOf(tool)] else yaw
            containerBase(tool, spin)
            val glow = if (st == BenchStage.CHOOSE && tool == focus) 0.05f else 0f
            shadow(tool)
            when (tool) {
                Tool.PAPER_BAG -> paperBag(tool == chosen && st != BenchStage.CHOOSE, glow)
                Tool.PLASTIC_BAG -> plasticBagOpaque(tool == chosen && st != BenchStage.CHOOSE, glow)
                else -> evidenceBox(tool == chosen && st != BenchStage.CHOOSE, glow)
            }
        }
        if (st != BenchStage.CHOOSE) drawItemNow()
        if (st >= BenchStage.SIGN) { containerBase(chosen, yaw); signature() }
        // See-through film last, over the item inside it.
        for (tool in shown) if (tool == Tool.PLASTIC_BAG) {
            containerBase(tool, if (st == BenchStage.CHOOSE) yaws[containers.indexOf(tool)] else yaw)
            plasticFilm(if (st == BenchStage.CHOOSE && tool == focus) 0.05f else 0f)
        }
    }

    private fun containerBase(tool: Tool, spin: Float) {
        val s = scales.getValue(tool)
        Matrix.setIdentityM(base, 0)
        Matrix.translateM(base, 0, slotX(tool), 0f, 0f)
        Matrix.rotateM(base, 0, spin, 0f, 1f, 0f)
        Matrix.scaleM(base, 0, s, s, s)
    }

    /** A box from min to max corner in the frame [frame]. */
    private fun slab(frame: FloatArray, x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float,
                     color: FloatArray, emissive: Float = 0f, opacity: Float = 1f) {
        Matrix.setIdentityM(local, 0)
        Matrix.translateM(local, 0, (x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2)
        Matrix.scaleM(local, 0, abs(x1 - x0), abs(y1 - y0), abs(z1 - z0))
        Matrix.multiplyMM(out, 0, frame, 0, local, 0)
        drawCubeModel(out, color, emissive, opacity)
    }

    private fun drawBench() {
        Matrix.setIdentityM(hinge, 0)
        val l = -1.2f; val r = (containers.size - 1) * spacing + 1.2f
        slab(hinge, l, r, -0.05f, 0f, -0.55f, 0.75f, STEEL)
        slab(hinge, l, r, -0.05f, 0.9f, -0.62f, -0.55f, WALL) // splashback
        slab(hinge, l, r, 0f, 0.006f, 0.74f, 0.76f, STEEL_EDGE)
        // Clean butcher paper where the work is done.
        val cx = slotX(chosen)
        val s = scales.getValue(chosen)
        if (stage != BenchStage.CHOOSE) slab(hinge, cx - 0.42f * s - longest, cx + 0.32f * s, 0f, 0.0008f, -0.22f * s, 0.26f * s, PAPER_SHEET)
    }

    private fun shadow(tool: Tool) {
        val (w, d) = when (tool) {
            Tool.PAPER_BAG -> PAPER_W to PAPER_D
            Tool.PLASTIC_BAG -> PLASTIC_W to plasticDepth + 0.02f
            else -> BOX_W to BOX_D
        }
        for (i in 0 until 3) {
            val g = 1f + i * 0.12f
            Matrix.setIdentityM(local, 0)
            Matrix.translateM(local, 0, 0f, 0.0012f, 0f)
            Matrix.scaleM(local, 0, w * g, 0.0005f, d * g)
            Matrix.multiplyMM(out, 0, base, 0, local, 0)
            drawShadowDisc(out, 0.13f)
        }
    }

    // Paper bag ---------------------------------------------------------------

    private fun paperBag(working: Boolean, glow: Float) {
        val w = PAPER_W / 2; val h = PAPER_H; val d = PAPER_D / 2
        val p = if (working) sealProgress else 0f
        slab(base, -w, w, 0f, h, -d, d, KRAFT, glow)
        // Side gussets and the bottom fold.
        slab(base, -w - 0.0008f, -w, 0.02f, h - 0.01f, -0.002f, 0.002f, KRAFT_DARK)
        slab(base, w, w + 0.0008f, 0.02f, h - 0.01f, -0.002f, 0.002f, KRAFT_DARK)
        slab(base, -w, w, 0.022f, 0.025f, d, d + 0.0008f, KRAFT_DARK)
        // The printed evidence form on the front.
        val fz = d + 0.0009f
        slab(base, -w * 0.78f, w * 0.78f, 0.05f, 0.27f, d, fz, KRAFT_LIGHT, glow)
        slab(base, -w * 0.78f, w * 0.78f, 0.245f, 0.27f, fz, fz + 0.0006f, FORM_RED, glow)
        for (i in 0 until 5) slab(base, -w * 0.7f, w * 0.7f, 0.07f + i * 0.034f, 0.0715f + i * 0.034f, fz, fz + 0.0005f, FORM_LINE)
        if (working) handwriting(-w * 0.7f, w * 0.7f, 0.073f, 0.034f, 5, fz + 0.0007f)
        if (p <= 0f) {
            // Open mouth.
            slab(base, -w + 0.006f, w - 0.006f, h - 0.002f, h + 0.0015f, -d + 0.006f, d - 0.006f, MOUTH)
            return
        }
        // Pinch the top flat, then fold it down over the front.
        val pinch = (p / 0.2f).coerceIn(0f, 1f)
        val fold = ease(((p - 0.2f) / 0.8f).coerceIn(0f, 1f))
        System.arraycopy(base, 0, hinge, 0, 16)
        Matrix.translateM(hinge, 0, 0f, h, d)
        Matrix.rotateM(hinge, 0, fold * 180f, 1f, 0f, 0f)
        slab(hinge, -w, w, 0f, PAPER_FLAP * pinch, -0.012f, 0f, KRAFT, glow)
        slab(hinge, -w, w, PAPER_FLAP * pinch - 0.003f, PAPER_FLAP * pinch, -0.0125f, 0.0005f, KRAFT_DARK)
        if (working && tapeProgress > 0f) tape(sealBand(Tool.PAPER_BAG))
    }

    // Plastic evidence bag ------------------------------------------------------

    private fun plasticBagOpaque(working: Boolean, glow: Float) {
        val w = PLASTIC_W / 2; val h = PLASTIC_H; val d = plasticDepth / 2
        val p = if (working) sealProgress else 0f
        val fz = d + 0.0008f
        // Write-on panel with its red header.
        slab(base, -w * 0.8f, w * 0.8f, 0.035f, 0.165f, d, fz, WHITE, glow)
        slab(base, -w * 0.8f, w * 0.8f, 0.165f, 0.192f, d, fz, FORM_RED, glow)
        for (i in 0 until 4) slab(base, -w * 0.72f, w * 0.72f, 0.05f + i * 0.03f, 0.0515f + i * 0.03f, fz, fz + 0.0005f, FORM_LINE)
        if (working) handwriting(-w * 0.72f, w * 0.72f, 0.053f, 0.03f, 4, fz + 0.0007f)
        // Tamper-evident seal strip: pressed shut behind the slider.
        val band = sealBand(Tool.PLASTIC_BAG)
        val sx = -w + PLASTIC_W * p
        if (p > 0f) slab(base, -w, sx, band[2], band[3], d, band[4] - 0.0004f, SEAL_DONE, glow)
        if (p < 1f) slab(base, sx, w, band[2], band[3], d, band[4] - 0.0004f, SEAL_OPEN, glow)
        if (working && p > 0f && p < 1f) slab(base, sx - 0.012f, sx + 0.012f, band[2] - 0.006f, band[3] + 0.006f, d, d + 0.012f, SLIDER)
        // Lips of the open mouth come together as it is sealed.
        val gap = 0.016f * (1f - p)
        slab(base, -w, w, h - 0.005f, h, d + gap - 0.0015f, d + gap, LIP, glow)
        slab(base, -w, w, h - 0.005f, h, -d - gap, -d - gap + 0.0015f, LIP, glow)
    }

    private fun plasticFilm(glow: Float) {
        val w = PLASTIC_W / 2; val h = PLASTIC_H; val d = plasticDepth / 2
        slab(base, -w, w, 0f, h, -d, d, FILM, 0.04f + glow, 0.24f)
        // Welded side and bottom seams read a little whiter.
        slab(base, -w, -w + 0.008f, 0f, h, -d - 0.0005f, d + 0.0005f, FILM, 0.08f, 0.38f)
        slab(base, w - 0.008f, w, 0f, h, -d - 0.0005f, d + 0.0005f, FILM, 0.08f, 0.38f)
        slab(base, -w, w, 0f, 0.01f, -d - 0.0005f, d + 0.0005f, FILM, 0.08f, 0.38f)
    }

    // Evidence box ---------------------------------------------------------------

    private fun evidenceBox(working: Boolean, glow: Float) {
        val w = BOX_W / 2; val h = BOX_H; val d = BOX_D / 2; val t = BOX_T
        slab(base, -w, w, 0f, t, -d, d, CARD_IN, glow)
        slab(base, -w, w, 0f, h, d - t, d, CARD, glow)
        slab(base, -w, w, 0f, h, -d, -d + t, CARD, glow)
        slab(base, -w, -w + t, 0f, h, -d + t, d - t, CARD, glow)
        slab(base, w - t, w, 0f, h, -d + t, d - t, CARD, glow)
        // Printed band on the front.
        slab(base, -w * 0.8f, w * 0.8f, 0.03f, 0.055f, d, d + 0.0008f, FORM_RED, glow)
        val p = if (working) sealProgress else 0f
        System.arraycopy(base, 0, hinge, 0, 16)
        Matrix.translateM(hinge, 0, 0f, h, -d)
        Matrix.rotateM(hinge, 0, -105f * (1f - ease(p)), 1f, 0f, 0f)
        val lw = w + 0.004f
        slab(hinge, -lw, lw, 0f, t, 0f, BOX_D + 0.008f, CARD, glow)
        slab(hinge, -lw, lw, -0.032f, 0f, BOX_D + 0.002f, BOX_D + 0.008f, CARD, glow)
        if (working && labelProgress > 0f) {
            // The label sticker on the lid, written as it goes on.
            val k = ease(labelProgress)
            val lz0 = BOX_D * 0.25f; val lz1 = BOX_D * 0.75f
            slab(hinge, -0.1f * k, 0.1f * k, t, t + 0.0007f, lz0, lz1, WHITE)
            slab(hinge, -0.1f * k, 0.1f * k, t + 0.0007f, t + 0.0011f, lz0, lz0 + 0.022f, FORM_RED)
            for (i in 0 until 4) {
                val z = lz0 + 0.035f + i * 0.022f
                val len = 0.17f * k * LINE_LENGTHS[i]
                slab(hinge, -0.085f, -0.085f + len, t + 0.0007f, t + 0.0012f, z, z + 0.002f, INK)
            }
        }
        if (working && tapeProgress > 0f) tape(sealBand(Tool.EVIDENCE_BOX))
    }

    // Shared pieces --------------------------------------------------------------

    /** Red evidence tape laid from left to right across [band] as [tapeProgress] grows. */
    private fun tape(band: FloatArray) {
        val x0 = band[0]; val x1 = band[0] + (band[1] - band[0]) * tapeProgress
        val z = band[4] - 0.001f
        slab(base, x0, x1, band[2], band[3], z, z + 0.0008f, TAPE_RED, 0.06f)
        // "EVIDENCE" print: white marks repeating along the tape.
        var x = x0 + 0.012f
        val mid = (band[2] + band[3]) / 2
        while (x + 0.03f < x1) {
            slab(base, x, x + 0.03f, mid - 0.0035f, mid + 0.0035f, z + 0.0008f, z + 0.0011f, WHITE, 0.1f)
            x += 0.05f
        }
        // On the box the tape wraps over the lid's edge onto its top.
        if (chosen == Tool.EVIDENCE_BOX) {
            val top = band[3]
            slab(base, x0, x1, top, top + 0.0008f, band[4] - 0.03f, band[4] - 0.001f, TAPE_RED, 0.06f)
        }
    }

    /** Ink lines written onto a form as [labelProgress] grows. */
    private fun handwriting(x0: Float, x1: Float, y0: Float, step: Float, rows: Int, z: Float) {
        val k = labelProgress
        if (k <= 0f) return
        for (i in 0 until rows) {
            val rowK = ((k * rows) - i).coerceIn(0f, 1f)
            if (rowK <= 0f) continue
            val len = (x1 - x0) * 0.55f * LINE_LENGTHS[i % LINE_LENGTHS.size] * rowK
            val start = x0 + (x1 - x0) * 0.32f
            slab(base, start, start + len, y0 + i * step, y0 + i * step + 0.003f, z, z + 0.0005f, INK)
        }
    }

    /** The investigator's initials, drawn across the seal band (and off it onto the package). */
    private fun signature() {
        val list = strokes
        if (list.isEmpty()) return
        val tool = chosen
        val b = sealBand(tool)
        val th = 0.0026f
        fun at(p: FloatArray) = penPoint(tool, b[0] + (b[1] - b[0]) * p[0], b[3] - (b[3] - b[2]) * p[1])
        for (stroke in list) for (i in 1 until stroke.size) {
            val a = at(stroke[i - 1]); val c = at(stroke[i])
            val dx = c.x - a.x; val dy = c.y - a.y; val dz = c.z - a.z
            val flatLen = kotlin.math.sqrt(dx * dx + dz * dz)
            val len = kotlin.math.sqrt(flatLen * flatLen + dy * dy)
            if (len < 1e-5f) continue
            Matrix.setIdentityM(local, 0)
            Matrix.translateM(local, 0, (a.x + c.x) / 2, (a.y + c.y) / 2, (a.z + c.z) / 2)
            Matrix.rotateM(local, 0, Math.toDegrees(kotlin.math.atan2(-dz.toDouble(), dx.toDouble())).toFloat(), 0f, 1f, 0f)
            Matrix.rotateM(local, 0, Math.toDegrees(kotlin.math.atan2(dy.toDouble(), flatLen.toDouble())).toFloat(), 0f, 0f, 1f)
            Matrix.scaleM(local, 0, len + th, th, th * 0.4f)
            Matrix.multiplyMM(out, 0, base, 0, local, 0)
            drawCubeModel(out, INK)
        }
    }

    // The item ---------------------------------------------------------------------

    private fun drawItemNow() {
        val t = insertTurn(chosen)
        Matrix.setIdentityM(hinge, 0)
        Matrix.translateM(hinge, 0, pos.x, pos.y, pos.z)
        if (hold == Hold.TRAY && stage == BenchStage.PLACE) {
            // A gentle bob on the tray says "pick me up".
            Matrix.translateM(hinge, 0, 0f, 0.004f * (1f + sin(time * 3.2f)), 0f)
        }
        val a = t.degrees * turn
        if (a != 0f) when (t.axis) {
            0 -> Matrix.rotateM(hinge, 0, a, 1f, 0f, 0f)
            1 -> Matrix.rotateM(hinge, 0, a, 0f, 1f, 0f)
            else -> Matrix.rotateM(hinge, 0, a, 0f, 0f, 1f)
        }
        val glow = if (hold == Hold.HELD) 0.08f else 0f
        if (hold != Hold.INSIDE && hold != Hold.INSERTING) itemShadow()
        when (itemKind) {
            ItemKind.MODEL -> {
                Matrix.translateM(hinge, 0, -centre[0], -centre[1], -centre[2])
                if (!drawModelMatrix(itemPath, hinge, glow)) {
                    Matrix.translateM(hinge, 0, centre[0], centre[1], centre[2])
                    slab(hinge, bounds[0] - centre[0], bounds[3] - centre[0], bounds[1] - centre[1], bounds[4] - centre[1],
                        bounds[2] - centre[2], bounds[5] - centre[2], subject.type.color, glow)
                }
            }
            ItemKind.SWAB -> {
                slab(hinge, -0.085f, 0.06f, -0.0022f, 0.0022f, -0.0022f, 0.0022f, WHITE, glow)
                Matrix.setIdentityM(local, 0)
                Matrix.translateM(local, 0, 0.07f, 0f, 0f)
                Matrix.scaleM(local, 0, 0.03f, 0.013f, 0.013f)
                Matrix.multiplyMM(out, 0, hinge, 0, local, 0)
                drawSphereModel(out, SWAB_TIP, glow)
            }
            ItemKind.LIFT_CARD -> {
                slab(hinge, -0.064f, 0.064f, -0.0015f, 0.0015f, -0.038f, 0.038f, WHITE, glow)
                Matrix.setIdentityM(local, 0)
                Matrix.translateM(local, 0, -0.01f, 0.0016f, 0f)
                Matrix.scaleM(local, 0, 0.034f, 0.0006f, 0.045f)
                Matrix.multiplyMM(out, 0, hinge, 0, local, 0)
                drawCylinderModel(out, PRINT_DARK)
                slab(hinge, 0.025f, 0.058f, 0.0015f, 0.0019f, -0.03f, 0.03f, FORM_LINE)
            }
            ItemKind.CAST -> {
                slab(hinge, -0.14f, 0.14f, -0.016f, 0.016f, -0.055f, 0.055f, CAST, glow)
                for (i in 0 until 9) {
                    val x = -0.12f + i * 0.03f
                    slab(hinge, x, x + 0.012f, 0.016f, 0.019f, -0.045f, 0.045f, CAST_DARK)
                }
            }
        }
    }

    private fun itemShadow() {
        val y = 0.0012f
        for (i in 0 until 2) {
            val g = 1f + i * 0.2f
            Matrix.setIdentityM(local, 0)
            Matrix.translateM(local, 0, pos.x, y, pos.z)
            val (sx, sz) = ext[0] to ext[2]
            Matrix.scaleM(local, 0, max(sx, 0.03f) * g, 0.0005f, max(sz, 0.03f) * g)
            drawShadowDisc(local, if (hold == Hold.HELD) 0.06f else 0.16f)
        }
    }

    private companion object {
        const val PAPER_W = 0.30f
        const val PAPER_H = 0.40f
        const val PAPER_D = 0.17f
        const val PAPER_FLAP = 0.07f
        const val PLASTIC_W = 0.28f
        const val PLASTIC_H = 0.36f
        const val BOX_W = 0.36f
        const val BOX_H = 0.12f
        const val BOX_D = 0.26f
        const val BOX_T = 0.006f
        /** How the containers not in front stand on the carousel. */
        const val REST_YAW = -24f

        val LINE_LENGTHS = floatArrayOf(0.9f, 0.6f, 1f, 0.75f, 0.5f)

        val STEEL = floatArrayOf(0.56f, 0.59f, 0.62f)
        val STEEL_EDGE = floatArrayOf(0.7f, 0.72f, 0.75f)
        val WALL = floatArrayOf(0.2f, 0.23f, 0.27f)
        val PAPER_SHEET = floatArrayOf(0.93f, 0.93f, 0.9f)
        val KRAFT = floatArrayOf(0.68f, 0.5f, 0.31f)
        val KRAFT_DARK = floatArrayOf(0.5f, 0.35f, 0.2f)
        val KRAFT_LIGHT = floatArrayOf(0.86f, 0.78f, 0.62f)
        val MOUTH = floatArrayOf(0.14f, 0.09f, 0.05f)
        val FORM_RED = floatArrayOf(0.72f, 0.13f, 0.12f)
        val FORM_LINE = floatArrayOf(0.35f, 0.3f, 0.26f)
        val INK = floatArrayOf(0.07f, 0.1f, 0.3f)
        val WHITE = floatArrayOf(0.95f, 0.95f, 0.93f)
        val FILM = floatArrayOf(0.84f, 0.9f, 0.97f)
        val LIP = floatArrayOf(0.88f, 0.92f, 0.96f)
        val SEAL_OPEN = floatArrayOf(0.9f, 0.25f, 0.22f)
        val SEAL_DONE = floatArrayOf(0.5f, 0.07f, 0.07f)
        val SLIDER = floatArrayOf(0.32f, 0.34f, 0.38f)
        val CARD = floatArrayOf(0.76f, 0.62f, 0.44f)
        val CARD_IN = floatArrayOf(0.62f, 0.5f, 0.35f)
        val TAPE_RED = floatArrayOf(0.8f, 0.1f, 0.1f)
        val SWAB_TIP = floatArrayOf(0.55f, 0.16f, 0.12f)
        val PRINT_DARK = floatArrayOf(0.12f, 0.12f, 0.14f)
        val CAST = floatArrayOf(0.8f, 0.76f, 0.66f)
        val CAST_DARK = floatArrayOf(0.6f, 0.56f, 0.48f)
    }
}
