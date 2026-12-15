package com.forensim.app.feature.ar

import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Steadies a measured pose (an OpenGL 4x4 column-major matrix without scale). Turn and position are
 * eased separately, so what is drawn always stays a rigid, flat shape: blending the matrix numbers
 * themselves would skew and bend it on the way. Small changes (measurement tremble) are smoothed
 * a lot, big ones (real movement) are followed almost at once.
 */
internal class PoseFilter {
    private val q = FloatArray(4)
    private val p = FloatArray(3)
    private val mq = FloatArray(4)

    /** Jump to [m]. */
    fun snap(m: FloatArray) {
        toQuaternion(m, q)
        for (i in 0..2) p[i] = m[12 + i]
    }

    /** Move towards [m] over [dt] seconds; [distance]: how far the picture is from the camera, metres. */
    fun follow(m: FloatArray, dt: Float, distance: Float) {
        toQuaternion(m, mq)
        var dot = 0f
        for (i in 0..3) dot += q[i] * mq[i]
        // q and -q are the same turn: take the short way round.
        if (dot < 0f) { dot = -dot; for (i in 0..3) mq[i] = -mq[i] }
        val angle = 2f * acos(dot.coerceIn(-1f, 1f))
        var d2 = 0f
        for (i in 0..2) { val d = m[12 + i] - p[i]; d2 += d * d }
        val shift = sqrt(d2) / distance.coerceAtLeast(0.01f)
        val moving = maxOf(angle / FAST_ANGLE, shift / FAST_SHIFT).coerceIn(0f, 1f)
        val k = 1f - exp(-dt.coerceIn(0f, 0.1f) * (CALM_RATE + (FAST_RATE - CALM_RATE) * moving))
        var n = 0f
        for (i in 0..3) { q[i] += (mq[i] - q[i]) * k; n += q[i] * q[i] }
        n = sqrt(n)
        for (i in 0..3) q[i] /= n
        for (i in 0..2) p[i] += (m[12 + i] - p[i]) * k
    }

    fun toMatrix(out: FloatArray) {
        val (x, y, z, w) = q
        out[0] = 1 - 2 * (y * y + z * z); out[1] = 2 * (x * y + z * w); out[2] = 2 * (x * z - y * w); out[3] = 0f
        out[4] = 2 * (x * y - z * w); out[5] = 1 - 2 * (x * x + z * z); out[6] = 2 * (y * z + x * w); out[7] = 0f
        out[8] = 2 * (x * z + y * w); out[9] = 2 * (y * z - x * w); out[10] = 1 - 2 * (x * x + y * y); out[11] = 0f
        out[12] = p[0]; out[13] = p[1]; out[14] = p[2]; out[15] = 1f
    }

    private companion object {
        /** Easing per second when still, and when the phone or picture really moves. */
        const val CALM_RATE = 12f
        const val FAST_RATE = 60f
        /** A change this big (radians; share of the distance) counts as real movement. */
        const val FAST_ANGLE = 0.06f
        const val FAST_SHIFT = 0.02f

        /** The turn in a column-major matrix as a unit quaternion (x, y, z, w). */
        fun toQuaternion(m: FloatArray, out: FloatArray) {
            // Largest component first, so the division below is never by something tiny.
            val xx = m[0]; val yy = m[5]; val zz = m[10]
            val t = xx + yy + zz
            if (t > 0f) {
                val s = sqrt(t + 1f) * 2f
                out[3] = s / 4; out[0] = (m[6] - m[9]) / s; out[1] = (m[8] - m[2]) / s; out[2] = (m[1] - m[4]) / s
            } else if (xx > yy && xx > zz) {
                val s = sqrt(1f + xx - yy - zz) * 2f
                out[3] = (m[6] - m[9]) / s; out[0] = s / 4; out[1] = (m[4] + m[1]) / s; out[2] = (m[8] + m[2]) / s
            } else if (yy > zz) {
                val s = sqrt(1f + yy - xx - zz) * 2f
                out[3] = (m[8] - m[2]) / s; out[0] = (m[4] + m[1]) / s; out[1] = s / 4; out[2] = (m[9] + m[6]) / s
            } else {
                val s = sqrt(1f + zz - xx - yy) * 2f
                out[3] = (m[1] - m[4]) / s; out[0] = (m[8] + m[2]) / s; out[1] = (m[9] + m[6]) / s; out[2] = s / 4
            }
            var n = 0f
            for (v in out) n += v * v
            n = sqrt(n)
            for (i in 0..3) out[i] /= n
        }
    }
}

/**
 * When a camera image was taken, on System.nanoTime()'s clock. Phones stamp images with either
 * that clock or the one that keeps running in deep sleep; a stamp that fits neither is replaced
 * by a typical delay.
 */
internal fun captureTimeNanos(stamp: Long, now: Long, elapsedRealtime: Long): Long {
    val age = now - stamp
    if (age in 0..MAX_AGE_NS) return stamp
    val bootAge = elapsedRealtime - stamp
    if (bootAge in 0..MAX_AGE_NS) return now - bootAge
    return now - TYPICAL_AGE_NS
}

private const val MAX_AGE_NS = 500_000_000L
private const val TYPICAL_AGE_NS = 50_000_000L
