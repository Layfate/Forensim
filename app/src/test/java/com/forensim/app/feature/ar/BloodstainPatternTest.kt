package com.forensim.app.feature.ar

import com.forensim.app.feature.ar.bloodstain.BloodstainPattern
import com.forensim.app.feature.ar.bloodstain.SourcePosition
import com.forensim.app.feature.ar.bloodstain.StainMeasurement
import com.forensim.app.feature.ar.bloodstain.StringingGrader
import com.forensim.app.feature.ar.bloodstain.WallPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan
import kotlin.math.tan

class BloodstainPatternTest {
    @Test
    fun impactAngleIsArcsineOfWidthOverLength() {
        assertEquals(30f, BloodstainPattern.impactAngle(5f, 10f)!!, 0.01f)
        assertEquals(90f, BloodstainPattern.impactAngle(7f, 7f)!!, 0.01f)
        assertNull(BloodstainPattern.impactAngle(8f, 6f)) // wider than long: a misread
        assertNull(BloodstainPattern.impactAngle(0f, 6f))
    }

    @Test
    fun generatedPatternsAreConsistentAndOnTheWall() {
        for (seed in 0 until 300) {
            val p = BloodstainPattern.generate(seed)
            assertEquals("seed $seed", BloodstainPattern.STAIN_COUNT, p.stains.size)
            assertTrue(p.originHeight in p.position.heights)
            for (s in p.stains) {
                val height = p.originHeight + s.at.v
                assertTrue("seed $seed stain ${s.id} height $height", height in 0.08f..2.2f)
                // The stain's shape matches the line from the origin: tan α = D / d, and W / L = sin α.
                val expected = Math.toDegrees(atan(p.originDistance / s.distance).toDouble()).toFloat()
                assertEquals(expected, s.impactDeg, 0.01f)
                assertEquals(s.impactDeg, BloodstainPattern.impactAngle(s.widthMm, s.lengthMm)!!, 0.05f)
                // The tangent method gets the distance back: d × tan α = D.
                assertEquals(p.originDistance, s.distance * tan(Math.toRadians(s.impactDeg.toDouble())).toFloat(), 0.001f)
            }
            for (a in p.stains) for (b in p.stains) if (a.id < b.id) assertTrue(a.at.distanceTo(b.at) >= 0.14f)
        }
    }

    @Test
    fun samePatternForSameSeed() {
        assertEquals(BloodstainPattern.generate(42), BloodstainPattern.generate(42))
    }

    private fun perfect(p: BloodstainPattern, count: Int = 4) =
        p.stains.take(count).associate { it.id to StainMeasurement(it.lengthMm, it.widthMm, travelRight = it.tailRight) }

    @Test
    fun perfectWorkScoresFullMarks() {
        val p = BloodstainPattern.generate(7)
        val r = StringingGrader.grade(p, perfect(p), WallPoint(0f, 0f), p.originDistance, p.position)
        assertEquals(100, r.score)
        assertEquals(4, r.directionsCorrect)
        assertEquals(0f, r.meanAngleError!!, 0.01f)
        assertEquals((p.originDistance * 100).toInt().toFloat(), r.tangentEstimateCm!!.toFloat(), 1f)
        assertEquals((p.originHeight * 100).toInt().toFloat(), r.userHeightCm.toFloat(), 1f)
    }

    @Test
    fun readingTheTailBackwardsLosesThatStain() {
        val p = BloodstainPattern.generate(7)
        val m = perfect(p).toMutableMap()
        val first = p.stains.first()
        m[first.id] = m.getValue(first.id).copy(travelRight = !first.tailRight)
        val r = StringingGrader.grade(p, m, WallPoint(0f, 0f), p.originDistance, p.position)
        assertEquals(3, r.directionsCorrect)
        assertEquals(30, r.measurementPoints) // 3 of 4 stains credited
    }

    @Test
    fun errorsCostPointsGradually() {
        val p = BloodstainPattern.generate(11)
        val wrongAnswer = SourcePosition.entries.first { it != p.position }
        val r = StringingGrader.grade(p, perfect(p), WallPoint(0.19f, 0f), p.originDistance + 0.25f, wrongAnswer)
        assertEquals(10, r.convergencePoints) // 19 cm: halfway between 8 cm (full) and 30 cm (none)
        assertEquals(10, r.originPoints) // 25 cm out: halfway between 10 cm and 40 cm
        assertEquals(0, r.interpretationPoints)
        assertEquals(StringingGrader.MEASUREMENT_MAX + 20, r.score)
    }
}
