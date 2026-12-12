package com.forensim.app.feature.simulation

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GeoSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.PrimaryButton
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.Tone
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Full-screen QR scanner for case codes, inside the app: CameraX preview plus ZXing decoding on a
 * background thread. Replaces Google's Play-services code scanner, which opened a separate
 * activity that crashed on some phones and needed an up-to-date Play services module.
 *
 * Only a valid ForenSim case QR closes the scanner ([onCode]); anything else shows why it was
 * rejected and keeps scanning. Nothing a QR contains is opened or followed.
 */
@Composable
fun CaseQrScannerDialog(onCode: (String) -> Unit, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            CameraGate(onCode, onDismiss)
            FilledTonalIconButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(Spacing.md).size(48.dp),
            ) { Icon(Icons.Outlined.Close, contentDescription = "Close scanner") }
        }
    }
}

/** Asks for the camera when needed; explains what to do when it is refused. */
@Composable
private fun CameraGate(onCode: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val hasCamera = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var asked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> granted = ok; asked = true }
    // Ask straight away the first time; the scanner was opened on purpose.
    LaunchedEffect(Unit) { if (hasCamera && !granted) runCatching { ask.launch(Manifest.permission.CAMERA) } }
    when {
        !hasCamera -> Notice("This phone has no camera. Close the scanner and type the case code instead.", "Type the code" to onDismiss)
        granted -> ScannerView(onCode)
        asked -> Notice(
            "Scanning needs the camera. Allow camera access for ForenSim in the phone's settings, or close this and type the code.",
            "Open settings" to {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            })
        else -> Notice("Allow the camera to scan your professor's case QR. Nothing is recorded or uploaded.",
            "Allow camera" to { runCatching { ask.launch(Manifest.permission.CAMERA) } })
    }
}

@Composable
private fun Notice(text: String, action: Pair<String, () -> Unit>) {
    Column(Modifier.fillMaxSize().padding(Spacing.lg), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 420.dp))
        Spacer(Modifier.height(Spacing.lg))
        PrimaryButton(action.first, onClick = action.second)
    }
}

@Composable
private fun ScannerView(onCode: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val deliver by rememberUpdatedState(onCode)
    var cameraError by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torch by remember { mutableStateOf(false) }
    val previewView = remember {
        PreviewView(context).apply {
            // TextureView: draws correctly inside a dialog window, where a SurfaceView can end up hidden.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner) {
        var provider: ProcessCameraProvider? = null
        val main = ContextCompat.getMainExecutor(context)
        val analysisThread = Executors.newSingleThreadExecutor()
        val finished = AtomicBoolean(false)
        val preview = Preview.Builder().build()
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                .build())
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .build()
        val analyzer = QrAnalyzer { text ->
            // Runs on the analysis thread: decide there, then hand the result to the main thread once.
            when (val scan = CaseCode.parseScan(text)) {
                is CaseCode.Scan.Valid -> if (finished.compareAndSet(false, true)) main.execute {
                    runCatching { analysis.clearAnalyzer() }
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    deliver(scan.code)
                }
                else -> main.execute { if (!finished.get()) problem = CaseCode.scanProblem(scan) }
            }
        }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                provider = future.get().also { p ->
                    val selector = when {
                        p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                        p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                        else -> null
                    }
                    if (selector == null) {
                        cameraError = "No camera could be found. Close the scanner and type the case code instead."
                        return@also
                    }
                    p.unbindAll()
                    preview.setSurfaceProvider(previewView.surfaceProvider)
                    analysis.setAnalyzer(analysisThread, analyzer)
                    camera = p.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                }
            } catch (e: Exception) {
                cameraError = "The camera couldn't start. Close other apps that use it and try again, or type the case code."
            }
        }, main)
        onDispose {
            finished.set(true)
            runCatching { analysis.clearAnalyzer() }
            runCatching { provider?.unbind(preview, analysis) }
            analysisThread.shutdown()
            camera = null
        }
    }

    // A rejected QR's message fades after a few seconds so the next scan starts clean.
    LaunchedEffect(problem) { if (problem != null) { delay(4000); problem = null } }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        ViewFinder(Modifier.fillMaxSize())
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(Spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val error = cameraError
            when {
                error != null -> Banner(error, Tone.ERROR)
                problem != null -> Banner(problem!!, Tone.ATTENTION)
                else -> Text("Point the camera at the QR on your professor's case screen.",
                    style = MaterialTheme.typography.bodyMedium, color = Color.White, textAlign = TextAlign.Center)
            }
            val cam = camera
            if (cam != null && cam.cameraInfo.hasFlashUnit()) {
                Spacer(Modifier.height(Spacing.sm))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(onClick = {
                        torch = !torch
                        runCatching { cam.cameraControl.enableTorch(torch) }
                    }, modifier = Modifier.size(56.dp)) {
                        Icon(if (torch) Icons.Outlined.FlashlightOff else Icons.Outlined.FlashlightOn,
                            contentDescription = if (torch) "Turn off light" else "Turn on light")
                    }
                }
            }
        }
    }
}

