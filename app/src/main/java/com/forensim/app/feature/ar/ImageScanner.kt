package com.forensim.app.feature.ar

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import org.opencv.android.Utils
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.DMatch
import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfFloat
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.MatOfPoint3f
import org.opencv.core.Point
import org.opencv.core.Point3
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.ORB
import org.opencv.imgproc.Imgproc
import org.opencv.video.Video
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** A recognised picture: which one, where it is ([pose], like a marker's), and its printed size. */
class ScanHit(val target: ScanTarget, val pose: MarkerDetection, val widthM: Float, val heightM: Float)

/**
 * Recognises the scan card pictures ([ScanTargets]) in the camera image and measures where each
 * one is, so its evidence file can be stood on it in AR. Works on any phone with a camera: no
 * ARCore needed.
 *
 * How: ORB features of each reference picture are found once; each camera frame's features are
 * matched against them (ratio test) and a homography is fitted (RANSAC): roughly where it is.
 * That is then made exact ([refine]): the camera image is flattened onto the reference picture and
 * about 160 of its points are lined up to a fraction of a pixel (optical flow). All of those points
 * together give the pose (solvePnP) at the known printed size. While the picture stays in view only
 * the exact step runs, starting from where it was in the last frame. In simulated views of all the
 * cards this cut the typical corner error to about a third.
 * A new picture must be seen in two frames in a row before it counts, so a lucky match in clutter
 * doesn't. Runs on CameraX's analysis thread; [latest] is read by the renderer.
 */
class ImageScanner(private val assets: AssetManager, private val lens: LensInfo) : ImageAnalysis.Analyzer {
    @Volatile var latest: ScanHit? = null; private set

    /** [gray]: the picture at working size, lightly blurred; [points]: its clearest corners, for [refine]. */
    private class Ref(
        val target: ScanTarget, val keypoints: List<Point>, val descriptors: Mat, val w: Int, val h: Int,
        val gray: Mat, val points: Array<Point>, val mean: Double, val spread: Double,
    )

    /** Where a picture is: [h] maps reference pixels to frame pixels; [src] and [dst] are the points that agree. */
    private class Fit(val h: Mat, val src: Array<Point>, val dst: Array<Point>)

    private var refs: List<Ref>? = null
    private val orb by lazy { ORB.create(1000).apply { scaleFactor = 1.2; nLevels = 8; fastThreshold = 12 } }
    private val matcher by lazy { BFMatcher.create(Core.NORM_HAMMING, false) }
    private val noDistortion = MatOfDouble(0.0, 0.0, 0.0, 0.0, 0.0)
    private var lastKey: String? = null
    private var candidateKey: String? = null
    private var loggedError = false
    /** The picture being followed, its last homography, and its last pose (keeps the tilt from flipping). */
    private var trackedRef: Ref? = null
    private var trackedH: Mat? = null
    private var lastRvec: Mat? = null
    private var lastTvec: Mat? = null

    override fun analyze(image: ImageProxy) {
        try {
            if (refs == null) refs = loadRefs()
            scan(image)
        } catch (e: Exception) {
            if (!loggedError) { loggedError = true; Log.w("ForensimAR", "Image scan failed: ${e.message}") }
        } finally {
            image.close()
        }
    }

    private fun loadRefs(): List<Ref> {
        val refOrb = ORB.create(700).apply { scaleFactor = 1.2; nLevels = 8; fastThreshold = 12 }
        return ScanTargets.all.mapNotNull { t ->
            runCatching {
                val bmp = assets.open(t.asset).use { BitmapFactory.decodeStream(it) } ?: return@mapNotNull null
                val rgba = Mat()
                Utils.bitmapToMat(bmp, rgba)
                bmp.recycle()
                val gray = Mat()
                Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
                rgba.release()
                // Same working size as in testing: the long side 480 px.
                val s = REF_SIDE / max(gray.cols(), gray.rows()).toDouble()
                val small = Mat()
                Imgproc.resize(gray, small, Size(gray.cols() * s, gray.rows() * s), 0.0, 0.0, Imgproc.INTER_AREA)
                gray.release()
                val kp = MatOfKeyPoint()
                val desc = Mat()
                refOrb.detectAndCompute(small, Mat(), kp, desc)
                val pts = kp.toArray().map { it.pt }
                kp.release()
                Imgproc.GaussianBlur(small, small, Size(0.0, 0.0), 1.2)
                val clear = MatOfPoint()
                Imgproc.goodFeaturesToTrack(small, clear, 160, 0.01, 9.0, Mat(), 5)
                val (mean, spread) = brightness(small)
                Ref(t, pts, desc, small.cols(), small.rows(), small, clear.toArray(), mean, spread).also { clear.release() }
            }.getOrNull()
        }.also { Log.i("ForensimAR", "Scan targets ready: ${it.size}") }
    }

    private fun scan(image: ImageProxy) {
        val all = refs ?: return
        val plane = image.planes[0]
        val w = image.width
        val h = image.height
        // The Y (brightness) plane is already a greyscale picture: wrap it, no copy.
        val gray = Mat(h, w, CvType.CV_8UC1, plane.buffer, plane.rowStride.toLong())
        val kp = MatOfKeyPoint()
        val desc = Mat()
        val takenAt = captureTimeNanos(image.imageInfo.timestamp, System.nanoTime(), android.os.SystemClock.elapsedRealtimeNanos())
        try {
            // Still about where it was a moment ago? Then no search is needed.
            val followed = trackedRef
            val before = trackedH
            if (followed != null && before != null) {
                val fit = locate(gray, followed, before)
                if (fit != null) { publish(followed, fit, image, w, h, takenAt); return }
                stopTracking()
            }
            orb.detectAndCompute(gray, Mat(), kp, desc)
            if (desc.empty()) { miss(); return }
            val framePts = kp.toArray().map { it.pt }
            // The picture found last time first: usually it is still there.
            val order = all.sortedByDescending { it.target.key == lastKey }
            var best: Pair<Ref, Mat>? = null
            var bestInliers = 0
            for (ref in order) {
                val found = match(ref, desc, framePts) ?: continue
                if (found.second > bestInliers) { best?.second?.release(); best = ref to found.first; bestInliers = found.second }
                else found.first.release()
                if (ref.target.key == lastKey && found.second >= STRONG_INLIERS) break
            }
            val (ref, rough) = best ?: run { miss(); return }
            val key = ref.target.key
            // A picture not seen just before must show up twice in a row.
            if (key != lastKey && key != candidateKey) { candidateKey = key; rough.release(); return }
            val fit = locate(gray, ref, rough) ?: roughFit(gray, ref, rough)
            rough.release()
            if (fit == null) { miss(); return }
            candidateKey = null
            lastKey = key
            publish(ref, fit, image, w, h, takenAt)
        } finally {
            gray.release(); kp.release(); desc.release()
        }
    }

    private fun miss() { candidateKey = null }

    private fun stopTracking() {
        trackedRef = null
        trackedH?.release(); trackedH = null
        lastRvec?.release(); lastRvec = null
        lastTvec?.release(); lastTvec = null
    }

    private fun publish(ref: Ref, fit: Fit, image: ImageProxy, w: Int, h: Int, takenAt: Long) {
        if (trackedRef !== ref) stopTracking()
        trackedRef = ref
        trackedH?.release()
        trackedH = fit.h
        pose(ref, fit, image, w, h, takenAt)?.let { latest = it }
    }

    /** The exact position of [ref], starting from the rough or previous homography [start]; null when it isn't there. */
    private fun locate(gray: Mat, ref: Ref, start: Mat): Fit? {
        // A wide first pass takes up movement since the last frame, a tight second one gives the precision.
        val first = refine(gray, ref, start, 3.0) ?: return null
        val second = refine(gray, ref, first.h, 1.2)
        if (second != null) first.h.release()
        val fit = second ?: first
        if (plausible(corners(ref, fit.h)) && similarity(gray, ref, fit.h) >= MIN_SIMILARITY) return fit
        fit.h.release()
        return null
    }

    /** When the exact step fails (strong blur or glare) but the picture is clearly there: its corners as first found. */
    private fun roughFit(gray: Mat, ref: Ref, h: Mat): Fit? =
        if (similarity(gray, ref, h) < MIN_SIMILARITY) null else Fit(h.clone(), refCorners(ref), corners(ref, h))

    /**
     * One pass of lining up: flatten the frame onto the reference with [start], find each reference
     * point in it, and fit the homography again to the points within [tolerance] reference pixels.
     */
    private fun refine(gray: Mat, ref: Ref, start: Mat, tolerance: Double): Fit? {
        if (ref.points.size < MIN_POINTS) return null
        val flat = flatten(gray, ref, start)
        val from = MatOfPoint2f(*ref.points)
        val to = MatOfPoint2f()
        val status = MatOfByte()
        val error = MatOfFloat()
        val inFrame = MatOfPoint2f()
        val mask = Mat()
        var src: MatOfPoint2f? = null
        var dst: MatOfPoint2f? = null
        try {
            // Same brightness and contrast as the reference: a dim room or a bright screen looks different.
            val (mean, spread) = brightness(flat)
            val gain = (ref.spread / max(spread, 1.0)).coerceAtMost(4.0)
            flat.convertTo(flat, -1, gain, ref.mean - gain * mean)
            Video.calcOpticalFlowPyrLK(ref.gray, flat, from, to, status, error, Size(21.0, 21.0), 3)
            Core.perspectiveTransform(to, inFrame, start)
            val ok = status.toArray()
            val seen = inFrame.toArray()
            val a = ArrayList<Point>()
            val b = ArrayList<Point>()
            for (i in ok.indices) if (ok[i].toInt() == 1) { a += ref.points[i]; b += seen[i] }
            if (a.size < MIN_POINTS) return null
            src = MatOfPoint2f(*a.toTypedArray())
            dst = MatOfPoint2f(*b.toTypedArray())
            // Tolerance in frame pixels: the picture may be smaller or larger there.
            val det = start.get(0, 0)[0] * start.get(1, 1)[0] - start.get(0, 1)[0] * start.get(1, 0)[0]
            val h = Calib3d.findHomography(src, dst, Calib3d.RANSAC, max(tolerance * sqrt(abs(det)), 1.0), mask)
            if (h.empty()) { h.release(); return null }
            val agree = ByteArray(a.size).also { mask.get(0, 0, it) }
            val keep = a.indices.filter { agree[it].toInt() != 0 }
            if (keep.size < max(MIN_POINTS, (ref.points.size * MIN_SHARE).toInt())) { h.release(); return null }
            return Fit(h, Array(keep.size) { a[keep[it]] }, Array(keep.size) { b[keep[it]] })
        } finally {
            flat.release(); from.release(); to.release(); status.release(); error.release(); inFrame.release(); mask.release()
            src?.release(); dst?.release()
        }
    }

    /** The part of the frame where [h] says the picture is, flattened to the reference's size. */
    private fun flatten(gray: Mat, ref: Ref, h: Mat): Mat {
        val flat = Mat()
        Imgproc.warpPerspective(gray, flat, h, Size(ref.w.toDouble(), ref.h.toDouble()), Imgproc.INTER_LINEAR or Imgproc.WARP_INVERSE_MAP)
        return flat
    }

    private fun brightness(m: Mat): Pair<Double, Double> {
        val mean = MatOfDouble()
        val spread = MatOfDouble()
        Core.meanStdDev(m, mean, spread)
        return (mean.toArray()[0] to spread.toArray()[0]).also { mean.release(); spread.release() }
    }

    /** How much the frame really looks like [ref] there (1 = the same, 0 = nothing alike): catches wrong matches. */
    private fun similarity(gray: Mat, ref: Ref, h: Mat): Double {
        val flat = flatten(gray, ref, h)
        val soft = Mat()
        val score = Mat()
        try {
            Imgproc.GaussianBlur(flat, flat, Size(0.0, 0.0), 3.0)
            Imgproc.GaussianBlur(ref.gray, soft, Size(0.0, 0.0), 3.0)
            Imgproc.matchTemplate(flat, soft, score, Imgproc.TM_CCOEFF_NORMED)
            return score.get(0, 0)[0]
        } finally {
            flat.release(); soft.release(); score.release()
        }
    }

    private fun refCorners(ref: Ref) = arrayOf(Point(0.0, 0.0), Point(ref.w.toDouble(), 0.0),
        Point(ref.w.toDouble(), ref.h.toDouble()), Point(0.0, ref.h.toDouble()))

    /** The picture's four corners in the frame: TL, TR, BR, BL. */
    private fun corners(ref: Ref, h: Mat): Array<Point> {
        val from = MatOfPoint2f(*refCorners(ref))
        val to = MatOfPoint2f()
        Core.perspectiveTransform(from, to, h)
        return to.toArray().also { from.release(); to.release() }
    }

    /** Roughly where the picture is (homography, reference to frame) and the number of agreeing matches, or null. */
    private fun match(ref: Ref, frameDesc: Mat, framePts: List<Point>): Pair<Mat, Int>? {
        val knn = ArrayList<MatOfDMatch>()
        matcher.knnMatch(ref.descriptors, frameDesc, knn, 2)
        val good = ArrayList<DMatch>()
        for (m in knn) {
            val pair = m.toArray()
            if (pair.size == 2 && pair[0].distance < RATIO * pair[1].distance) good += pair[0]
            m.release()
        }
        if (good.size < MIN_GOOD) return null
        val src = MatOfPoint2f(*good.map { ref.keypoints[it.queryIdx] }.toTypedArray())
        val dst = MatOfPoint2f(*good.map { framePts[it.trainIdx] }.toTypedArray())
        val mask = Mat()
        val hm = Calib3d.findHomography(src, dst, Calib3d.RANSAC, 5.0, mask)
        var keep = false
        try {
            if (hm.empty()) return null
            val inliers = Core.countNonZero(mask)
            if (inliers < MIN_INLIERS || !plausible(corners(ref, hm))) return null
            keep = true
            return hm to inliers
        } finally {
            src.release(); dst.release(); mask.release()
            if (!keep) hm.release()
        }
    }

    /** A real sighting is a convex, not-too-small quadrilateral (a bad fit folds or collapses). */
    private fun plausible(c: Array<Point>): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val a = c[i]; val b = c[(i + 1) % 4]; val d = c[(i + 2) % 4]
            val cross = (b.x - a.x) * (d.y - b.y) - (b.y - a.y) * (d.x - b.x)
            val s = if (cross > 0) 1 else -1
            if (sign == 0) sign = s else if (s != sign) return false
        }
        var area = 0.0
        for (i in 0 until 4) { val j = (i + 1) % 4; area += c[i].x * c[j].y - c[j].x * c[i].y }
        return abs(area) / 2 >= MIN_SIDE_PX * MIN_SIDE_PX
    }

    private fun pose(ref: Ref, fit: Fit, image: ImageProxy, w: Int, h: Int, takenAt: Long): ScanHit? {
        val widthM = ref.target.widthM.toDouble()
        val heightM = widthM * ref.h / ref.w
        val scale = widthM / ref.w
        // Picture axes: x right, y up the picture, z out of it, origin at its centre.
        val obj = MatOfPoint3f(*Array(fit.src.size) { i ->
            Point3((fit.src[i].x - ref.w / 2.0) * scale, (ref.h / 2.0 - fit.src[i].y) * scale, 0.0)
        })
        val img = MatOfPoint2f(*fit.dst)
        val k = lens.forImage(w, h)
        val camera = Mat(3, 3, CvType.CV_64F).apply {
            put(0, 0, k[0].toDouble(), 0.0, k[2].toDouble(), 0.0, k[1].toDouble(), k[3].toDouble(), 0.0, 0.0, 1.0)
        }
        var rvec = Mat()
        var tvec = Mat()
        val rot = Mat()
        try {
            if (!Calib3d.solvePnP(obj, img, camera, noDistortion, rvec, tvec, false, Calib3d.SOLVEPNP_IPPE)) return null
            Calib3d.solvePnPRefineLM(obj, img, camera, noDistortion, rvec, tvec)
            // Seen nearly straight on, a flat picture fits two opposite tilts about equally well. Stay
            // with the last frame's tilt unless the other is clearly better, or it flips back and forth.
            val r0 = lastRvec
            val t0 = lastTvec
            if (r0 != null && t0 != null) {
                val r1 = r0.clone()
                val t1 = t0.clone()
                Calib3d.solvePnPRefineLM(obj, img, camera, noDistortion, r1, t1)
                if (misfit(obj, fit.dst, camera, r1, t1) <= misfit(obj, fit.dst, camera, rvec, tvec) * 1.15) {
                    rvec.release(); tvec.release()
                    rvec = r1; tvec = t1
                } else {
                    r1.release(); t1.release()
                }
            }
            Calib3d.Rodrigues(rvec, rot)
            val r = DoubleArray(9).also { rot.get(0, 0, it) }
            val t = DoubleArray(3).also { tvec.get(0, 0, it) }
            if (t[2] <= 0.0 || !t.all { it.isFinite() } || !r.all { it.isFinite() }) return null
            lastRvec?.release(); lastTvec?.release()
            lastRvec = rvec.clone(); lastTvec = tvec.clone()
            val det = MarkerDetection(FloatArray(9) { r[it].toFloat() }, FloatArray(3) { t[it].toFloat() },
                w, h, image.imageInfo.rotationDegrees, k[0], k[1], k[2], k[3], takenAt)
            return ScanHit(ref.target, det, widthM.toFloat(), heightM.toFloat())
        } finally {
            obj.release(); img.release(); camera.release(); rvec.release(); tvec.release(); rot.release()
        }
    }

    /** Mean squared distance (pixels) between the points seen and where the pose puts them. */
    private fun misfit(obj: MatOfPoint3f, seen: Array<Point>, camera: Mat, rvec: Mat, tvec: Mat): Double {
        val out = MatOfPoint2f()
        Calib3d.projectPoints(obj, rvec, tvec, camera, noDistortion, out)
        val p = out.toArray()
        out.release()
        var sum = 0.0
        for (i in p.indices) { val dx = p[i].x - seen[i].x; val dy = p[i].y - seen[i].y; sum += dx * dx + dy * dy }
        return sum / p.size
    }

    private companion object {
        const val REF_SIDE = 480.0
        const val RATIO = 0.75f
        const val MIN_GOOD = 12
        /** Matches that must agree on one homography; 15 in testing gave 1 false hit in 60 random scenes, so a little stricter. */
        const val MIN_INLIERS = 18
        const val STRONG_INLIERS = 40
        /** Points [refine] needs: at least this many, and this share of the reference's points. */
        const val MIN_POINTS = 20
        const val MIN_SHARE = 0.35
        /** Below this the place found doesn't look like the picture (wrong matches scored under 0.1 in testing). */
        const val MIN_SIMILARITY = 0.15
        /** Smallest picture, in analysis pixels (640 wide), that counts. */
        const val MIN_SIDE_PX = 40.0
    }
}
