package com.forensim.app.feature.ar

import android.content.res.AssetManager
import android.opengl.Matrix
import android.util.Log
import com.forensim.app.engine.math.Vec3
import com.forensim.app.engine.scene.EvidenceType
import com.google.ar.core.Anchor
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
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

/** What the AR view is doing, for the hint at the bottom of the screen. */
enum class ArPhase { STARTING, SEARCHING, READY_TO_PLACE, PLACED, TRACKING_LOST }

data class ArStatus(val phase: ArPhase = ArPhase.STARTING, val problem: String? = null)

/**
 * Real AR: the phone camera fills the screen (ARCore), flat surfaces are found as the phone
 * moves, and one evidence specimen is placed life-size on a table or floor with a tap.
 * A ring in the middle of the screen shows where it will land. Drag sideways to turn it and
 * pinch to enlarge it (small items like a bullet are easier to inspect at 2-4x).
 *
 * Reuses the app's own GL renderer and .glb models: ARCore only supplies the camera image, the
 * camera's view and projection, and the surfaces.
 */
class ArEvidenceRenderer(
    type: EvidenceType,
    private val session: Session,
    assets: AssetManager,
    /** Display rotation (Surface.ROTATION_*), read when the surface size changes. */
    private val displayRotation: () -> Int,
) : SpecimenRenderer(type, assets) {
    private val taps = ConcurrentLinkedQueue<FloatArray>()
    @Volatile private var clearRequested = false

    private val _status = MutableStateFlow(ArStatus())
    val status: StateFlow<ArStatus> = _status.asStateFlow()

    private var anchor: Anchor? = null
    private var viewWidth = 1
    private var viewHeight = 1
    private var geometryDirty = true

    private val background = ArCameraBackground()

    private val anchorMatrix = FloatArray(16)
    private val m = FloatArray(16)
    private var reticle: Pose? = null
    private var frame: Frame? = null

    init {
        ambient = 0.45f
        flashlight = 0.5f
    }

    /** Queue a tap (view pixels) to place or move the specimen; handled on the GL thread. */
    fun tap(x: Float, y: Float) { taps.add(floatArrayOf(x, y)) }

    /** Remove the placed specimen so it can be placed again. */
    fun clear() { clearRequested = true }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        super.onSurfaceCreated(gl, config)
        background.onSurfaceCreated(session)
        geometryDirty = true
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        super.onSurfaceChanged(gl, width, height)
        viewWidth = width; viewHeight = height
        geometryDirty = true
    }

    override fun update(dt: Float) {
        if (geometryDirty) {
            session.setDisplayGeometry(displayRotation(), viewWidth, viewHeight)
            geometryDirty = false
        }
        val f = try {
            session.update()
        } catch (e: SessionPausedException) {
            frame = null; return
        } catch (e: Exception) {
            Log.w("ForensimAR", "ARCore update failed: ${e.message}")
            frame = null; return
        }
        frame = f
        background.update(f)
        val camera = f.camera
        if (clearRequested) { anchor?.detach(); anchor = null; clearRequested = false }

        if (camera.trackingState != TrackingState.TRACKING) {
            reticle = null
            taps.clear()
            val why = when (camera.trackingFailureReason) {
                TrackingFailureReason.INSUFFICIENT_LIGHT -> "Too dark. Turn on a light."
                TrackingFailureReason.EXCESSIVE_MOTION -> "Moving too fast. Move the phone slowly."
                TrackingFailureReason.INSUFFICIENT_FEATURES -> "Point at a surface with some texture (not a plain white wall)."
                TrackingFailureReason.CAMERA_UNAVAILABLE -> "The camera is in use by another app."
                else -> null
            }
            _status.value = ArStatus(if (anchor != null) ArPhase.TRACKING_LOST else ArPhase.STARTING, why)
            return
        }

        camera.getProjectionMatrix(projection, 0, 0.03f, 30f)
        camera.getViewMatrix(view, 0)
        val pose = camera.displayOrientedPose
        val forward = pose.zAxis.let { Vec3(-it[0], -it[1], -it[2]) }
        setEye(Vec3(pose.tx(), pose.ty(), pose.tz()), forward)
        f.lightEstimate?.takeIf { it.state == com.google.ar.core.LightEstimate.State.VALID }?.let {
            ambient = (it.pixelIntensity * 0.75f).coerceIn(0.25f, 0.75f)
        }

        // Where a tap in the middle of the screen would land: shown as a ring.
        reticle = hitSurface(f, viewWidth / 2f, viewHeight / 2f)
        while (true) {
            val t = taps.poll() ?: break
            hitSurface(f, t[0], t[1])?.let { hit ->
                anchor?.detach()
                anchor = session.createAnchor(hit)
            }
        }
        val a = anchor
        _status.value = ArStatus(when {
            a != null && a.trackingState == TrackingState.TRACKING -> ArPhase.PLACED
            a != null -> ArPhase.TRACKING_LOST
            reticle != null -> ArPhase.READY_TO_PLACE
            else -> ArPhase.SEARCHING
        })
    }

    /** First hit on a detected surface (inside its outline), facing up for floors and tables. */
    private fun hitSurface(f: Frame, x: Float, y: Float): Pose? =
        f.hitTest(x, y).firstOrNull { hit ->
            val t = hit.trackable
            t is Plane && t.isPoseInPolygon(hit.hitPose) && t.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                t.trackingState == TrackingState.TRACKING
        }?.hitPose

    override fun drawBackground() = background.draw(frame)

    override fun draw() {
        if (frame?.camera?.trackingState != TrackingState.TRACKING) return
        val a = anchor
        if (a != null && a.trackingState == TrackingState.TRACKING) {
            a.pose.toMatrix(anchorMatrix, 0)
            roomLight = Vec3(anchorMatrix[12], anchorMatrix[13] + 1.5f, anchorMatrix[14])
            drawSpecimen(anchorMatrix)
        } else {
            reticle?.let { p ->
                p.toMatrix(m, 0)
                // A flat white ring (thin disc with a darker centre) marking where it will go.
                val ring = m.copyOf()
                Matrix.scaleM(ring, 0, 0.16f, 0.002f, 0.16f)
                drawCylinderModel(ring, floatArrayOf(0.95f, 0.95f, 0.95f), 0.9f)
                val inner = m.copyOf()
                Matrix.translateM(inner, 0, 0f, 0.0015f, 0f)
                Matrix.scaleM(inner, 0, 0.12f, 0.002f, 0.12f)
                drawCylinderModel(inner, floatArrayOf(0.45f, 0.1f, 0.18f), 0.4f)
            }
        }
    }
}
