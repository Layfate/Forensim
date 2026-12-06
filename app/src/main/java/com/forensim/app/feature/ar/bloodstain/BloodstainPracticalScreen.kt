package com.forensim.app.feature.ar.bloodstain

import android.Manifest
import android.content.pm.PackageManager
import android.opengl.GLSurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.forensim.app.core.designsystem.ScreenScaffold
import com.forensim.app.feature.ar.ArAnchoredPanel
import com.forensim.app.feature.ar.ArSupport
import com.forensim.app.feature.ar.CameraFeed
import com.forensim.app.feature.ar.CameraPreviewEffect
import com.forensim.app.feature.ar.RotationSensorEffect
import com.forensim.app.feature.ar.detectCapabilities
import com.forensim.app.feature.ar.rememberArUnusable
import com.forensim.app.feature.ar.HudCyan
import com.forensim.app.feature.ar.HudInk
import com.forensim.app.feature.ar.HudMuted
import com.forensim.app.feature.ar.HudPanel
import com.forensim.app.feature.ar.HudYellow
import com.forensim.app.feature.ar.Message
import com.forensim.app.feature.ar.ScreenPoint
import com.forensim.app.feature.ar.activity
import com.forensim.app.feature.ar.displayRotation
import com.forensim.app.feature.ar.hudFrame
import com.forensim.app.feature.ar.rememberArSupport
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableException
import com.google.ar.core.exceptions.UnavailableSdkTooOldException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * AR practical: bloodstain pattern analysis by the stringing method, on the student's own wall.
 *
 * Best in full AR (ARCore): real walls, real distances, walking up to the stains and round the
 * strings. Phones ARCore doesn't support (it says "device not compatible") get camera view: the
 * live camera with a virtual wall held in place by the rotation sensor, and walking done by
 * gesture. The steps, measuring and grading are the same in both.
 */
@Composable
fun BloodstainPracticalScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val support = rememberArSupport()
    val canCameraView = remember { detectCapabilities(context).let { it.camera && it.gyroscope } }
    // Set when the student picks camera view, or when ARCore turns out not to work on this phone.
    var cameraView by rememberSaveable { mutableStateOf(false) }
    var cameraGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var cameraAsked by remember { mutableStateOf(false) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> cameraGranted = ok; cameraAsked = true }
    var installError by remember { mutableStateOf<String?>(null) }
    var installRequested by remember { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleResumeEffect(installRequested) {
        if (installRequested) {
            context.activity()?.let { act ->
                runCatching { ArCoreApk.getInstance().requestInstall(act, false) }
                    .onFailure { e -> if (e is UnavailableUserDeclinedInstallationException) installError = "AR was not installed." }
            }
            installRequested = false
        }
        onPauseOrDispose { }
    }
    val useCameraView = cameraView || (support == ArSupport.UNSUPPORTED && canCameraView)
    val cameraViewOffer: Pair<String, () -> Unit>? = if (canCameraView) "Use camera view instead" to {
        rememberArUnusable(context); cameraView = true
    } else null

    ScreenScaffold(title = "Bloodstain stringing", onBack = onBack) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).background(Color.Black)) {
            when {
                !useCameraView && support == ArSupport.CHECKING -> Message("Checking whether this phone supports AR…")
                !useCameraView && support == ArSupport.UNSUPPORTED -> Message(
                    "This practical needs a camera and a motion sensor, and this phone doesn't have both. " +
                        "Bloodstains are still part of the 3D crime scene simulations.", action = "Back" to onBack)
                !useCameraView && support == ArSupport.NEEDS_INSTALL -> Message(
                    installError ?: "Full AR needs the free \"Google Play Services for AR\" app. Install it, then come back.",
                    action = "Install" to {
                        context.activity()?.let { act ->
                            try {
                                installRequested = ArCoreApk.getInstance().requestInstall(act, true) == ArCoreApk.InstallStatus.INSTALL_REQUESTED
                            } catch (e: UnavailableException) {
                                installError = "AR couldn't be installed on this phone."
                            }
                        }
                    },
                    secondary = cameraViewOffer)
                !cameraGranted -> Message(
                    if (cameraAsked) "This needs the camera to show your wall. Allow camera access in the phone's Settings > Apps > ForenSim > Permissions."
                    else "A blood spatter pattern appears on a wall in your room through the camera. Nothing is recorded or uploaded.",
                    action = "Allow camera" to { askCamera.launch(Manifest.permission.CAMERA) })
                useCameraView -> StringingCameraView(onBack)
                else -> StringingArView(onBack, onUnavailable = if (canCameraView) ({ cameraView = true }) else null)
            }
        }
    }
}

