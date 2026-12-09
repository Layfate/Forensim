package com.forensim.app.feature.ar

import android.Manifest
import android.content.pm.PackageManager
import android.opengl.GLSurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.BackHandler
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.IconButton
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.forensim.app.core.designsystem.OutlinedButton
import com.forensim.app.core.designsystem.ScreenScaffold
import com.forensim.app.core.designsystem.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * "Scan evidence": point the camera at a scan card picture (a fingerprint, blood spatter, shoe
 * print, ransom note or cartridge headstamp, see [ScanTargets]) and its evidence file appears on
 * it in AR. Uses OpenCV picture recognition, so it works on phones without ARCore too.
 */
@Composable
fun ScanEvidenceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var cameraGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var cameraAsked by remember { mutableStateOf(false) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> cameraGranted = ok; cameraAsked = true }
    val canScan = remember { MarkerTracker.available }
    ScreenScaffold(title = "Scan evidence", onBack = onBack) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).background(Color.Black)) {
            when {
                !canScan -> Message("Picture scanning isn't available on this device.", action = "Back" to onBack)
                !cameraGranted -> Message(
                    if (cameraAsked) "Scanning needs the camera. Allow camera access in the phone's Settings > Apps > ForenSim > Permissions."
                    else "Point the camera at a ForenSim scan card and its evidence file appears on it. Nothing is recorded or uploaded.",
                    action = "Allow camera" to { askCamera.launch(Manifest.permission.CAMERA) })
                else -> ScanView()
            }
        }
    }
}

@Composable
private fun ScanView() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycle = lifecycleOwner.lifecycle
    val feed = remember { CameraFeed(context) }
    val renderer = remember { ScanRenderer(context.assets, feed) }
    var surface by remember { mutableStateOf<GLSurfaceView?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val found by renderer.found.collectAsState()
    val tracking by renderer.tracking.collectAsState()
    // The evidence file open full-screen (stays open if the picture goes out of view).
    var reading by remember { mutableStateOf<ScanTarget?>(null) }
    BackHandler(enabled = reading != null) { reading = null }

    // The found picture's evidence file, drawn as a card in the scene.
    LaunchedEffect(found) {
        val art = found?.let { t -> withContext(Dispatchers.Default) { HoloCardArt.render(t.content) } }
        renderer.showCard(art)
    }

    // Camera preview into the 3D view, plus small frames for OpenCV to look for the pictures in
    // (same 4:3 shape, so what OpenCV measures lines up with what is shown).
    DisposableEffect(feed) {
        var provider: ProcessCameraProvider? = null
        val fourByThree = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
        val preview = Preview.Builder().setResolutionSelector(fourByThree).build().also { it.setSurfaceProvider(feed.surfaceProvider) }
        val analysisThread = Executors.newSingleThreadExecutor()
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(ResolutionStrategy(android.util.Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build())
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .build()
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                provider = future.get().also { p ->
                    p.unbindAll()
                    val camera = p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                    val lens = lensInfo(camera)
                    if (lens == null) {
                        cameraError = "This phone doesn't share its camera lens details, which scanning needs."
                    } else {
                        val scanner = ImageScanner(context.assets, lens)
                        renderer.scanner = scanner
                        analysis.setAnalyzer(analysisThread, scanner)
                    }
                }
            } catch (e: Exception) {
                cameraError = "The camera couldn't start. Close other apps using it and try again."
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            runCatching { analysis.clearAnalyzer() }
            runCatching { provider?.unbind(preview, analysis) }
            analysisThread.shutdown()
            renderer.scanner = null
            feed.release()
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    preserveEGLContextOnPause = true
                    setEGLContextClientVersion(3)
                    setEGLConfigChooser(8, 8, 8, 8, 16, 0)
                    setRenderer(renderer)
                    renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                    surface = this
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Pinch to zoom the evidence file card, double tap to fit it again.
        if (found != null) Box(
            Modifier.fillMaxSize()
                .pointerInput(renderer) { detectTransformGestures { _, _, zoom, _ -> renderer.userZoom *= zoom } }
                .pointerInput(renderer) { detectTapGestures(onDoubleTap = { renderer.resetZoom() }) },
        )

        // Searching: a scanning frame in the middle of the view.
        if (found == null) ScanFrame(Modifier.align(Alignment.Center))

        // Status chip at the top.
        Row(
            Modifier.align(Alignment.TopCenter).padding(top = Spacing.md)
                .onGloballyPositioned { renderer.safeTopPx = it.boundsInParent().bottom }
                .background(HudPanel.copy(alpha = 0.85f)).padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(8.dp).background(when {
                found == null -> HudYellow
                tracking -> Color(0xFF4BE38A)
                else -> HudCyan
            }, CircleShape))
            Text(found?.let { "${it.content.title.uppercase()} ${if (tracking) "IDENTIFIED" else "PINNED"}" } ?: "SCANNING FOR EVIDENCE",
                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }

        // Hint and the print button at the bottom.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .onGloballyPositioned { renderer.safeBottomPx = it.boundsInParent().top }
            .padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Column(
                Modifier.fillMaxWidth().drawBehind { hudFrame(HudPanel.copy(alpha = 0.88f)) }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("CURRENT OBJECTIVE", color = HudCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Text(cameraError ?: if (found != null)
                    "The file stays pinned beside the picture as you move. Pinch to zoom, double tap to reset, or tap Read file."
                else "Point the camera at a scan card: ${ScanTargets.all.joinToString(", ") { it.content.title.lowercase() }}. Hold it flat and well lit.",
                    color = Color.White, fontSize = 15.sp, lineHeight = 20.sp)
            }
            if (found == null) OutlinedButton(onClick = { runCatching { ScanSheet.print(context) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.Black.copy(alpha = 0.55f), contentColor = Color.White)) {
                Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(Spacing.xs)); Text("Print scan cards")
            }
            found?.let { t ->
                OutlinedButton(onClick = { reading = t },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.Black.copy(alpha = 0.55f), contentColor = Color.White)) {
                    Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(Spacing.xs)); Text("Read file")
                }
            }
        }

        reading?.let { EvidenceFileView(it.content, onClose = { reading = null }) }
    }

    // The rotation sensor (keeps the card pinned in place) and the 3D view run only while the screen is visible.
    RotationSensorEffect(surface, renderer::onRotation)
}

