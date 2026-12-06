package com.forensim.app.feature.ar.bloodstain

import android.content.res.AssetManager
import android.opengl.Matrix
import android.util.Log
import com.forensim.app.engine.math.Vec3
import com.forensim.app.engine.renderer.GlesRenderer
import com.forensim.app.feature.ar.ArCameraBackground
import com.forensim.app.feature.ar.CameraFeed
import com.forensim.app.feature.ar.ScreenPoint
import com.google.ar.core.Anchor
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.SessionPausedException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** The student's progress through the practical; the renderer draws and handles taps by it. */
enum class PracticalStep { PLACE, MEASURE, CONVERGENCE, ORIGIN, INTERPRET, RESULTS }

/** What the AR view is doing before and after the pattern is on the wall. */
enum class WallPhase { STARTING, FIND_FLOOR, FIND_WALL, READY_TO_PLACE, PLACED, TRACKING_LOST }

data class WallStatus(val phase: WallPhase = WallPhase.STARTING, val problem: String? = null)

/** Screen positions (pixels) of things on the wall, for the HUD tags and panels drawn over the camera. */
data class PracticalPoints(
    val stains: Map<Int, ScreenPoint> = emptyMap(),
    val convergence: ScreenPoint? = null,
    val origin: ScreenPoint? = null,
)

/**
 * The bloodstain stringing practical in AR. The floor is found first (its height is needed for
 * the area of origin), then the student taps a wall (or, as plain walls are hard for ARCore to
 * see, the floor at the foot of the wall) and an impact-spatter pattern appears on it, life-size.
 *
 * On the wall: each stain (oval body, tail, satellite drop), a cyan line back along the path of
 * every measured stain, the student's area of convergence, red strings leaving each stain at its
 * measured impact angle, and the student's area of origin. In the results the true convergence
 * and origin are shown in green.
 *
 * Wall coordinates (u right, v up, metres) are measured from the pattern's true area of
 * convergence; the wall's normal points out of the wall towards the student.
 *
 * **Camera view** (no [session], a [feed] instead: phones ARCore doesn't support): the live camera
 * image is the background and the phone's rotation sensor ([onRotation]) turns the view, but the
 * phone can't follow the student walking. So the wall is virtual: a board [SENSOR_WALL_DISTANCE]
 * in front of where the phone faced when tapped, its floor [SENSOR_EYE_HEIGHT] below the phone.
 * Walking is done by gesture instead ([moveView]): round the wall and closer to it.
 */
