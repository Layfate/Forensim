package com.forensim.app.feature.ar

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.opengl.Matrix
import android.os.SystemClock
import com.forensim.app.engine.math.Vec3
import com.forensim.app.engine.renderer.GlesRenderer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.exp

/**
 * "Scan evidence": the live camera, and on a recognised picture ([ImageScanner]) a cyan frame
 * round it, a scan sweep when it is first found, and its evidence file as a hologram card
 * ([HoloCard]) standing beside it in the same plane, following the picture as the phone moves.
 * The card goes on the side of the picture that is "up" on screen, so its text is never upside down.
 *
 * Like extended tracking: each sighting fixes the picture's place in the room using the phone's
 * rotation sensor ([onRotation]), so when the picture leaves the view (or the scanner misses a few
 * frames) the frame and card stay where they were while the phone turns. A different picture
 * replaces them. The card keeps its size in the room once placed: move closer, or pinch
 * ([userZoom]), to make it bigger.
 */
class ScanRenderer(assets: AssetManager, private val feed: CameraFeed) : GlesRenderer(assets) {
    /** Set once the camera's lens data and OpenCV are available. */
    @Volatile var scanner: ImageScanner? = null

    private val _found = MutableStateFlow<ScanTarget?>(null)
    /** The picture whose evidence file is shown (still set while it is held in place out of view). */
    val found: StateFlow<ScanTarget?> = _found.asStateFlow()

    private val _tracking = MutableStateFlow(false)
    /** Whether the picture is in view right now (false while it is only held in place). */
    val tracking: StateFlow<Boolean> = _tracking.asStateFlow()

    /** The user's pinch zoom on the card (1 = as placed). */
    @Volatile var userZoom = 1f
        set(v) { field = v.coerceIn(MIN_ZOOM, MAX_ZOOM) }

    private val card = HoloCard()
    private var viewWidth = 1
    private var viewHeight = 1
    private val target = FloatArray(16)
    private val smooth = FloatArray(16)
    private val local = FloatArray(16)
    private val cardModel = FloatArray(16)
    private val viewProj = FloatArray(16)
    private val m = FloatArray(16)
    private var current: ScanHit? = null
    private var foundAt = 0L
    private var visible = false
    private val fitModel = FloatArray(16)
    private val fitMvp = FloatArray(16)
    private val corner = FloatArray(4)
    private val clip = FloatArray(4)
    /** 1: card above the picture, -1: below. */
    private var side = 1f
    /** Card scale from fitting it on screen; 0 = not fitted yet. Settles after [FIT_MS], then stays. */
    private var fit = 0f
    private var lastFitAt = 0L
    /** The scale actually drawn: [fit] × [userZoom], eased. */
    private var shown = 0f
    private var fitStartedAt = 0L
    @Volatile private var refitRequested = false

    // Rotation sensor: recent phone orientations (3x3 row-major, screen axes -> room), with times,
    // so a sighting is placed in the room using the orientation the phone had when it was seen.
    private val lock = Any()
    private val history = Array(HISTORY) { FloatArray(9) }
    private val historyTime = LongArray(HISTORY)
    private var historyCount = 0
    private var historyNext = 0
    private val rNow = FloatArray(9)
    private val rThen = FloatArray(9)
    private val r4 = FloatArray(16)
    /** The picture's matrix in the room (rotation sensor's frame); valid when [anchored]. */
    private val anchor = FloatArray(16)
    private var anchored = false
    private var anchorTime = 0L

    /** Screen rows (px from the top of the view) the card must stay between: under the status chip, above the bottom panel. */
    @Volatile var safeTopPx = 0f
    @Volatile var safeBottomPx = Float.MAX_VALUE

    init {
        clearColor = floatArrayOf(0f, 0f, 0f)
        ambient = 0.6f
        flashlight = 0f
    }

    /** The card for the picture in view ([HoloCardArt] bitmap, recycled after upload), or null to hide it. */
    fun showCard(bitmap: Bitmap?) = card.show(bitmap)

    /** Undo the pinch zoom and fit the card on screen again (double tap). */
    fun resetZoom() { userZoom = 1f; refitRequested = true }

    /**
     * Latest phone orientation: a 3x3 row-major matrix mapping phone axes as the screen shows them
     * (x right, y up the screen, z out of it: the camera's GL axes) to east-north-up.
     */
    fun onRotation(r: FloatArray) {
        synchronized(lock) {
            System.arraycopy(r, 0, history[historyNext], 0, 9)
            historyTime[historyNext] = System.nanoTime()
            historyNext = (historyNext + 1) % HISTORY
            historyCount = minOf(historyCount + 1, HISTORY)
        }
    }