/** Corner brackets with a line sweeping down between them: "looking for a picture". */
@Composable
private fun ScanFrame(modifier: Modifier = Modifier) {
    val sweep by rememberInfiniteTransition(label = "scan").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Reverse), label = "sweep",
    )
    Canvas(modifier.size(240.dp, 300.dp)) {
        val arm = 36.dp.toPx()
        val s = 3.dp.toPx()
        for ((x, y, dx, dy) in listOf(
            listOf(0f, 0f, 1f, 1f), listOf(size.width, 0f, -1f, 1f), listOf(0f, size.height, 1f, -1f), listOf(size.width, size.height, -1f, -1f),
        )) {
            drawLine(HudCyan, Offset(x, y), Offset(x + arm * dx, y), strokeWidth = s)
            drawLine(HudCyan, Offset(x, y), Offset(x, y + arm * dy), strokeWidth = s)
        }
        val y = size.height * sweep
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, HudCyan.copy(alpha = 0.25f)), startY = y - 40.dp.toPx(), endY = y),
            topLeft = Offset(8.dp.toPx(), (y - 40.dp.toPx()).coerceAtLeast(0f)),
            size = androidx.compose.ui.geometry.Size(size.width - 16.dp.toPx(), minOf(40.dp.toPx(), y)))
        drawLine(HudCyan, Offset(8.dp.toPx(), y), Offset(size.width - 8.dp.toPx(), y), strokeWidth = 2.dp.toPx())
    }
}

/** The evidence file as plain, large text over the camera, scrollable: the readable version of the AR card. */
@Composable
private fun EvidenceFileView(c: HoloCardContent, onClose: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.9f))
            // Taps on the backdrop don't reach the camera view underneath.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Column(
            Modifier.fillMaxSize().padding(Spacing.md).drawBehind { hudFrame(HudPanel) }
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(c.title.uppercase(), color = HudCyan, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, lineHeight = 28.sp)
                    Text(c.kicker.uppercase(), color = HudMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                }
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Close", tint = Color.White) }
            }
            FileSection("Description") { FileBody(c.description) }
            if (c.facts.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                c.facts.forEach { (k, v) -> Column(Modifier.weight(1f)) { FileCaption(k); FileBody(v) } }
            }
            if (c.bullets.isNotEmpty()) FileSection(c.bulletsCaption) {
                c.bullets.forEach { b ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.padding(top = 8.dp).size(6.dp).background(HudCyan))
                        FileBody(b)
                    }
                }
            }
            c.notes.forEach { (k, v) -> FileSection(k) { FileBody(v) } }
        }
    }
}

@Composable
private fun FileSection(caption: String, content: @Composable () -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { FileCaption(caption); content() }

@Composable
private fun FileCaption(text: String) =
    Text(text.uppercase(), color = HudCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)

@Composable
private fun FileBody(text: String) = Text(text, color = Color.White, fontSize = 17.sp, lineHeight = 24.sp)
