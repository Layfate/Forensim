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
 * lying exactly on its edges ([PictureFrame]), a scan sweep when it is first found, and its evidence
 * file as a hologram card ([HoloCard]) above or below it. The card follows the picture but always
 * faces the viewer, level with the screen, so its text is never tilted, skewed or upside down.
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
    private val frame = PictureFrame()
    /** Steadies the picture's pose: in the room while [anchored], otherwise relative to the camera. */
    private val filter = PoseFilter()
    private var opacity = 1f
    private var viewWidth = 1
    private var viewHeight = 1
    private val target = FloatArray(16)
    private val smooth = FloatArray(16)
    private val cardModel = FloatArray(16)
    private val viewProj = FloatArray(16)
    private val toCamera = FloatArray(16)
    /** The picture as the viewer sees it, at its centre's distance [depth]: centre x, top and bottom (metres). */
    private var depth = 0f
    private var midX = 0f
    private var topY = 0f
    private var bottomY = 0f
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

    /**
     * The phone's orientation at [time] (System.nanoTime) into [out], blended between the readings
     * just before and after it (they are so close together that blending the numbers is exact enough);
     * the nearest reading outside the recorded span. False if there are none yet.
     */
    private fun rotationAt(time: Long, out: FloatArray): Boolean = synchronized(lock) {
        if (historyCount == 0) return false
        var before = -1
        var after = -1
        for (i in 0 until historyCount) {
            val t = historyTime[i]
            if (t <= time) { if (before < 0 || t > historyTime[before]) before = i }
            else if (after < 0 || t < historyTime[after]) after = i
        }
        val a = history[if (before >= 0) before else after]
        val b = history[if (after >= 0) after else before]
        val f = if (before < 0 || after < 0) 0f
            else ((time - historyTime[before]).toDouble() / (historyTime[after] - historyTime[before])).toFloat()
        for (i in 0..8) out[i] = a[i] + (b[i] - a[i]) * f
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
        frame.onGlCreated()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        super.onSurfaceChanged(gl, width, height)
        viewWidth = width; viewHeight = height
    }

    override fun drawBackground() = feed.draw(viewWidth, viewHeight)

    override fun update(dt: Float) {
        // The camera image about to be shown, and when it was taken: everything is placed for that
        // moment (not for "now"), so the frame doesn't run ahead of the picture when the phone turns.
        feed.latch()
        val now = System.nanoTime()
        val shownAt = feed.frameTimeNanos.takeIf { it != 0L && now - it < FRESH_NS } ?: now
        val hit = scanner?.latest?.takeIf { now - it.pose.timeNanos < FRESH_NS }
        val newPicture = hit != null && current?.target?.key != hit.target.key

        if (hit != null && (anchorTime != hit.pose.timeNanos || newPicture)) {
            // A new sighting: where the picture is in the room, using the phone's orientation
            // when the camera frame was taken.
            CvPose.toGl(hit.pose, target)
            val wasAnchored = anchored
            anchored = rotationAt(hit.pose.timeNanos, rThen)
            if (anchored) { toMat4(rThen, r4, inverse = false); Matrix.multiplyMM(anchor, 0, r4, 0, target, 0) }
            else System.arraycopy(target, 0, anchor, 0, 16)
            // Positions in the room and relative to the camera don't mix: start again when that changes.
            if (wasAnchored != anchored) visible = false
            anchorTime = hit.pose.timeNanos
            current = hit
        }
        val cur = current
        if (cur == null) { visible = false; return }

        val held = anchored && rotationAt(shownAt, rNow)
        if (!held && hit == null) {
            // No rotation sensor: hide when the picture is out of view, forget it a little later.
            visible = false
            _tracking.value = false
            if (now - cur.pose.timeNanos > FORGET_NS) { current = null; _found.value = null }
            return
        }

        if (newPicture || !visible) {
            // Newly found (or back in view without a sensor): jump there, no gliding in from the old place.
            filter.snap(anchor)
            if (newPicture) {
                foundAt = SystemClock.uptimeMillis()
                fit = 0f; shown = 0f; side = 1f; userZoom = 1f
                fitStartedAt = foundAt
            }
        } else {
            // Steadied in the room, so turning the phone is followed without any delay.
            val t = cur.pose.translation
            filter.follow(anchor, dt, kotlin.math.sqrt(t[0] * t[0] + t[1] * t[1] + t[2] * t[2]))
        }
        if (held) {
            // The picture seen from where the phone pointed when the image on screen was taken (also
            // keeps up between camera frames and when the picture leaves the view).
            filter.toMatrix(target)
            toMat4(rNow, toCamera, inverse = true)
            Matrix.multiplyMM(smooth, 0, toCamera, 0, target, 0)
        } else {
            filter.toMatrix(smooth)
        }
        visible = true
        // Dimmer while it is only held in place: less certain than a live sighting.
        opacity += ((if (hit != null) 1f else 0.5f) - opacity) * (1f - exp(-dt * 8f))
        _tracking.value = hit != null
        _found.value = cur.target
        Matrix.setIdentityM(view, 0)
        setEye(Vec3.ZERO, Vec3(0f, 0f, -1f))
        CvPose.projection(cur.pose, viewWidth, viewHeight, NEAR, FAR, projection)
    }

    /** Nothing solid in this scene: the frame and the card are drawn in [drawOverlay]. */
    override fun draw() = Unit

    override fun drawOverlay() {
        val hit = current ?: return
        if (!visible) return
        Matrix.multiplyMM(viewProj, 0, projection, 0, view, 0)
        frame.draw(viewProj, smooth, hit.widthM, hit.heightM, SystemClock.uptimeMillis() - foundAt, opacity)
        if (!card.visible || !measure(hit)) return

        // The card goes above the picture, or below it when there is more room there, as big as
        // fits between the status chip and the bottom panel (so no part of it is cut off).
        val nowMs = SystemClock.uptimeMillis()
        if (refitRequested) { refitRequested = false; fitStartedAt = nowMs }
        if (nowMs - fitStartedAt < FIT_MS || fit <= 0f) {
            val above = fitScale(hit, 1f)
            val below = fitScale(hit, -1f)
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

        placeCard(hit, side, shown, cardModel)
        card.draw(viewProj, cardModel)
    }

    /** Works out [depth], [midX], [topY] and [bottomY]; false if part of the picture is behind the camera. */
    private fun measure(hit: ScanHit): Boolean {
        depth = -smooth[14]
        if (depth <= NEAR) return false
        midX = smooth[12]
        topY = -Float.MAX_VALUE
        bottomY = Float.MAX_VALUE
        for ((cx, cy) in CORNERS) {
            corner[0] = cx * hit.widthM; corner[1] = cy * hit.heightM; corner[2] = 0f; corner[3] = 1f
            Matrix.multiplyMV(clip, 0, smooth, 0, corner, 0)
            if (-clip[2] <= NEAR) return false
            // As if every corner were at the centre's distance, where the card stands.
            val y = clip[1] / -clip[2] * depth
            topY = maxOf(topY, y)
            bottomY = minOf(bottomY, y)
        }
        return true
    }

    /**
     * The card's model matrix, scaled by [scale], above ([side] 1) or below (-1) the picture: upright
     * and facing the camera, moved sideways a little when that keeps it on screen.
     */
    private fun placeCard(hit: ScanHit, side: Float, scale: Float, out: FloatArray) {
        val width = hit.widthM * 1.15f * scale
        val height = width * card.heightPerWidth
        val gap = hit.widthM * 0.06f
        val y = if (side > 0f) topY + gap + height / 2 else bottomY - gap - height / 2
        // Screen edges at this distance, half a card inwards.
        val left = (projection[8] - 1f + MARGIN) * depth / projection[0] + width / 2
        val right = (projection[8] + 1f - MARGIN) * depth / projection[0] - width / 2
        val reach = hit.widthM * 0.4f
        val x = if (left < right) midX + (midX.coerceIn(left, right) - midX).coerceIn(-reach, reach) else midX
        HoloCard.model(out, Vec3(x, y, -depth), Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f), width, card.heightPerWidth)
    }

    /** The largest scale (up to [MAX_SCALE]) at which the card on [side] is fully on screen; 0 if none. */
    private fun fitScale(hit: ScanHit, side: Float): Float {
        val top = 1f - 2f * (safeTopPx / viewHeight) - MARGIN
        val bottom = -1f + 2f * ((viewHeight - safeBottomPx) / viewHeight) + MARGIN
        var s = MAX_SCALE
        while (s >= MIN_SCALE) {
            placeCard(hit, side, s, fitModel)
            Matrix.multiplyMM(fitMvp, 0, viewProj, 0, fitModel, 0)
            var ok = true
            for ((cx, cy) in CORNERS) {
                corner[0] = cx; corner[1] = cy; corner[2] = 0f; corner[3] = 1f
                Matrix.multiplyMV(clip, 0, fitMvp, 0, corner, 0)
                if (clip[3] <= 0f) { ok = false; break }
                val x = clip[0] / clip[3]
                val y = clip[1] / clip[3]
                if (x < -1f + MARGIN - ROUNDING || x > 1f - MARGIN + ROUNDING || y > top || y < bottom) { ok = false; break }
            }
            if (ok) return s
            s -= 0.05f
        }
        return 0f
    }

    private companion object {
        /** A sighting older than this no longer counts as "in view". */
        const val FRESH_NS = 400_000_000L
        /** Out of view this long: the picture is forgotten (its card is hidden). */
        const val FORGET_NS = 1_500_000_000L
        /** Phone orientations kept (about half a second at the game sensor rate). */
        const val HISTORY = 32
        /** How long after a picture is found the card keeps fitting itself on screen. */
        const val FIT_MS = 900L
        const val MIN_ZOOM = 0.5f
        const val MAX_ZOOM = 4f
        const val NEAR = 0.02f
        const val FAR = 20f
        /** Card size range relative to the picture (1 = 1.15 × its width). */
        const val MAX_SCALE = 1.6f
        const val MIN_SCALE = 0.45f
        /** How much bigger the other side's fit must be before the card moves there. */
        const val SIDE_SWITCH = 0.15f
        /** Free space kept round the card, in normalised screen units. */
        const val MARGIN = 0.03f
        /** Lets a card moved exactly to the margin still count as fitting. */
        const val ROUNDING = 0.001f
        val CORNERS = listOf(-0.5f to -0.5f, 0.5f to -0.5f, -0.5f to 0.5f, 0.5f to 0.5f)
    }
}