    /** The orientation recorded nearest [time] (System.nanoTime) into [out]; false if none yet. */
    private fun rotationAt(time: Long, out: FloatArray): Boolean = synchronized(lock) {
        if (historyCount == 0) return false
        var best = -1
        var bestGap = Long.MAX_VALUE
        for (i in 0 until historyCount) {
            val gap = kotlin.math.abs(historyTime[i] - time)
            if (gap < bestGap) { bestGap = gap; best = i }
        }
        System.arraycopy(history[best], 0, out, 0, 9)
        true
    }

    /** [r] (3x3 row-major) as a 4x4 column-major matrix, or its inverse (transpose) with [inverse]. */
    private fun toMat4(r: FloatArray, out: FloatArray, inverse: Boolean) {
        Matrix.setIdentityM(out, 0)
        for (row in 0..2) for (col in 0..2) out[col * 4 + row] = if (inverse) r[col * 3 + row] else r[row * 3 + col]
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        super.onSurfaceCreated(gl, config)
        feed.onGlCreated()
        card.onGlCreated()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        super.onSurfaceChanged(gl, width, height)
        viewWidth = width; viewHeight = height
    }

    override fun drawBackground() = feed.draw(viewWidth, viewHeight)

    override fun update(dt: Float) {
        val now = System.nanoTime()
        val hit = scanner?.latest?.takeIf { now - it.pose.timeNanos < FRESH_NS }
        val newPicture = hit != null && current?.target?.key != hit.target.key

        if (hit != null && (anchorTime != hit.pose.timeNanos || newPicture)) {
            // A new sighting: where the picture is in the room, using the phone's orientation
            // when the camera frame was taken.
            CvPose.toGl(hit.pose, target)
            anchored = rotationAt(hit.pose.timeNanos - CAPTURE_LAG_NS, rThen)
            if (anchored) { toMat4(rThen, r4, inverse = false); Matrix.multiplyMM(anchor, 0, r4, 0, target, 0) }
            anchorTime = hit.pose.timeNanos
            current = hit
        }
        val cur = current
        if (cur == null) { visible = false; return }

        val held = anchored && rotationAt(now, rNow)
        if (held) {
            // The picture seen from where the phone points now (sensor-predicted, so it also keeps up
            // between camera frames and when the picture leaves the view).
            toMat4(rNow, r4, inverse = true)
            Matrix.multiplyMM(target, 0, r4, 0, anchor, 0)
        } else if (hit == null) {
            // No rotation sensor: hide when the picture is out of view, forget it a little later.
            visible = false
            _tracking.value = false
            if (now - cur.pose.timeNanos > FORGET_NS) { current = null; _found.value = null }
            return
        }

        if (newPicture || !visible) {
            // Newly found (or back in view without a sensor): jump there, no gliding in from the old place.
            System.arraycopy(target, 0, smooth, 0, 16)
            if (newPicture) {
                foundAt = SystemClock.uptimeMillis()
                fit = 0f; shown = 0f; side = 1f; userZoom = 1f
                fitStartedAt = foundAt
            }
        } else {
            // Smooth out the measurement's tremble while staying quick to follow real motion.
            val k = 1f - exp(-dt * (if (hit != null) 18f else 30f))
            for (i in 0 until 16) smooth[i] += (target[i] - smooth[i]) * k
        }
        visible = true
        _tracking.value = hit != null
        _found.value = cur.target
        Matrix.setIdentityM(view, 0)
        setEye(Vec3.ZERO, Vec3(0f, 0f, -1f))
        CvPose.projection(cur.pose, viewWidth, viewHeight, NEAR, FAR, projection)
    }

    override fun draw() {
        val hit = current ?: return
        if (!visible) return
        val w = hit.widthM
        val h = hit.heightM
        // Corner brackets round the picture, just above the paper.
        val t = 0.0025f
        val arm = minOf(w, h) * 0.22f
        for ((sx, sy) in listOf(-1f to 1f, 1f to 1f, 1f to -1f, -1f to -1f)) {
            val cx = sx * (w / 2 + 0.004f)
            val cy = sy * (h / 2 + 0.004f)
            bar(cx - sx * arm / 2, cy, arm, t)
            bar(cx, cy - sy * arm / 2, t, arm)
        }
        // Scan sweep for the first moment after the picture is found.
        val s = (SystemClock.uptimeMillis() - foundAt) / 700f
        if (s < 1f) bar(0f, h / 2 - h * s, w, 0.003f, glow = 1f)
    }

    /** A flat glowing bar in the picture's plane, centred at ([x], [y]), [sx] by [sy] metres. */
    private fun bar(x: Float, y: Float, sx: Float, sy: Float, glow: Float = 0.9f) {
        System.arraycopy(smooth, 0, m, 0, 16)
        Matrix.translateM(m, 0, x, y, 0.002f)
        Matrix.scaleM(m, 0, sx, sy, 0.001f)
        drawCubeModel(m, CYAN, glow)
    }