/** Full AR: ARCore finds the floor and the wall, and the student walks round. */
@Composable
private fun StringingArView(onDone: () -> Unit, onUnavailable: (() -> Unit)?) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var error by remember { mutableStateOf<String?>(null) }
    val started = remember {
        runCatching {
            Session(context).also { s ->
                s.configure(Config(s).apply {
                    planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                    lightEstimationMode = Config.LightEstimationMode.AMBIENT_INTENSITY
                    updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    focusMode = Config.FocusMode.AUTO
                })
            }
        }
    }
    val session = started.getOrNull()
    if (session == null) {
        val e = started.exceptionOrNull()
        // This phone can't run ARCore (its quick check can say "supported" all the same): don't
        // try again next time, and go on in camera view now.
        if (e is UnavailableDeviceNotCompatibleException || e is UnavailableSdkTooOldException) {
            LaunchedEffect(Unit) { rememberArUnusable(context) }
        }
        if (onUnavailable != null) { LaunchedEffect(Unit) { onUnavailable() }; return }
        Message("AR couldn't start: ${e?.message ?: e?.javaClass?.simpleName ?: "unknown error"}", action = "Back" to onDone)
        return
    }

    var seed by rememberSaveable { mutableIntStateOf(Random.nextInt()) }
    val pattern = remember(seed) { BloodstainPattern.generate(seed) }
    val renderer = remember(session) {
        StringingRenderer(session, context.assets, pattern, displayRotation = { displayRotation(context) })
    }
    var surface by remember { mutableStateOf<GLSurfaceView?>(null) }
    // Declared first so it is disposed last: stop drawing, pause ARCore, then close it.
    DisposableEffect(session) {
        onDispose {
            runCatching { surface?.onPause() }
            runCatching { session.pause() }
            session.close()
        }
    }

    StringingPractical(renderer, pattern, seed, onNewPattern = { seed = Random.nextInt() }, error = error,
        onSurface = { surface = it }, onDone = onDone)

    // ARCore and the GL view follow the screen: camera on while visible, off when it isn't.
    DisposableEffect(lifecycle, surface, session) {
        fun start() {
            try {
                session.resume()
                surface?.onResume()
            } catch (e: CameraNotAvailableException) {
                error = "The camera is in use by another app. Close it and try again."
            }
        }
        fun stop() { runCatching { surface?.onPause() }; runCatching { session.pause() } }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> start()
                Lifecycle.Event.ON_PAUSE -> stop()
                else -> Unit
            }
        }
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) start()
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            stop()
        }
    }
}

/** Camera view, for phones without ARCore: live camera, rotation sensor, a virtual wall. */
@Composable
private fun StringingCameraView(onDone: () -> Unit) {
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    var seed by rememberSaveable { mutableIntStateOf(Random.nextInt()) }
    val pattern = remember(seed) { BloodstainPattern.generate(seed) }
    val feed = remember { CameraFeed(context) }
    val renderer = remember(feed) {
        StringingRenderer(null, context.assets, pattern, displayRotation = { displayRotation(context) }, feed = feed)
    }
    var surface by remember { mutableStateOf<GLSurfaceView?>(null) }
    CameraPreviewEffect(feed, onError = { error = it })
    StringingPractical(renderer, pattern, seed, onNewPattern = { seed = Random.nextInt() }, error = error,
        onSurface = { surface = it }, onDone = onDone)
    RotationSensorEffect(surface, renderer::onRotation)
}

