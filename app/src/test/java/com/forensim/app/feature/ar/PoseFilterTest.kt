package com.forensim.app.feature.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class PoseFilterTest {
    /** Turn of [a] radians about the unit axis ([x], [y], [z]), then a move; column-major. */
    private fun pose(a: Float, x: Float, y: Float, z: Float, px: Float = 0f, py: Float = 0f, pz: Float = -0.2f): FloatArray {
        val c = cos(a); val s = sin(a); val t = 1 - c
        return floatArrayOf(
            t * x * x + c, t * x * y + s * z, t * x * z - s * y, 0f,
            t * x * y - s * z, t * y * y + c, t * y * z + s * x, 0f,
            t * x * z + s * y, t * y * z - s * x, t * z * z + c, 0f,
            px, py, pz, 1f)
    }

    private fun dot(m: FloatArray, a: Int, b: Int) = (0..2).sumOf { (m[a * 4 + it] * m[b * 4 + it]).toDouble() }.toFloat()

    @Test fun snapGivesTheSamePoseBack() {
        val k = 1 / sqrt(3f)
        for (a in listOf(0f, 0.4f, 1.6f, 2.9f, 3.14159f, -2.5f)) for ((x, y, z) in listOf(
            Triple(1f, 0f, 0f), Triple(0f, 1f, 0f), Triple(0f, 0f, 1f), Triple(k, k, k))) {
            val m = pose(a, x, y, z, 0.03f, -0.02f)
            val out = FloatArray(16)
            PoseFilter().apply { snap(m); toMatrix(out) }
            for (i in 0 until 16) assertEquals("angle $a, element $i", m[i], out[i], 1e-3f)
        }
    }

    @Test fun theShapeNeverSkewsOnTheWay() {
        val f = PoseFilter().apply { snap(pose(0f, 0f, 0f, 1f)) }
        val goal = pose(2.4f, 0.6f, 0.8f, 0f, 0.1f)
        val m = FloatArray(16)
        repeat(90) {
            f.follow(goal, 1 / 60f, 0.2f); f.toMatrix(m)
            for (a in 0..2) for (b in 0..2) assertEquals(if (a == b) 1f else 0f, dot(m, a, b), 1e-3f)
        }
        for (i in 0 until 16) assertEquals(goal[i], m[i], 0.01f)
    }

    @Test fun trembleIsSmoothedMoreThanRealMovement() {
        fun share(move: Float): Float {
            val f = PoseFilter().apply { snap(pose(0f, 0f, 0f, 1f)) }
            f.follow(pose(0f, 0f, 0f, 1f, px = move), 1 / 60f, 0.2f)
            return FloatArray(16).also(f::toMatrix)[12] / move
        }
        assertTrue(share(0.0002f) < 0.3f)
        assertTrue(share(0.02f) > 0.6f)
    }

    @Test fun captureTimeHandlesBothPhoneClocks() {
        val ms = 1_000_000L
        val now = 5_000_000 * ms
        val boot = 90_000_000 * ms // the phone has slept in between
        assertEquals(now - 60 * ms, captureTimeNanos(now - 60 * ms, now, boot))
        assertEquals(now - 60 * ms, captureTimeNanos(boot - 60 * ms, now, boot))
        assertEquals(now - 50 * ms, captureTimeNanos(0L, now, boot))
    }
}