    override fun drawOverlay() {
        val hit = current ?: return
        if (!visible || !card.visible) return
        // Which way is "up" on screen for the picture: its y axis (view = identity, so the
        // matrix's y column is already in camera space). Upside down on screen: flip the card.
        val flip = if (smooth[5] < 0f) -1f else 1f
        Matrix.multiplyMM(viewProj, 0, projection, 0, view, 0)

        // The card goes above the picture, or below it when there is more room there, as big as
        // fits between the status chip and the bottom panel (so no part of it is cut off).
        val nowMs = SystemClock.uptimeMillis()
        if (refitRequested) { refitRequested = false; fitStartedAt = nowMs }
        if (nowMs - fitStartedAt < FIT_MS || fit <= 0f) {
            val above = fitScale(hit, flip, 1f)
            val below = fitScale(hit, flip, -1f)
            if (side > 0f && below > above + SIDE_SWITCH) side = -1f
            else if (side < 0f && above > below + SIDE_SWITCH) side = 1f
            val want = (if (side > 0f) above else below).takeIf { it > 0f } ?: MIN_SCALE
            // Ease size changes so the card doesn't pump while it settles.
            val dt = ((nowMs - lastFitAt) / 1000f).coerceIn(0f, 0.1f)
            fit = if (fit <= 0f) want else fit + (want - fit) * (1f - exp(-dt * 10f))
        }
        lastFitAt = nowMs
        // Once settled the card keeps its size in the room (closer = bigger), times the pinch zoom.
        shown += (fit * userZoom - shown) * (if (shown <= 0f) 1f else 0.25f)

        cardModel(hit, flip, side, shown, cardModel)
        card.draw(viewProj, cardModel)
    }

    /** The card's model matrix, scaled by [scale], on [side] (1 above, -1 below) of the picture. */
    private fun cardModel(hit: ScanHit, flip: Float, side: Float, scale: Float, out: FloatArray) {
        val width = hit.widthM * 1.15f * scale
        val height = width * card.heightPerWidth
        val gap = hit.widthM * 0.06f
        HoloCard.model(local, Vec3(0f, side * flip * (hit.heightM / 2 + gap + height / 2), 0.004f),
            Vec3(flip, 0f, 0f), Vec3(0f, flip, 0f), width, card.heightPerWidth)
        Matrix.multiplyMM(out, 0, smooth, 0, local, 0)
    }

    /** The largest scale (up to [MAX_SCALE]) at which the card on [side] is fully on screen; 0 if none. */
    private fun fitScale(hit: ScanHit, flip: Float, side: Float): Float {
        val top = 1f - 2f * (safeTopPx / viewHeight) - MARGIN
        val bottom = -1f + 2f * ((viewHeight - safeBottomPx) / viewHeight) + MARGIN
        var s = MAX_SCALE
        while (s >= MIN_SCALE) {
            cardModel(hit, flip, side, s, fitModel)
            Matrix.multiplyMM(fitMvp, 0, viewProj, 0, fitModel, 0)
            var ok = true
            for ((cx, cy) in CORNERS) {
                corner[0] = cx; corner[1] = cy; corner[2] = 0f; corner[3] = 1f
                Matrix.multiplyMV(clip, 0, fitMvp, 0, corner, 0)
                if (clip[3] <= 0f) { ok = false; break }
                val x = clip[0] / clip[3]
                val y = clip[1] / clip[3]
                if (x < -1f + MARGIN || x > 1f - MARGIN || y > top || y < bottom) { ok = false; break }
            }
            if (ok) return s
            s -= 0.05f
        }
        return 0f
    }

    private companion object {
        val CYAN = floatArrayOf(0.24f, 0.89f, 0.95f)
        /** A sighting older than this no longer counts as "in view". */
        const val FRESH_NS = 400_000_000L
        /** Out of view this long: the picture is forgotten (its card is hidden). */
        const val FORGET_NS = 1_500_000_000L
        /** Camera frames are measured this long before the scanner stamps them (rough). */
        const val CAPTURE_LAG_NS = 50_000_000L
        /** Phone orientations kept (about half a second at the game sensor rate). */
        const val HISTORY = 32
        /** How long after a picture is found the card keeps fitting itself on screen. */
        const val FIT_MS = 900L
        const val MIN_ZOOM = 0.5f
        const val MAX_ZOOM = 4f
        const val NEAR = 0.02f
        const val FAR = 20f
        /** Card size range relative to the picture (1 = 1.15 Ã— its width). */
        const val MAX_SCALE = 1.6f
        const val MIN_SCALE = 0.45f
        /** How much bigger the other side's fit must be before the card moves there. */
        const val SIDE_SWITCH = 0.15f
        /** Free space kept round the card, in normalised screen units. */
        const val MARGIN = 0.03f
        val CORNERS = listOf(-0.5f to -0.5f, 0.5f to -0.5f, -0.5f to 0.5f, 0.5f to 0.5f)
    }
}