/** The practical itself, the same in full AR and camera view: the 3D view, the steps and the HUD. */
@Composable
private fun StringingPractical(
    renderer: StringingRenderer,
    pattern: BloodstainPattern,
    seed: Int,
    onNewPattern: () -> Unit,
    error: String?,
    onSurface: (GLSurfaceView) -> Unit,
    onDone: () -> Unit,
) {
    val cameraView = renderer.cameraView
    LaunchedEffect(pattern) { renderer.restart(pattern) }
    val status by renderer.status.collectAsState()
    val points by renderer.points.collectAsState()
    val convergence by renderer.convergence.collectAsState()
    val placedSeed by renderer.placedSeed.collectAsState()

    var step by remember(seed) { mutableStateOf(PracticalStep.PLACE) }
    var measurements by remember(seed) { mutableStateOf(mapOf<Int, StainMeasurement>()) }
    var selected by remember(seed) { mutableStateOf<Int?>(null) }
    var originDistance by remember(seed) { mutableFloatStateOf(0.5f) }
    var answer by remember(seed) { mutableStateOf<SourcePosition?>(null) }
    LaunchedEffect(placedSeed, seed) { if (placedSeed == seed && step == PracticalStep.PLACE) step = PracticalStep.MEASURE }

    // The renderer reads these on the GL thread.
    SideEffect {
        renderer.step = step
        renderer.measurements = measurements
        renderer.selected = selected
        renderer.originDistance = originDistance
    }

    val result = remember(step, answer) {
        val c = convergence
        val a = answer
        if (step == PracticalStep.RESULTS && c != null && a != null) StringingGrader.grade(pattern, measurements, c, originDistance, a) else null
    }
    val newPattern = onNewPattern

    // Back steps back through the practical before leaving it.
    BackHandler(enabled = selected != null || step in PracticalStep.CONVERGENCE..PracticalStep.INTERPRET) {
        if (selected != null) selected = null else step = PracticalStep.entries[step.ordinal - 1]
    }

    val density = LocalDensity.current
    val onTap by rememberUpdatedState { p: Offset ->
        when (step) {
            PracticalStep.PLACE, PracticalStep.CONVERGENCE -> renderer.tap(p.x, p.y)
            PracticalStep.MEASURE -> {
                val reach = with(density) { 44.dp.toPx() }
                points.stains.minByOrNull { (_, s) -> hypot(s.x - p.x, s.y - p.y) }
                    ?.takeIf { (_, s) -> hypot(s.x - p.x, s.y - p.y) < reach }?.let { (id, _) -> selected = id }
            }
            else -> Unit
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
                    onSurface(this)
                }
            },
            modifier = Modifier.fillMaxSize()
                .pointerInput(renderer) { detectTapGestures { p -> onTap(p) } }
                // Camera view can't follow the student walking: drag sideways to walk round the
                // wall, pinch to step closer or back.
                .then(if (!cameraView) Modifier else Modifier.pointerInput(renderer) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        renderer.moveView(-pan.x / size.width * 120f, zoom)
                    }
                }),
        )

        error?.let { Message(it) }

        if (step != PracticalStep.PLACE && step != PracticalStep.RESULTS) {
            StainTags(pattern, points.stains, measurements, selected, clickable = step == PracticalStep.MEASURE && selected == null,
                onSelect = { selected = it })
        }
        if (step in PracticalStep.CONVERGENCE..PracticalStep.INTERPRET && convergence != null) {
            points.convergence?.let { WorldTag(it, "CONVERGENCE", "%.2f m above floor".format(pattern.originHeight + convergence!!.v), HudCyan) }
        }
        if (step == PracticalStep.ORIGIN) {
            points.origin?.let { WorldTag(it, "ORIGIN", "${(originDistance * 100).roundToInt()} cm from wall", HudYellow, below = true) }
        }

        PracticalHeader(step, tracking = status.phase == WallPhase.PLACED || status.phase == WallPhase.READY_TO_PLACE, cameraView = cameraView,
            canRestart = step != PracticalStep.PLACE, onRestart = newPattern, modifier = Modifier.align(Alignment.TopCenter))

        if (selected == null && step != PracticalStep.RESULTS) {
            ObjectivePanel(Modifier.align(Alignment.BottomCenter)) {
                when (step) {
                    PracticalStep.PLACE -> Objective(status.problem ?: when (status.phase) {
                        WallPhase.STARTING -> "Starting the camera…"
                        WallPhase.FIND_FLOOR -> "Point the camera down at the floor and move it slowly until the floor is found."
                        WallPhase.FIND_WALL -> if (cameraView) "Hold the phone upright, facing a clear wall."
                            else "Now aim at a clear wall about a metre away. Plain walls are hard to detect: aiming at the floor right where it meets the wall works too."
                        WallPhase.READY_TO_PLACE -> if (cameraView)
                            "Stand about 1.5 m from a clear wall, face it and tap. This phone can't track real walls, so a practice wall appears in front of you."
                            else "Tap to put the blood spatter on the wall where the ring is."
                        WallPhase.PLACED, WallPhase.TRACKING_LOST -> "Point back at the wall."
                    })
                    PracticalStep.MEASURE -> {
                        Objective((if (cameraView) "Pinch to step closer to the wall and turn the phone to look around. " else "Walk up to the wall. ") +
                            "Tap a numbered stain to measure it. Measure at least ${BloodstainPattern.MIN_MEASURED}: more stains give a more reliable answer.")
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("${measurements.size} of ${pattern.stains.size} measured", color = HudMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            HudButton("Next: convergence", enabled = measurements.size >= BloodstainPattern.MIN_MEASURED,
                                onClick = { step = PracticalStep.CONVERGENCE })
                        }
                    }
                    PracticalStep.CONVERGENCE -> {
                        Objective("Each measured stain has a cyan line drawn back along its path. " +
                            (if (cameraView) "Pinch in to step back, " else "Step back ") + "and tap the wall where the lines cross: the area of convergence.")
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(convergence?.let { "Marked · %.2f m above the floor".format(pattern.originHeight + it.v) } ?: "Not marked yet",
                                color = HudMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            HudButton("Confirm", enabled = convergence != null, onClick = { step = PracticalStep.ORIGIN })
                        }
                    }
                    PracticalStep.ORIGIN -> {
                        Objective("Red strings now leave each stain at its impact angle. " +
                            (if (cameraView) "Drag sideways to walk round to the side" else "Walk to the side") +
                            " to see where they meet, then slide the yellow marker there: the area of origin.")
                        Text("Distance from the wall: ${(originDistance * 100).roundToInt()} cm", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Slider(originDistance, onValueChange = { originDistance = it }, valueRange = 0.05f..1.5f,
                            colors = SliderDefaults.colors(thumbColor = HudYellow, activeTrackColor = HudYellow, inactiveTrackColor = HudCyan.copy(alpha = 0.3f)))
                        HudButton("Confirm area of origin", onClick = { step = PracticalStep.INTERPRET }, modifier = Modifier.fillMaxWidth())
                    }
                    PracticalStep.INTERPRET -> {
                        val h = convergence?.let { pattern.originHeight + it.v }
                        Objective(buildString {
                            append("What position was the blood source most likely in when it was struck?")
                            if (h != null) append(" Your area of origin is %.2f m above the floor.".format(h))
                        })
                        SourcePosition.entries.forEach { pos ->
                            Choice("${pos.label}  ·  ${pos.range}", answer == pos, Modifier.fillMaxWidth()) {
                                answer = pos; step = PracticalStep.RESULTS
                            }
                        }
                    }
                    PracticalStep.RESULTS -> Unit
                }
            }
        }

        // Measuring: pinned beside the stain on the wall.
        val measuring = selected?.let { id -> pattern.stains.firstOrNull { it.id == id } }
        ArAnchoredPanel(visible = measuring != null, anchor = selected?.let { points.stains[it] }, onDismiss = { selected = null },
            topInset = 96.dp, bottomInset = 16.dp) {
            measuring?.let { s ->
                StainMeasureContent(s, measurements[s.id], onSave = { m -> measurements = measurements + (s.id to m); selected = null },
                    onClose = { selected = null })
            }
        }
        // Results: pinned to the area of origin in the air in front of the wall.
        ArAnchoredPanel(visible = result != null, anchor = points.origin, onDismiss = null, topInset = 96.dp, accent = HudGreen) {
            result?.let { StringingResultContent(it, onNewPattern = newPattern, onDone = onDone) }
        }
    }
}

