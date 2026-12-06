package com.forensim.app.feature.ar.bloodstain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan
import kotlin.random.Random

/**
 * A point on the wall, in metres, measured from the pattern's (hidden) area of convergence:
 * [u] to the right as you face the wall, [v] up.
 */
data class WallPoint(val u: Float, val v: Float) {
    fun distanceTo(o: WallPoint) = hypot(u - o.u, v - o.v)
}

/** Where the blood source was, judged from the height of the area of origin above the floor. */
enum class SourcePosition(val label: String, val range: String, internal val heights: ClosedFloatingPointRange<Float>) {
    STANDING("Standing", "about 1.4 to 1.7 m", 1.45f..1.6f),
    KNEELING("Kneeling or sitting", "about 0.7 to 1.1 m", 0.8f..1.0f),
    LYING("Lying on the floor", "below 0.5 m", 0.3f..0.4f),
}

/**
 * One impact-spatter stain on the wall at [at]. Its oval body is [widthMm] × [lengthMm]; the
 * drop hit at [impactDeg] (90 = straight on). It travelled away from the area of convergence,
 * so its tail points away from it.
 */
data class Stain(val id: Int, val at: WallPoint, val widthMm: Float, val lengthMm: Float, val impactDeg: Float) {
    /** Distance from the area of convergence on the wall, metres. */
    val distance: Float get() = hypot(at.u, at.v)
    /** Direction of travel along the wall (unit vector), i.e. away from the convergence. */
    val travelU: Float get() = at.u / distance
    val travelV: Float get() = at.v / distance
    /** In the magnified view the long axis is drawn level; the tail is on the right when the drop went right. */
    val tailRight: Boolean get() = travelU >= 0f
}

/**
 * A generated impact-spatter pattern. The blood source (area of origin) was [originDistance]
 * metres out from the wall, [originHeight] metres above the floor; its point on the wall (the
 * area of convergence) is [offsetU] metres right of where the student tapped.
 */
data class BloodstainPattern(
    val seed: Int,
    val position: SourcePosition,
    val originHeight: Float,
    val originDistance: Float,
    val offsetU: Float,
    val stains: List<Stain>,
) {
    companion object {
        const val STAIN_COUNT = 8
        const val MIN_MEASURED = 3

        fun generate(seed: Int): BloodstainPattern {
            val rng = Random(seed)
            fun r(a: Float, b: Float) = a + rng.nextFloat() * (b - a)
            val position = SourcePosition.entries[rng.nextInt(SourcePosition.entries.size)]
            val h = r(position.heights.start, position.heights.endInclusive)
            val d = r(0.45f, 0.95f)
            // A source near the floor only throws stains upward onto the wall.
            val (a0, a1) = if (h < 0.6f) (0.12 * PI) to (0.88 * PI) else 0.0 to (2 * PI)
            val stains = ArrayList<Stain>()
            var tries = 0
            while (stains.size < STAIN_COUNT && tries < 400) {
                tries++
                val slot = stains.size
                val span = (a1 - a0) / STAIN_COUNT
                val theta = a0 + span * (slot + 0.5) + (rng.nextDouble() - 0.5) * span * 0.7
                val dist = r(0.22f, 0.85f)
                val at = WallPoint((cos(theta) * dist).toFloat(), (sin(theta) * dist).toFloat())
                val height = h + at.v
                if (height < 0.08f || height > 2.2f) continue
                if (stains.any { it.at.distanceTo(at) < 0.14f }) continue
                val impact = Math.toDegrees(atan(d / dist).toDouble()).toFloat()
                val w = r(4.5f, 9f)
                val l = w / sin(Math.toRadians(impact.toDouble())).toFloat()
                stains += Stain(stains.size + 1, at, w, l, impact)
            }
            return BloodstainPattern(seed, position, h, d, r(-0.3f, 0.3f), stains)
        }

        /** Impact angle from a stain's measured width and length: α = sin⁻¹(W ÷ L), degrees. */
        fun impactAngle(widthMm: Float, lengthMm: Float): Float? {
            if (lengthMm <= 0f || widthMm <= 0f || widthMm > lengthMm) return null
            return Math.toDegrees(asin((widthMm / lengthMm).toDouble())).toFloat()
        }
    }
}

/**
 * The tail and the small satellite drop beyond it (mm), shared by the stain on the wall and the
 * magnified view so both look the same. Steeper impacts (nearer 90°) leave shorter tails.
 */
data class StainShape(val tailLengthMm: Float, val tailWidthMm: Float, val satelliteGapMm: Float, val satelliteMm: Float)