class StringingRenderer(
    private val session: Session?,
    assets: AssetManager,
    pattern: BloodstainPattern,
    private val displayRotation: () -> Int,
    private val feed: CameraFeed? = null,
) : GlesRenderer(assets) {
    init { require((session == null) != (feed == null)) { "Either ARCore or the camera feed" } }

    /** True without ARCore: rotation sensor and a virtual wall. */
    val cameraView get() = session == null

    @Volatile var step = PracticalStep.PLACE
    @Volatile var measurements: Map<Int, StainMeasurement> = emptyMap()
    @Volatile var selected: Int? = null
    /** Where the student put the area of origin: metres out from the wall. */
    @Volatile var originDistance = 0.5f

    private val _status = MutableStateFlow(WallStatus())
    val status: StateFlow<WallStatus> = _status.asStateFlow()
    private val _points = MutableStateFlow(PracticalPoints())
    val points: StateFlow<PracticalPoints> = _points.asStateFlow()
    private val _convergence = MutableStateFlow<WallPoint?>(null)
    /** The student's area of convergence, set by tapping the wall in [PracticalStep.CONVERGENCE]. */
    val convergence: StateFlow<WallPoint?> = _convergence.asStateFlow()

    private val _placedSeed = MutableStateFlow<Int?>(null)
    /** Seed of the pattern now on the wall; null until it is placed (and again after [restart]). */
    val placedSeed: StateFlow<Int?> = _placedSeed.asStateFlow()

    private var pattern = pattern
    @Volatile private var pendingPattern: BloodstainPattern? = null
    private val taps = ConcurrentLinkedQueue<FloatArray>()
    private val background = ArCameraBackground()
    private var frame: Frame? = null
    private var viewWidth = 1
    private var viewHeight = 1
    private var geometryDirty = true

    /** Height of the floor (world y), found before the pattern is placed. */
    private var floorY: Float? = null
    private var anchor: Anchor? = null
    /** The convergence point and the wall normal, in the anchor's own coordinates. */
    private val cLocal = FloatArray(3)
    private val nLocal = FloatArray(3)
    private var candidate: Candidate? = null

    // This frame's wall: convergence point, out-of-wall normal, right and up along the wall.
    private var c = Vec3.ZERO
    private var n = Vec3(0f, 0f, 1f)
    private var right = Vec3(1f, 0f, 0f)
    private val up = Vec3(0f, 1f, 0f)
    private var wallVisible = false

    private val m = FloatArray(16)
    private val vp = FloatArray(16)
    private val invVp = FloatArray(16)
    private val v4 = FloatArray(4)
    private val v4b = FloatArray(4)

    /** Whether the camera is tracking this frame (ARCore tracking, or the rotation sensor reporting). */
    private var tracking = false

    // Camera view only.
    private val rotationLock = Any()
    private val rotation = FloatArray(9)
    @Volatile private var hasRotation = false
    private val r9 = FloatArray(9)
    private val sensorView = FloatArray(16)
    private val turn = FloatArray(16)
    private val tmp = FloatArray(16)
    private var virtualWall = false
    /** The point on the virtual wall, at eye height, that the student walks round. */
    private var pivot = Vec3.ZERO
    /** How far round the wall the student has walked (degrees, + = to their right) and how far from it they stand. */
    @Volatile private var orbitDeg = 0f
    @Volatile private var standDistance = SENSOR_WALL_DISTANCE

    private val placed get() = anchor != null || virtualWall

    private class Candidate(val hit: HitResult?, val position: Vec3, val normal: Vec3, val onFloor: Boolean)

    init {
        ambient = 0.5f
        flashlight = 0.2f
    }

    fun tap(x: Float, y: Float) { taps.add(floatArrayOf(x, y)) }

    /**
     * Camera view: the latest phone orientation, a 3x3 row-major matrix from phone axes (x right,
     * y up the screen, z out of it) to east-north-up, adjusted for the screen rotation.
     */
    fun onRotation(m: FloatArray) {
        synchronized(rotationLock) { System.arraycopy(m, 0, rotation, 0, 9) }
        hasRotation = true
    }

    /** Camera view: walk [degrees] round the wall (+ = to the right) and scale the distance to it by 1 / [zoom]. */
    fun moveView(degrees: Float, zoom: Float) {
        if (!virtualWall) return
        orbitDeg = (orbitDeg + degrees).coerceIn(-75f, 75f)
        standDistance = (standDistance / zoom).coerceIn(0.25f, 2.6f)
    }

    /** Take the pattern off the wall and start again with [next]; the floor is kept. */
    fun restart(next: BloodstainPattern) { pendingPattern = next }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        super.onSurfaceCreated(gl, config)
        session?.let(background::onSurfaceCreated)
        feed?.onGlCreated()
        geometryDirty = true
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        super.onSurfaceChanged(gl, width, height)
        viewWidth = width; viewHeight = height
        geometryDirty = true
    }

    override fun drawBackground() {
        if (session != null) background.draw(frame) else feed?.draw(viewWidth, viewHeight)
    }

    // Camera view: roughly a phone camera's view, so the life-size stains look the right size.
    override fun fieldOfView() = if (aspect > 1f) 48f else 62f
    override fun clipRange() = 0.02f to 30f

    private fun applyPendingPattern() {
        pendingPattern?.let { next ->
            pendingPattern = null
            pattern = next
            anchor?.detach(); anchor = null
            virtualWall = false
            _convergence.value = null
            _placedSeed.value = null
            taps.clear()
        }
    }

    override fun update(dt: Float) {
        val session = session
        if (session == null) { updateFromSensor(); return }
        if (geometryDirty) {
            session.setDisplayGeometry(displayRotation(), viewWidth, viewHeight)
            geometryDirty = false
        }
        val f = try {
            session.update()
        } catch (e: SessionPausedException) {
            frame = null; tracking = false; return
        } catch (e: Exception) {
            Log.w("ForensimAR", "ARCore update failed: ${e.message}")
            frame = null; tracking = false; return
        }
        frame = f
        background.update(f)
        applyPendingPattern()
        val camera = f.camera
        tracking = camera.trackingState == TrackingState.TRACKING
        if (!tracking) {
            candidate = null; wallVisible = false
            taps.clear()
            val why = when (camera.trackingFailureReason) {
                TrackingFailureReason.INSUFFICIENT_LIGHT -> "Too dark. Turn on a light."
                TrackingFailureReason.EXCESSIVE_MOTION -> "Moving too fast. Move the phone slowly."
                TrackingFailureReason.INSUFFICIENT_FEATURES -> "Point at something with more texture than a plain surface."
                TrackingFailureReason.CAMERA_UNAVAILABLE -> "The camera is in use by another app."
                else -> null
            }
            _status.value = WallStatus(if (anchor != null) WallPhase.TRACKING_LOST else WallPhase.STARTING, why)
            publishPoints(null)
            return
        }
        camera.getProjectionMatrix(projection, 0, 0.03f, 30f)
        camera.getViewMatrix(view, 0)
        val pose = camera.displayOrientedPose
        val eye = Vec3(pose.tx(), pose.ty(), pose.tz())
        setEye(eye, pose.zAxis.let { Vec3(-it[0], -it[1], -it[2]) })
        f.lightEstimate?.takeIf { it.state == com.google.ar.core.LightEstimate.State.VALID }?.let {
            ambient = (it.pixelIntensity * 0.8f).coerceIn(0.3f, 0.8f)
        }

        val a = anchor
        if (a == null) {
            findFloor(session, eye.y)
            candidate = if (floorY != null) candidateAt(f, viewWidth / 2f, viewHeight / 2f, eye) else null
            while (true) {
                val t = taps.poll() ?: break
                if (step == PracticalStep.PLACE && floorY != null) candidateAt(f, t[0], t[1], eye)?.let(::place)
            }
            _status.value = WallStatus(when {
                anchor != null -> WallPhase.PLACED
                floorY == null -> WallPhase.FIND_FLOOR
                candidate != null -> WallPhase.READY_TO_PLACE
                else -> WallPhase.FIND_WALL
            })
            publishPoints(null)
            return
        }

        wallVisible = a.trackingState == TrackingState.TRACKING
        if (wallVisible) {
            val p = a.pose
            p.transformPoint(cLocal).let { c = Vec3(it[0], it[1], it[2]) }
            p.rotateVector(nLocal).let { n = Vec3(it[0], 0f, it[2]).normalized() }
            right = cross(n * -1f, up)
            roomLight = c + n * 1.5f + up * 0.6f
            while (true) {
                val t = taps.poll() ?: break
                if (step == PracticalStep.CONVERGENCE) wallPointAt(t[0], t[1])?.let { _convergence.value = it }
            }
        } else taps.clear()
        _status.value = WallStatus(if (wallVisible) WallPhase.PLACED else WallPhase.TRACKING_LOST,
            if (wallVisible) null else "Point back at the wall with the stains.")
        publishPoints(if (wallVisible) pattern else null)
    }

    /** The lowest upward-facing surface clearly below the phone is the floor. */
    private fun findFloor(session: Session, eyeY: Float) {
        var lowest: Float? = null
        for (plane in session.getAllTrackables(Plane::class.java)) {
            if (plane.trackingState != TrackingState.TRACKING || plane.subsumedBy != null) continue
            if (plane.type != Plane.Type.HORIZONTAL_UPWARD_FACING) continue
            val y = plane.centerPose.ty()
            if (eyeY - y < 0.4f) continue
            if (lowest == null || y < lowest) lowest = y
        }
        if (lowest != null) floorY = lowest
    }

    /** A wall under ([x], [y]): a detected vertical surface, or the floor right where it meets the wall. */
    private fun candidateAt(f: Frame, x: Float, y: Float, eye: Vec3): Candidate? {
        val floor = floorY ?: return null
        for (hit in f.hitTest(x, y)) {
            val t = hit.trackable as? Plane ?: continue
            if (t.trackingState != TrackingState.TRACKING || !t.isPoseInPolygon(hit.hitPose)) continue
            val hp = hit.hitPose
            val pos = Vec3(hp.tx(), hp.ty(), hp.tz())
            val toEye = Vec3(eye.x - pos.x, 0f, eye.z - pos.z).normalized()
            when {
                t.type == Plane.Type.VERTICAL -> {
                    var normal = hp.yAxis.let { Vec3(it[0], 0f, it[2]).normalized() }
                    if (normal.dot(toEye) < 0f) normal = normal * -1f
                    return Candidate(hit, pos, normal, onFloor = false)
                }
                t.type == Plane.Type.HORIZONTAL_UPWARD_FACING && abs(pos.y - floor) < 0.12f ->
                    return Candidate(hit, pos, toEye, onFloor = true)
            }
        }
        return null
    }

    private fun place(cand: Candidate) {
        val floor = floorY ?: return
        val anchorNow = runCatching { cand.hit?.createAnchor() }.getOrNull() ?: return
        anchor?.detach()
        anchor = anchorNow
        val r = cross(cand.normal * -1f, up)
        val conv = cand.position + r * pattern.offsetU
        val convergence = Vec3(conv.x, floor + pattern.originHeight, conv.z)
        val inv = anchorNow.pose.inverse()
        inv.transformPoint(floatArrayOf(convergence.x, convergence.y, convergence.z)).copyInto(cLocal)
        inv.rotateVector(floatArrayOf(cand.normal.x, cand.normal.y, cand.normal.z)).copyInto(nLocal)
        _convergence.value = null
        _placedSeed.value = pattern.seed
    }

    /**
     * Camera view. Before placing: the wall would go [SENSOR_WALL_DISTANCE] ahead of where the
     * phone faces. Once placed: the view is the phone's turn (sensor) from a viewpoint the
     * student moves by gesture, [standDistance] out from the wall and [orbitDeg] round it.
     */
    private fun updateFromSensor() {
        applyPendingPattern()
        tracking = hasRotation
        if (!tracking) {
            taps.clear()
            _status.value = WallStatus(WallPhase.STARTING)
            publishPoints(null)
            return
        }
        synchronized(rotationLock) { System.arraycopy(rotation, 0, r9, 0, 9) }
        // Phone camera -> world (x east, y up, z south): rows are the rotation's rows 0, 2 and -1.
        val rows = arrayOf(
            floatArrayOf(r9[0], r9[1], r9[2]),
            floatArrayOf(r9[6], r9[7], r9[8]),
            floatArrayOf(-r9[3], -r9[4], -r9[5]),
        )
        Matrix.setIdentityM(sensorView, 0)
        for (row in 0..2) for (col in 0..2) sensorView[col * 4 + row] = rows[col][row]
        val facing = Vec3(-rows[0][2], -rows[1][2], -rows[2][2])

        if (!virtualWall) {
            System.arraycopy(sensorView, 0, view, 0, 16)
            setEye(Vec3.ZERO, facing)
            // Only when the phone is held roughly upright (not pointing at the floor or ceiling).
            val flat = Vec3(facing.x, 0f, facing.z)
            candidate = if (flat.length() > 0.5f) {
                val f = flat.normalized()
                Candidate(null, f * SENSOR_WALL_DISTANCE, f * -1f, onFloor = false)
            } else null
            while (true) {
                taps.poll() ?: break
                if (step == PracticalStep.PLACE) candidate?.let(::placeVirtual)
            }
            _status.value = WallStatus(when {
                virtualWall -> WallPhase.PLACED
                candidate != null -> WallPhase.READY_TO_PLACE
                else -> WallPhase.FIND_WALL
            })
            publishPoints(null)
            return
        }

        // Viewpoint: out from the wall along its normal, turned [orbitDeg] round the pivot.
        Matrix.setRotateM(turn, 0, orbitDeg, 0f, 1f, 0f)
        val out = rotate(turn, n * standDistance)
        val eye = Vec3(pivot.x + out.x, pivot.y, pivot.z + out.z)
        val look = rotate(turn, facing)
        // view = phone turn, then the walk round (inverse turn), then the step to the viewpoint.
        Matrix.setRotateM(turn, 0, -orbitDeg, 0f, 1f, 0f)
        Matrix.multiplyMM(tmp, 0, sensorView, 0, turn, 0)
        Matrix.translateM(view, 0, tmp, 0, -eye.x, -eye.y, -eye.z)
        setEye(eye, look)
        wallVisible = true
        roomLight = c + n * 1.5f + up * 0.6f
        while (true) {
            val t = taps.poll() ?: break
            if (step == PracticalStep.CONVERGENCE) wallPointAt(t[0], t[1])?.let { _convergence.value = it }
        }
        _status.value = WallStatus(WallPhase.PLACED)
        publishPoints(pattern)
    }

    private fun placeVirtual(cand: Candidate) {
        val floor = -SENSOR_EYE_HEIGHT
        floorY = floor
        n = cand.normal
        right = cross(n * -1f, up)
        pivot = cand.position
        val conv = cand.position + right * pattern.offsetU
        c = Vec3(conv.x, floor + pattern.originHeight, conv.z)
        orbitDeg = 0f
        standDistance = SENSOR_WALL_DISTANCE
        virtualWall = true
        _convergence.value = null
        _placedSeed.value = pattern.seed
    }

    private fun rotate(r: FloatArray, v: Vec3): Vec3 {
        v4[0] = v.x; v4[1] = v.y; v4[2] = v.z; v4[3] = 0f
        Matrix.multiplyMV(v4b, 0, r, 0, v4, 0)
        return Vec3(v4b[0], v4b[1], v4b[2])
    }

    /** Where a tap at ([px], [py]) meets the wall's plane, in wall coordinates. */
    private fun wallPointAt(px: Float, py: Float): WallPoint? {
        Matrix.multiplyMM(vp, 0, projection, 0, view, 0)
        if (!Matrix.invertM(invVp, 0, vp, 0)) return null
        val x = 2f * px / viewWidth - 1f
        val y = 1f - 2f * py / viewHeight
        fun unproject(z: Float, out: FloatArray): Vec3 {
            Matrix.multiplyMV(out, 0, invVp, 0, floatArrayOf(x, y, z, 1f), 0)
            return Vec3(out[0] / out[3], out[1] / out[3], out[2] / out[3])
        }
        val near = unproject(-1f, v4)
        val far = unproject(1f, v4b)
        val d = far - near
        val denom = d.dot(n)
        if (abs(denom) < 1e-5f) return null
        val t = (c - near).dot(n) / denom
        if (t < 0f) return null
        val rel = near + d * t - c
        val p = WallPoint(rel.dot(right), rel.dot(up))
        return if (abs(p.u) < 2.5f && abs(p.v) < 2.5f) p else null
    }

    private fun wall(p: WallPoint, out: Float = 0f) = c + right * p.u + up * p.v + n * out

    override fun draw() {
        if (!tracking) return
        if (!placed) { drawCandidate(); return }
        if (!wallVisible) return
        val pat = pattern
        val meas = measurements
        val st = step
        if (virtualWall) drawBoard()
        for (s in pat.stains) drawStain(s)
        // Each measured stain: a line back along its path (as the student read its direction).
        for (s in pat.stains) {
            val mm = meas[s.id] ?: continue
            val (tu, tv) = mm.travel(s)
            val from = wall(s.at, 0.002f)
            val back = (right * -tu + up * -tv)
            segment(from, from + back * 1.3f, 0.004f, 0.001f, CYAN, 0.9f)
        }
        selected?.let { id -> pat.stains.firstOrNull { it.id == id }?.let { ring(wall(it.at, 0.003f), 0.035f, YELLOW) } }
        if (st == PracticalStep.MEASURE) {
            for (s in pat.stains) if (s.id in meas && s.id != selected) ring(wall(s.at, 0.003f), 0.025f, GREEN, dots = 10)
        }
        val conv = _convergence.value
        if (conv != null && st >= PracticalStep.CONVERGENCE) crossMark(conv, CYAN)
        if (conv != null && st >= PracticalStep.ORIGIN) {
            // Strings: out of the wall from each stain, back along its path, at its measured angle.
            for (s in pat.stains) {
                val mm = meas[s.id] ?: continue
                val angle = mm.impactDeg ?: continue
                val (tu, tv) = mm.travel(s)
                val a = Math.toRadians(angle.toDouble())
                val dir = (right * -tu + up * -tv) * cos(a).toFloat() + n * sin(a).toFloat()
                val from = wall(s.at, 0.002f)
                segment(from, from + dir * 1.8f, 0.004f, 0.004f, STRING_RED, 0.75f)
            }
            val origin = wall(conv, originDistance)
            dotted(wall(conv), origin, YELLOW)
            sphere(origin, 0.05f, YELLOW, 0.65f)
        }
        if (st == PracticalStep.RESULTS) {
            crossMark(WallPoint(0f, 0f), GREEN)
            val trueOrigin = wall(WallPoint(0f, 0f), pat.originDistance)
            dotted(wall(WallPoint(0f, 0f)), trueOrigin, GREEN)
            sphere(trueOrigin, 0.045f, GREEN, 0.75f)
        }
    }

    /** Where the pattern will go: a ring on the wall, or on the floor a ring and the wall's foot line. */
    private fun drawCandidate() {
        val cand = candidate ?: return
        val r = cross(cand.normal * -1f, up)
        if (cand.onFloor) {
            disc(cand.position + up * 0.002f, r, up, 0.16f, 0.16f, WHITE, 0.9f, 0.002f)
            segment(cand.position + r * -0.5f + up * 0.004f, cand.position + r * 0.5f + up * 0.004f, 0.012f, 0.004f, YELLOW, 0.9f)
        } else {
            disc(cand.position + cand.normal * 0.002f, r, cand.normal, 0.16f, 0.16f, WHITE, 0.9f, 0.002f)
            disc(cand.position + cand.normal * 0.004f, r, cand.normal, 0.11f, 0.11f, floatArrayOf(0.45f, 0.1f, 0.18f), 0.4f, 0.002f)
        }
    }

    /**
     * Camera view: the virtual wall, a faint board from the floor up with a skirting line at the
     * floor, so the stains read as being on a surface at a known height.
     */
    private fun drawBoard() {
        val floor = floorY ?: return
        val height = 2.4f
        val width = 2.8f
        val foot = Vec3(pivot.x, floor, pivot.z)
        basis(foot + up * (height / 2f) + n * -0.004f, right * width, up * height, n * 0.002f)
        drawCubeModel(m, WHITE, 0.6f, opacity = 0.16f)
        segment(foot + right * (-width / 2f) + up * 0.04f, foot + right * (width / 2f) + up * 0.04f, 0.08f, 0.01f, WALL_EDGE, 0.5f)
        segment(foot + right * (-width / 2f) + up * height, foot + right * (width / 2f) + up * height, 0.006f, 0.002f, CYAN, 0.6f)
    }

    private fun drawStain(s: Stain) {
        val shape = s.shape()
        val major = right * s.travelU + up * s.travelV
        val l = s.lengthMm / 1000f
        val w = s.widthMm / 1000f
        val tail = shape.tailLengthMm / 1000f
        val p = wall(s.at, 0.0015f)
        disc(p, major, n, l, w, BLOOD, 0.25f, 0.0004f)
        disc(p + major * (l / 2f + tail / 2f - w * 0.15f), major, n, tail, shape.tailWidthMm / 1000f, BLOOD, 0.25f, 0.0004f)
        val sat = shape.satelliteMm / 1000f
        disc(p + major * (l / 2f + tail + shape.satelliteGapMm / 1000f), major, n, sat, sat, BLOOD, 0.25f, 0.0004f)
    }

    // ------------------------------------------------------------------ primitives on the wall

    /** A flat ellipse: [length] along [major], [width] across, lying in the plane with normal [normal]. */
    private fun disc(center: Vec3, major: Vec3, normal: Vec3, length: Float, width: Float, color: FloatArray, emissive: Float, thickness: Float) {
        val minor = cross(major, normal)
        basis(center, major * length, normal * thickness, minor * width)
        drawCylinderModel(m, color, emissive)
    }

    /** A thin bar from [a] to [b], [t1] wide (across it, along the wall) and [t2] deep (out of the wall). */
    private fun segment(a: Vec3, b: Vec3, t1: Float, t2: Float, color: FloatArray, emissive: Float) {
        val d = b - a
        val len = d.length()
        if (len < 1e-5f) return
        val x = d * (1f / len)
        var y = cross(x, n)
        if (y.length() < 1e-3f) y = cross(x, up)
        y = y.normalized()
        val z = cross(x, y)
        basis((a + b) * 0.5f, x * len, y * t1, z * t2)
        drawCubeModel(m, color, emissive)
    }

    private fun ring(center: Vec3, radius: Float, color: FloatArray, dots: Int = 14) {
        for (k in 0 until dots) {
            val a = 2.0 * Math.PI * k / dots
            val p = center + right * (cos(a).toFloat() * radius) + up * (sin(a).toFloat() * radius)
            basis(p, right * 0.005f, up * 0.005f, n * 0.002f)
            drawCubeModel(m, color, 0.9f)
        }
    }

    private fun crossMark(p: WallPoint, color: FloatArray) {
        val ctr = wall(p, 0.003f)
        segment(ctr + right * -0.07f, ctr + right * 0.07f, 0.005f, 0.002f, color, 0.95f)
        segment(ctr + up * -0.07f, ctr + up * 0.07f, 0.005f, 0.002f, color, 0.95f)
        ring(ctr, 0.045f, color, dots = 16)
    }

    private fun dotted(a: Vec3, b: Vec3, color: FloatArray) {
        val steps = ((b - a).length() / 0.04f).toInt().coerceIn(2, 60)
        for (i in 1 until steps) {
            val p = a + (b - a) * (i.toFloat() / steps)
            basis(p, right * 0.006f, up * 0.006f, n * 0.006f)
            drawCubeModel(m, color, 0.9f)
        }
    }

    private fun sphere(center: Vec3, radius: Float, color: FloatArray, opacity: Float) {
        basis(center, right * (radius * 2), up * (radius * 2), n * (radius * 2))
        drawSphereModel(m, color, 0.8f, opacity)
    }

    /** Model matrix with the unit primitive's x, y, z axes mapped to [x], [y], [z], centred at [o]. */
    private fun basis(o: Vec3, x: Vec3, y: Vec3, z: Vec3) {
        m[0] = x.x; m[1] = x.y; m[2] = x.z; m[3] = 0f
        m[4] = y.x; m[5] = y.y; m[6] = y.z; m[7] = 0f
        m[8] = z.x; m[9] = z.y; m[10] = z.z; m[11] = 0f
        m[12] = o.x; m[13] = o.y; m[14] = o.z; m[15] = 1f
    }

    // ------------------------------------------------------------------ screen positions

    private fun project(p: Vec3): ScreenPoint? {
        v4[0] = p.x; v4[1] = p.y; v4[2] = p.z; v4[3] = 1f
        Matrix.multiplyMV(v4b, 0, view, 0, v4, 0)
        Matrix.multiplyMV(v4, 0, projection, 0, v4b, 0)
        val w = v4[3]
        if (w <= 0.01f) return null
        val px = (v4[0] / w * 0.5f + 0.5f) * surfaceWidth
        val py = (1f - (v4[1] / w * 0.5f + 0.5f)) * surfaceHeight
        return if (px in -50f..(surfaceWidth + 50f) && py in -50f..(surfaceHeight + 50f)) ScreenPoint(px, py) else null
    }

    private fun publishPoints(pat: BloodstainPattern?) {
        val next = if (pat == null) PracticalPoints() else {
            val stains = HashMap<Int, ScreenPoint>()
            for (s in pat.stains) project(wall(s.at))?.let { stains[s.id] = it }
            val conv = _convergence.value
            PracticalPoints(
                stains = stains,
                convergence = conv?.let { project(wall(it)) },
                origin = when {
                    step == PracticalStep.RESULTS -> project(wall(WallPoint(0f, 0f), pat.originDistance))
                    conv != null && step >= PracticalStep.ORIGIN -> project(wall(conv, originDistance))
                    else -> null
                },
            )
        }
        // Only re-publish real moves, so the overlay doesn't recompose for sub-pixel tremble.
        if (!samePoints(_points.value, next)) _points.value = next
    }

    private fun samePoints(a: PracticalPoints, b: PracticalPoints): Boolean {
        fun near(p: ScreenPoint?, q: ScreenPoint?) =
            if (p == null || q == null) p == q else abs(p.x - q.x) < 1f && abs(p.y - q.y) < 1f
        if (a.stains.keys != b.stains.keys) return false
        if (a.stains.any { (k, p) -> !near(p, b.stains[k]) }) return false
        return near(a.convergence, b.convergence) && near(a.origin, b.origin)
    }

    private companion object {
        val BLOOD = floatArrayOf(0.42f, 0.02f, 0.04f)
        val CYAN = floatArrayOf(0.24f, 0.89f, 0.95f)
        val YELLOW = floatArrayOf(0.96f, 0.86f, 0.24f)
        val GREEN = floatArrayOf(0.3f, 0.9f, 0.5f)
        val WHITE = floatArrayOf(0.95f, 0.95f, 0.95f)
        val STRING_RED = floatArrayOf(0.95f, 0.15f, 0.25f)
        val WALL_EDGE = floatArrayOf(0.35f, 0.35f, 0.38f)

        /** Camera view: how far ahead of the phone the virtual wall goes, in metres. */
        const val SENSOR_WALL_DISTANCE = 1.6f
        /** Camera view: how far above the floor the phone is assumed to be held, in metres. */
        const val SENSOR_EYE_HEIGHT = 1.4f

        fun cross(a: Vec3, b: Vec3) = Vec3(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)
    }
}