/** Dimmed surround with a clear square in the middle, where the QR should go. */
@Composable
private fun ViewFinder(modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val side = minOf(size.width, size.height) * 0.68f
        val topLeft = Offset((size.width - side) / 2f, (size.height - side) / 2f)
        val dim = Color.Black.copy(alpha = 0.45f)
        drawRect(dim, Offset.Zero, GeoSize(size.width, topLeft.y))
        drawRect(dim, Offset(0f, topLeft.y + side), GeoSize(size.width, size.height - topLeft.y - side))
        drawRect(dim, Offset(0f, topLeft.y), GeoSize(topLeft.x, side))
        drawRect(dim, Offset(topLeft.x + side, topLeft.y), GeoSize(size.width - topLeft.x - side, side))
        drawRoundRect(accent, topLeft, GeoSize(side, side), CornerRadius(24.dp.toPx()), style = Stroke(4.dp.toPx()))
    }
}

/**
 * Decodes QR codes from camera frames with ZXing. Tries the middle of the frame first (where the
 * viewfinder is, and cheaper), then the whole frame; inverted (light-on-dark) codes are read too.
 */
private class QrAnalyzer(private val onText: (String) -> Unit) : ImageAnalysis.Analyzer {
    private val reader = MultiFormatReader().apply {
        setHints(mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.ALSO_INVERTED to true,
        ))
    }
    private var buffer = ByteArray(0)
    private var lastText: String? = null
    private var lastAt = 0L

    override fun analyze(image: ImageProxy) {
        try {
            val text = decode(image) ?: return
            // The same rejected QR is reported again only after a pause, not on every frame.
            val now = System.currentTimeMillis()
            if (text == lastText && now - lastAt < 2500) return
            lastText = text; lastAt = now
            onText(text)
        } catch (_: Throwable) {
            // A bad frame must never take the app down; the next frame is tried instead.
        } finally {
            image.close()
        }
    }

    private fun decode(image: ImageProxy): String? {
        val plane = image.planes.firstOrNull() ?: return null
        val w = image.width
        val h = image.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (w <= 0 || h <= 0 || pixelStride != 1) return null
        if (buffer.size != w * h) buffer = ByteArray(w * h)
        val src = plane.buffer.duplicate().apply { rewind() }
        if (rowStride == w && src.remaining() >= w * h) {
            src.get(buffer, 0, w * h)
        } else {
            for (row in 0 until h) {
                val start = row * rowStride
                if (start + w > src.limit()) return null
                src.position(start)
                src.get(buffer, row * w, w)
            }
        }
        val side = (minOf(w, h) * 0.8f).toInt()
        val centre = PlanarYUVLuminanceSource(buffer, w, h, (w - side) / 2, (h - side) / 2, side, side, false)
        return read(centre) ?: read(PlanarYUVLuminanceSource(buffer, w, h, 0, 0, w, h, false))
    }

    private fun read(source: PlanarYUVLuminanceSource): String? = try {
        reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
    } catch (_: ReaderException) {
        null
    } finally {
        reader.reset()
    }
}