/** Top HUD: practical name, the step, AR tracking state, and "new pattern". */
@Composable
private fun PracticalHeader(step: PracticalStep, tracking: Boolean, cameraView: Boolean, canRestart: Boolean, onRestart: () -> Unit, modifier: Modifier = Modifier) {
    val (n, title) = when (step) {
        PracticalStep.PLACE -> 1 to "Set up the wall"
        PracticalStep.MEASURE -> 2 to "Measure the stains"
        PracticalStep.CONVERGENCE -> 3 to "Area of convergence"
        PracticalStep.ORIGIN -> 4 to "Area of origin"
        PracticalStep.INTERPRET -> 5 to "Interpret"
        PracticalStep.RESULTS -> 5 to "Results"
    }
    Column(modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().drawBehind { hudFrame(HudPanel.copy(alpha = 0.82f)) }.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("FORENSIM / AR PRACTICAL", color = HudCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Text("%02d / 05".format(n), color = HudCyan, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            if (canRestart) {
                Spacer(Modifier.size(8.dp))
                Box(Modifier.size(40.dp).clickable(onClick = onRestart).semantics { contentDescription = "New pattern" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.RestartAlt, contentDescription = null, tint = HudYellow)
                }
            }
        }
        Row(
            Modifier.background(HudPanel.copy(alpha = 0.75f)).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(8.dp).background(if (tracking) HudGreen else HudYellow, shape = androidx.compose.foundation.shape.CircleShape))
            Text(when { !tracking -> "SEARCHING"; cameraView -> "CAMERA VIEW"; else -> "AR TRACKING" }, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
    }
}

@Composable
private fun ObjectivePanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(12.dp).widthIn(max = 560.dp)
            .drawBehind { hudFrame(HudPanel.copy(alpha = 0.88f)) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("CURRENT OBJECTIVE", color = HudCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
        content()
    }
}

@Composable
private fun Objective(text: String) {
    Text(text, color = Color.White, fontSize = 15.sp, lineHeight = 20.sp)
}

/**
 * Numbered evidence tags pinned to the stains on the wall: yellow to measure, green once
 * measured, cyan for the one being measured.
 */
@Composable
private fun StainTags(
    pattern: BloodstainPattern,
    at: Map<Int, ScreenPoint>,
    measured: Map<Int, StainMeasurement>,
    selected: Int?,
    clickable: Boolean,
    onSelect: (Int) -> Unit,
) {
    val density = LocalDensity.current
    val lift = with(density) { 30.dp.toPx() }
    val side = with(density) { 12.dp.toPx() }
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            for (s in pattern.stains) {
                val p = at[s.id] ?: continue
                val c = colorFor(s.id, measured, selected)
                drawLine(c, Offset(p.x, p.y), Offset(p.x + side, p.y - lift), strokeWidth = 1.5.dp.toPx())
                drawCircle(c, radius = 2.5.dp.toPx(), center = Offset(p.x, p.y))
            }
        }
        for (s in pattern.stains) {
            val p = at[s.id] ?: continue
            val c = colorFor(s.id, measured, selected)
            Box(
                Modifier.offset { IntOffset((p.x + side).roundToInt(), (p.y - lift - 28.dp.toPx()).roundToInt()) }
                    .size(30.dp, 28.dp)
                    .background(c)
                    .then(if (clickable) Modifier.clickable { onSelect(s.id) } else Modifier)
                    .semantics { contentDescription = "Stain ${s.id}" + if (s.id in measured) ", measured" else "" },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (s.id in measured) "✓${s.id}" else "${s.id}", color = HudInk, fontWeight = FontWeight.Black, fontSize = 13.sp)
            }
        }
    }
}

