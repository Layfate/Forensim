package com.forensim.app.feature.ar

import android.opengl.Matrix

/**
 * OpenCV measurements (a printed marker or a recognised picture, [MarkerDetection]) turned into
 * OpenGL matrices that line up with the camera image on screen ([CameraFeed] fills the view the
 * same way). The camera is the origin: view = identity.
 */
internal object CvPose {
    /**
     * The detected object's matrix in OpenGL camera space. OpenCV works in the sensor's
     * orientation (x right, y down, z forward); the screen shows the image turned upright, and
     * OpenGL has y up and z backward. [objectToCv] (3x3 row-major) maps the drawing's own axes to
     * the object's OpenCV axes first; null = they are the same (x right, y up the picture, z out
     * of it).
     */
    fun toGl(det: MarkerDetection, out: FloatArray, objectToCv: FloatArray? = null) {
        val rot = Math.floorMod(det.rotationDegrees, 360)
        // D: sensor camera -> upright screen camera (turn about the viewing axis).
        val dm = when (rot) {
            90 -> floatArrayOf(0f, -1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
            180 -> floatArrayOf(-1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 1f)
            270 -> floatArrayOf(0f, 1f, 0f, -1f, 0f, 0f, 0f, 0f, 1f)
            else -> floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        }
        // G = diag(1, -1, -1): OpenCV camera -> OpenGL camera.
        val gd = mul3(floatArrayOf(1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, -1f), dm)
        var rm = mul3(gd, det.rotation)
        if (objectToCv != null) rm = mul3(rm, objectToCv)
        val t = det.translation
        Matrix.setIdentityM(out, 0)
        for (row in 0..2) for (col in 0..2) out[col * 4 + row] = rm[row * 3 + col]
        for (i in 0..2) out[12 + i] = gd[i * 3] * t[0] + gd[i * 3 + 1] * t[1] + gd[i * 3 + 2] * t[2]
    }

    /**
     * Projection from the camera's real lens numbers, cropped exactly like the camera image on a
     * [viewWidth] x [viewHeight] view, so drawings line up with the real object.
     */
    fun projection(det: MarkerDetection, viewWidth: Int, viewHeight: Int, near: Float, far: Float, out: FloatArray) {
        val rot = Math.floorMod(det.rotationDegrees, 360)
        val turned = rot == 90 || rot == 270
        val w = (if (turned) det.imageHeight else det.imageWidth).toFloat()
        val h = (if (turned) det.imageWidth else det.imageHeight).toFloat()
        val (fx, fy, cx, cy) = when (rot) {
            90 -> listOf(det.fy, det.fx, det.imageHeight - det.cy, det.cx)
            180 -> listOf(det.fx, det.fy, det.imageWidth - det.cx, det.imageHeight - det.cy)
            270 -> listOf(det.fy, det.fx, det.cy, det.imageWidth - det.cx)
            else -> listOf(det.fx, det.fy, det.cx, det.cy)
        }
        val bufAspect = w / h
        val viewAspect = viewWidth.toFloat() / viewHeight.coerceAtLeast(1)
        val sx = if (viewAspect < bufAspect) viewAspect / bufAspect else 1f
        val sy = if (viewAspect < bufAspect) 1f else bufAspect / viewAspect
        java.util.Arrays.fill(out, 0f)
        out[0] = 2f * fx / (w * sx)
        out[5] = 2f * fy / (h * sy)
        out[8] = (w - 2f * cx) / (w * sx)
        out[9] = (2f * cy - h) / (h * sy)
        out[10] = -(far + near) / (far - near)
        out[11] = -1f
        out[14] = -2f * far * near / (far - near)
    }

    /** 3x3 row-major product a * b. */
    fun mul3(a: FloatArray, b: FloatArray) = FloatArray(9) { i ->
        val row = i / 3; val col = i % 3
        a[row * 3] * b[col] + a[row * 3 + 1] * b[3 + col] + a[row * 3 + 2] * b[6 + col]
    }
}
