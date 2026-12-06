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
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.MatOfPoint3f
import org.opencv.core.Point
import org.opencv.core.Point3
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.ORB
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max

/** A recognised picture: which one, where it is ([pose], like a marker's), and its printed size. */
class ScanHit(val target: ScanTarget, val pose: MarkerDetection, val widthM: Float, val heightM: Float)

/**
 * Recognises the scan card pictures ([ScanTargets]) in the camera image and measures where each
 * one is, so its evidence file can be stood on it in AR. Works on any phone with a camera: no
 * ARCore needed.
 *
 * How: ORB features of each reference picture are found once; each camera frame's features are
 * matched against them (ratio test), a homography is fitted (RANSAC) and, when enough matches
 * agree, the picture's corners give its pose (solvePnP) at its known printed size. A new picture
 * must be seen in two frames in a row before it counts, so a lucky match in clutter doesn't.
 * Runs on CameraX's analysis thread; [latest] is read by the renderer.
 */
class ImageScanner(private val assets: AssetManager, private val lens: LensInfo) : ImageAnalysis.Analyzer {
    @Volatile var latest: ScanHit? = null; private set

    private class Ref(val target: ScanTarget, val keypoints: List<Point>, val descriptors: Mat, val w: Int, val h: Int)

    private var refs: List<Ref>? = null
    private val orb by lazy { ORB.create(1000).apply { scaleFactor = 1.2; nLevels = 8; fastThreshold = 12 } }
    private val matcher by lazy { BFMatcher.create(Core.NORM_HAMMING, false) }
    private val noDistortion = MatOfDouble(0.0, 0.0, 0.0, 0.0, 0.0)
    private var lastKey: String? = null
    private var candidateKey: String? = null
    private var loggedError = false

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
                Ref(t, pts, desc, small.cols(), small.rows()).also { small.release() }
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
        try {
            orb.detectAndCompute(gray, Mat(), kp, desc)
            if (desc.empty()) { miss(); return }
            val framePts = kp.toArray().map { it.pt }
            // The picture found last time first: usually it is still there.
            val order = all.sortedByDescending { it.target.key == lastKey }
            var best: Pair<Ref, Array<Point>>? = null
            var bestInliers = 0
            for (ref in order) {
                val found = match(ref, desc, framePts) ?: continue
                if (found.second > bestInliers) { best = ref to found.first; bestInliers = found.second }
                if (ref.target.key == lastKey && found.second >= STRONG_INLIERS) break
            }
            val (ref, corners) = best ?: run { miss(); return }
            val key = ref.target.key
            // A picture not seen just before must show up twice in a row.
            if (key != lastKey && key != candidateKey) { candidateKey = key; return }
            candidateKey = null
            lastKey = key
            pose(ref, corners, image, w, h)?.let { latest = it }
        } finally {
            gray.release(); kp.release(); desc.release()
        }
    }

    private fun miss() { candidateKey = null }

    /** The picture's four corners in the frame (TL, TR, BR, BL) and the number of agreeing matches, or null. */
    private fun match(ref: Ref, frameDesc: Mat, framePts: List<Point>): Pair<Array<Point>, Int>? {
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
        try {
            if (hm.empty()) return null
            val inliers = Core.countNonZero(mask)
            if (inliers < MIN_INLIERS) return null
            val refCorners = MatOfPoint2f(Point(0.0, 0.0), Point(ref.w.toDouble(), 0.0), Point(ref.w.toDouble(), ref.h.toDouble()), Point(0.0, ref.h.toDouble()))
            val out = MatOfPoint2f()
            Core.perspectiveTransform(refCorners, out, hm)
            val c = out.toArray()
            refCorners.release(); out.release()
            return if (plausible(c)) c to inliers else null
        } finally {
            src.release(); dst.release(); mask.release(); hm.release()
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

    private fun pose(ref: Ref, corners: Array<Point>, image: ImageProxy, w: Int, h: Int): ScanHit? {
        val widthM = ref.target.widthM.toDouble()
        val heightM = widthM * ref.h / ref.w
        val hw = widthM / 2; val hh = heightM / 2
        // Picture axes: x right, y up the picture, z out of it; corners in the same order as found.
        val obj = MatOfPoint3f(Point3(-hw, hh, 0.0), Point3(hw, hh, 0.0), Point3(hw, -hh, 0.0), Point3(-hw, -hh, 0.0))
        val img = MatOfPoint2f(*corners)
        val k = lens.forImage(w, h)
        val camera = Mat(3, 3, CvType.CV_64F).apply {
            put(0, 0, k[0].toDouble(), 0.0, k[2].toDouble(), 0.0, k[1].toDouble(), k[3].toDouble(), 0.0, 0.0, 1.0)
        }
        val rvec = Mat(); val tvec = Mat(); val rot = Mat()
        try {
            if (!Calib3d.solvePnP(obj, img, camera, noDistortion, rvec, tvec, false, Calib3d.SOLVEPNP_IPPE)) return null
            Calib3d.Rodrigues(rvec, rot)
            val r = DoubleArray(9).also { rot.get(0, 0, it) }
            val t = DoubleArray(3).also { tvec.get(0, 0, it) }
            if (t[2] <= 0.0) return null
            val det = MarkerDetection(FloatArray(9) { r[it].toFloat() }, FloatArray(3) { t[it].toFloat() },
                w, h, image.imageInfo.rotationDegrees, k[0], k[1], k[2], k[3], System.nanoTime())
            return ScanHit(ref.target, det, widthM.toFloat(), heightM.toFloat())
        } finally {
            obj.release(); img.release(); camera.release(); rvec.release(); tvec.release(); rot.release()
        }
    }

    private companion object {
        const val REF_SIDE = 480.0
        const val RATIO = 0.75f
        const val MIN_GOOD = 12
        /** Matches that must agree on one homography; 15 in testing gave 1 false hit in 60 random scenes, so a little stricter. */
        const val MIN_INLIERS = 18
        const val STRONG_INLIERS = 40
        /** Smallest picture, in analysis pixels (640 wide), that counts. */
        const val MIN_SIDE_PX = 40.0
    }
}