private fun colorFor(id: Int, measured: Map<Int, StainMeasurement>, selected: Int?) = when {
    id == selected -> HudCyan
    id in measured -> HudGreen
    else -> HudYellow
}

/** A small label pinned to a point in the scene, with a leader line. */
@Composable
private fun WorldTag(p: ScreenPoint, title: String, detail: String, color: Color, below: Boolean = false) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val reach = with(density) { 40.dp.toPx() }
        val dy = if (below) reach else -reach
        Canvas(Modifier.fillMaxSize()) {
            drawLine(color, Offset(p.x, p.y), Offset(p.x + reach * 0.6f, p.y + dy), strokeWidth = 1.5.dp.toPx())
        }
        val maxX = constraints.maxWidth - with(density) { 180.dp.toPx() }
        Column(
            Modifier.offset {
                IntOffset((p.x + reach * 0.6f).coerceIn(0f, maxX.coerceAtLeast(0f)).roundToInt(),
                    (p.y + dy - if (below) 0f else 44.dp.toPx()).roundToInt())
            }.background(HudPanel.copy(alpha = 0.85f)).drawBehind {
                drawLine(color, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = 3.dp.toPx())
            }.padding(start = 10.dp, end = 10.dp, top = 5.dp, bottom = 6.dp),
        ) {
            Text(title, color = color, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
            Text(detail, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