fun Stain.shape(): StainShape {
    val c = cos(Math.toRadians(impactDeg.toDouble())).toFloat()
    return StainShape(lengthMm * 0.6f * c + widthMm * 0.3f, widthMm * 0.35f, widthMm * 0.4f, widthMm * 0.25f)
}

/** What the student measured on one stain, and which way they think the drop was going. */
data class StainMeasurement(val lengthMm: Float, val widthMm: Float, val travelRight: Boolean) {
    val impactDeg: Float? get() = BloodstainPattern.impactAngle(widthMm, lengthMm)

    fun directionCorrect(stain: Stain) = travelRight == stain.tailRight

    /** The student's direction of travel along the wall: right if they read the tail right, reversed if not. */
    fun travel(stain: Stain): Pair<Float, Float> =
        if (directionCorrect(stain)) stain.travelU to stain.travelV else -stain.travelU to -stain.travelV
}

data class StringingResult(
    val score: Int,
    val measurementPoints: Int,
    val convergencePoints: Int,
    val originPoints: Int,
    val interpretationPoints: Int,
    val measuredCount: Int,
    val directionsCorrect: Int,
    /** Mean |measured − true| impact angle over stains read the right way round, degrees; null if none. */
    val meanAngleError: Float?,
    val convergenceErrorCm: Int,
    val userDistanceCm: Int,
    val trueDistanceCm: Int,
    /** d × tan α averaged over the student's own stains: where their numbers put the origin. */
    val tangentEstimateCm: Int?,
    val userHeightCm: Int,
    val trueHeightCm: Int,
    val answer: SourcePosition,
    val correctPosition: SourcePosition,
)

object StringingGrader {
    const val MEASUREMENT_MAX = 40
    const val CONVERGENCE_MAX = 20
    const val ORIGIN_MAX = 20
    const val INTERPRETATION_MAX = 20

    /** 1 at or under [full], falling straight to 0 at [zero]. */
    private fun falloff(error: Float, full: Float, zero: Float) =
        if (error <= full) 1f else (1f - (error - full) / (zero - full)).coerceIn(0f, 1f)

    fun grade(
        pattern: BloodstainPattern,
        measurements: Map<Int, StainMeasurement>,
        convergence: WallPoint,
        originDistance: Float,
        answer: SourcePosition,
    ): StringingResult {
        val measured = pattern.stains.filter { it.id in measurements }
        var stainCredit = 0f
        var correct = 0
        val angleErrors = ArrayList<Float>()
        val tangent = ArrayList<Float>()
        for (s in measured) {
            val m = measurements.getValue(s.id)
            val angle = m.impactDeg ?: continue
            if (!m.directionCorrect(s)) continue
            correct++
            val err = abs(angle - s.impactDeg)
            angleErrors += err
            stainCredit += falloff(err, 3f, 10f)
            tangent += s.at.distanceTo(convergence) * tan(Math.toRadians(angle.toDouble())).toFloat()
        }
        val measurementPts = if (measured.isEmpty()) 0 else (MEASUREMENT_MAX * stainCredit / measured.size).roundToInt()
        val convErr = convergence.distanceTo(WallPoint(0f, 0f))
        val convergencePts = (CONVERGENCE_MAX * falloff(convErr, 0.08f, 0.3f)).roundToInt()
        val originPts = (ORIGIN_MAX * falloff(abs(originDistance - pattern.originDistance), 0.1f, 0.4f)).roundToInt()
        val interpretationPts = if (answer == pattern.position) INTERPRETATION_MAX else 0
        return StringingResult(
            score = measurementPts + convergencePts + originPts + interpretationPts,
            measurementPoints = measurementPts,
            convergencePoints = convergencePts,
            originPoints = originPts,
            interpretationPoints = interpretationPts,
            measuredCount = measured.size,
            directionsCorrect = correct,
            meanAngleError = angleErrors.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            convergenceErrorCm = (convErr * 100).roundToInt(),
            userDistanceCm = (originDistance * 100).roundToInt(),
            trueDistanceCm = (pattern.originDistance * 100).roundToInt(),
            tangentEstimateCm = tangent.takeIf { it.isNotEmpty() }?.let { (it.average() * 100).roundToInt() },
            userHeightCm = ((pattern.originHeight + convergence.v) * 100).roundToInt(),
            trueHeightCm = (pattern.originHeight * 100).roundToInt(),
            answer = answer,
            correctPosition = pattern.position,
        )
    }
}
