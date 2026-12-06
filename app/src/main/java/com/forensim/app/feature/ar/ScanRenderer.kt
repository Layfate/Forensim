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
 */
class ScanRenderer(assets: AssetManager, private val feed: CameraFeed) : GlesRenderer(assets) {
    /** Set once the camera's lens data and OpenCV are available. */
    @Volatile var scanner: ImageScanner? = null

    private val _found = MutableStateFlow<ScanTarget?>(null)
    /** The picture in view right now (null when none). */
    val found: StateFlow<ScanTarget?> = _found.asStateFlow()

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

    init {
        clearColor = floatArrayOf(0f, 0f, 0f)
        ambient = 0.6f
        flashlight = 0f
    }

    /** The card for the picture in view ([HoloCardArt] bitmap, recycled after upload), or null to hide it. */
    fun showCard(bitmap: Bitmap?) = card.show(bitmap)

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
        val hit = scanner?.latest?.takeIf { System.nanoTime() - it.pose.timeNanos < FRESH_NS }
        if (hit == null) {
            visible = false
            if (current != null && System.nanoTime() - current!!.pose.timeNanos > FORGET_NS) {
                current = null
                _found.value = null
            }
            return
        }
        CvPose.toGl(hit.pose, target)
        if (current?.target?.key != hit.target.key || !visible) {
            // Newly found (or back in view): jump there, no gliding in from the old place.
            System.arraycopy(target, 0, smooth, 0, 16)
            if (current?.target?.key != hit.target.key) foundAt = SystemClock.uptimeMillis()
        } else {
            // Smooth out the measurement's tremble while staying quick to follow real motion.
            val k = 1f - exp(-dt * 18f)
            for (i in 0 until 16) smooth[i] += (target[i] - smooth[i]) * k
        }
        current = hit
        visible = true
        _found.value = hit.target
        Matrix.setIdentityM(view, 0)
        setEye(Vec3.ZERO, Vec3(0f, 0f, -1f))
        CvPose.projection(hit.pose, viewWidth, viewHeight, NEAR, FAR, projection)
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
        val width = hit.widthM * 1.15f
        val height = width * card.heightPerWidth
        val gap = hit.widthM * 0.08f
        HoloCard.model(local, Vec3(0f, flip * (hit.heightM / 2 + gap + height / 2), 0.004f),
            Vec3(flip, 0f, 0f), Vec3(0f, flip, 0f), width, card.heightPerWidth)
        Matrix.multiplyMM(cardModel, 0, smooth, 0, local, 0)
        Matrix.multiplyMM(viewProj, 0, projection, 0, view, 0)
        card.draw(viewProj, cardModel)
    }

    private companion object {
        val CYAN = floatArrayOf(0.24f, 0.89f, 0.95f)
        /** A sighting older than this no longer counts as "in view". */
        const val FRESH_NS = 400_000_000L
        /** Out of view this long: the picture is forgotten (its card is hidden). */
        const val FORGET_NS = 1_500_000_000L
        const val NEAR = 0.02f
        const val FAR = 20f
    }
}
