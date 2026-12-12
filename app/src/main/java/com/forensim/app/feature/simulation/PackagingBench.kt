package com.forensim.app.feature.simulation

import android.opengl.GLSurfaceView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.ForensimTheme
import com.forensim.app.core.designsystem.OutlinedButton
import com.forensim.app.core.designsystem.PrimaryButton
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.engine.GameAction
import com.forensim.app.engine.PackagingSubject
import com.forensim.app.engine.SimulationGame
import com.forensim.app.engine.interaction.Tool
import com.forensim.app.engine.renderer.HdConfigChooser
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * The evidence packaging mini-game, opened from the inventory for one collected item. On a 3D lab
 * bench the investigator does each step by hand: picks a container (paper bag, plastic bag or
 * evidence box, turning on the bench), drags the item into it, folds / presses / closes it, lays
 * evidence tape over the seal, signs across the seal, and attaches the label.
 *
 * Only the label step records anything ([GameAction.Package]), so closing the bench part-way leaves
 * the item waiting in the inventory. Scoring stays in [SimulationGame]: guided training refuses a
 * wrong container here ([SimulationGame.packagingRefusal]); other modes accept it and score it.
 *
 * [recommended] is the container the training guide points at (guided training only).
 */
@Composable
fun PackagingBench(game: SimulationGame, evidenceId: String, recommended: Tool?, caseLabel: String, onClose: () -> Unit) {
    val subject = remember(evidenceId) { game.packagingSubject(evidenceId) }
    if (subject == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val context = LocalContext.current
    val renderer = remember(evidenceId) { PackagingBenchRenderer(context.assets, subject) }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var stage by remember { mutableStateOf(BenchStage.CHOOSE) }
    var selected by remember { mutableIntStateOf(0) }
    var refusal by remember { mutableStateOf<String?>(null) }
    var seal by remember { mutableFloatStateOf(0f) }
    var tape by remember { mutableFloatStateOf(0f) }
    var strokes by remember { mutableStateOf<List<List<FloatArray>>>(emptyList()) }
    var signProblem by remember { mutableStateOf<String?>(null) }
    val label = remember { Animatable(0f) }
    var screen by remember { mutableStateOf(IntSize.Zero) }
    val signedAt = remember { mutableStateOf<Instant?>(null) }

    val chosen = renderer.containers[selected]
    val labelK = label.value
    // Keep the package clear of the side panels: the container list (left) and the label (right).
    val density = LocalDensity.current
    val viewShift = if (screen.width <= 0) 0f else with(density) {
        when (stage) {
            BenchStage.CHOOSE -> (CHOOSE_PANEL_WIDTH + Spacing.sm * 2).toPx() / screen.width
            BenchStage.LABEL -> -(LABEL_CARD_WIDTH + Spacing.md * 2).toPx() / screen.width
            else -> 0f
        }
    }
    // Keep the renderer in step with the UI.
    androidx.compose.runtime.SideEffect {
        renderer.selected = selected
        renderer.viewShift = viewShift
        renderer.stage = stage
        renderer.chosen = chosen
        renderer.sealProgress = seal
        renderer.tapeProgress = tape
        renderer.labelProgress = labelK
        renderer.strokes = strokes
    }

    val placed by renderer.placed.collectAsStateWithLifecycle()
    val misses by renderer.misses.collectAsStateWithLifecycle()
    val itemHint by renderer.itemHint.collectAsStateWithLifecycle()
    val sealArea by renderer.sealArea.collectAsStateWithLifecycle()

    val steps = if (chosen == Tool.PLASTIC_BAG) listOf(BenchStage.CHOOSE, BenchStage.PLACE, BenchStage.SEAL, BenchStage.SIGN, BenchStage.LABEL)
        else listOf(BenchStage.CHOOSE, BenchStage.PLACE, BenchStage.SEAL, BenchStage.TAPE, BenchStage.SIGN, BenchStage.LABEL)

    // Each hand step finishes on its own once it is complete.
    LaunchedEffect(placed, stage) {
        if (stage == BenchStage.PLACE && placed) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(450); stage = BenchStage.SEAL
        }
    }
    LaunchedEffect(seal >= 1f, stage) {
        if (stage == BenchStage.SEAL && seal >= 1f) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(400); stage = if (chosen == Tool.PLASTIC_BAG) BenchStage.SIGN else BenchStage.TAPE
        }
    }
    LaunchedEffect(tape >= 1f, stage) {
        if (stage == BenchStage.TAPE && tape >= 1f) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(400); stage = BenchStage.SIGN
        }
    }

    fun attachLabel() {
        scope.launch {
            label.animateTo(1f, tween(1100, easing = LinearEasing))
            game.post(GameAction.Package(evidenceId, chosen))
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            stage = BenchStage.DONE
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black).onSizeChanged { screen = it }
            .semantics { contentDescription = "Evidence packaging bench" }
            // Nothing reaches the paused scene's move / look controls underneath.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
    ) {
        BenchSurface(renderer)

        // Touch layer for the current step.
        val touch = when (stage) {
            BenchStage.CHOOSE -> Modifier.pointerInput(stage) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = {
                        val next = when {
                            total < -60f -> selected + 1
                            total > 60f -> selected - 1
                            else -> selected
                        }.coerceIn(0, renderer.containers.size - 1)
                        if (next != selected) { selected = next; refusal = null; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                    },
                ) { change, dx -> change.consume(); total += dx }
            }
            BenchStage.PLACE -> Modifier.pointerInput(stage) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    renderer.touch(0, down.position.x, down.position.y)
                    while (true) {
                        val event = awaitPointerEvent()
                        val c = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (c.pressed) {
                            renderer.touch(1, c.position.x, c.position.y); c.consume()
                        } else {
                            renderer.touch(2, c.position.x, c.position.y); break
                        }
                    }
                }
            }
            BenchStage.SEAL -> Modifier.pointerInput(stage, chosen) {
                detectDragGestures { change, drag ->
                    change.consume()
                    val delta = if (chosen == Tool.PLASTIC_BAG) drag.x / (size.width * 0.38f) else drag.y / (size.height * 0.42f)
                    seal = (seal + delta).coerceIn(0f, 1f)
                }
            }
            BenchStage.TAPE -> Modifier.pointerInput(stage) {
                detectDragGestures { change, drag ->
                    change.consume()
                    val width = (sealArea?.width ?: (size.width / 2)).coerceAtLeast(120)
                    tape = (tape + drag.x / (width * 0.9f)).coerceIn(0f, 1f)
                }
            }
            BenchStage.SIGN -> Modifier.pointerInput(stage, sealArea) {
                val r = sealArea ?: return@pointerInput
                val h = r.height.coerceAtLeast(12).toFloat()
                val w = r.width.coerceAtLeast(40).toFloat()
                fun uv(o: Offset) = floatArrayOf(((o.x - r.left) / w).coerceIn(-0.05f, 1.05f), ((o.y - r.top) / h).coerceIn(-1.6f, 2.6f))
                fun inZone(o: Offset) = o.x > r.left - w * 0.05f && o.x < r.right + w * 0.05f && o.y > r.top - h * 1.6f && o.y < r.bottom + h * 1.6f
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (!inZone(down.position)) return@awaitEachGesture
                    signProblem = null
                    var stroke = listOf(uv(down.position))
                    strokes = strokes + listOf(stroke)
                    while (true) {
                        val event = awaitPointerEvent()
                        val c = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        c.consume()
                        stroke = stroke + listOf(uv(c.position))
                        strokes = strokes.dropLast(1) + listOf(stroke)
                    }
                }
            }
            else -> Modifier
        }
        Box(Modifier.fillMaxSize().then(touch))

        // On-screen guides for the step.
        when (stage) {
            BenchStage.PLACE -> itemHint?.let { DragHint(it) }
            BenchStage.SEAL -> SwipeHint(vertical = chosen != Tool.PLASTIC_BAG, Modifier.align(Alignment.Center))
            BenchStage.TAPE -> sealArea?.let { r -> SwipeAcross(r) }
            BenchStage.SIGN -> sealArea?.let { r -> SignZone(r) }
            else -> Unit
        }

        // Top: close, item, and the steps.
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().safeDrawingPadding().padding(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Close, contentDescription = if (stage == BenchStage.DONE) "Back to the scene" else "Stop packaging")
            }
            Spacer(Modifier.width(Spacing.sm))
            Box(Modifier.weight(1f)) {
                Surface(color = ForensimTheme.colors.hudScrim, contentColor = ForensimTheme.colors.onHud, shape = RoundedCornerShape(12.dp)) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text((subject.itemNumber?.let { "Item $it · " } ?: "") + subject.type.displayName,
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text("Packaging bench", style = MaterialTheme.typography.labelSmall, color = ForensimTheme.colors.onHudMuted, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.width(Spacing.sm))
            StepBar(steps, stage, onBackToChoose = if (stage == BenchStage.PLACE) ({ stage = BenchStage.CHOOSE }) else null)
        }

        // Bottom: what to do now.
        Column(
            Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(Spacing.sm).widthIn(max = 720.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (stage) {
                BenchStage.CHOOSE -> Unit
                BenchStage.PLACE -> Instruction(
                    if (misses > 0) "Drop it right over the opening of the ${chosen.label.lowercase()}."
                    else "Drag the ${itemNoun(subject)} into the ${chosen.label.lowercase()}.",
                    secondary = if (chosen != Tool.EVIDENCE_BOX) "It turns upright as you lift it, so it slides in end first." else null,
                    back = { stage = BenchStage.CHOOSE },
                )
                BenchStage.SEAL -> Instruction(
                    when (chosen) {
                        Tool.PAPER_BAG -> "Swipe down to fold the top of the bag over."
                        Tool.PLASTIC_BAG -> "Swipe across to press the red seal strip shut."
                        else -> "Swipe down to close the lid."
                    },
                    progress = seal,
                )
                BenchStage.TAPE -> Instruction(
                    "Swipe across to lay evidence tape over the ${if (chosen == Tool.PAPER_BAG) "fold" else "lid's edge"}.",
                    secondary = "Tape covers every opening, so the package can't be opened without it showing.",
                    progress = tape,
                )
                BenchStage.SIGN -> SignPanel(
                    container = chosen, problem = signProblem, hasInk = strokes.isNotEmpty(),
                    onClear = { strokes = emptyList(); signProblem = null },
                    onDone = {
                        val r = sealArea
                        val why = signatureProblem(strokes, r, chosen)
                        if (why != null) { signProblem = why; haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
                        else { signedAt.value = Instant.now(); stage = BenchStage.LABEL }
                    },
                )
                BenchStage.LABEL -> Unit
                BenchStage.DONE -> Surface(color = ForensimTheme.colors.hudScrim, contentColor = ForensimTheme.colors.onHud, shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(Spacing.md), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Sealed in a ${chosen.label.lowercase()}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Taped, signed across the seal, labelled and entered in the chain of custody.",
                            style = MaterialTheme.typography.bodySmall, color = ForensimTheme.colors.onHudMuted, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(Spacing.sm))
                        PrimaryButton("Back to the scene", onClick = onClose)
                    }
                }
            }
        }

        if (stage == BenchStage.CHOOSE) {
            ChoosePanel(
                containers = renderer.containers, selected = selected, recommended = recommended, item = itemNoun(subject),
                refusal = refusal,
                onSelect = { if (it != selected) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); selected = it; refusal = null },
                onUse = {
                    val why = game.packagingRefusal(evidenceId, chosen)
                    if (why != null) { refusal = why; haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
                    else { refusal = null; stage = BenchStage.PLACE }
                },
                modifier = Modifier.align(Alignment.BottomStart).safeDrawingPadding()
                    .padding(start = Spacing.sm, end = Spacing.sm, bottom = Spacing.sm, top = 72.dp).width(CHOOSE_PANEL_WIDTH),
            )
        }

        if (stage == BenchStage.LABEL) {
            LabelCard(
                subject = subject, caseLabel = caseLabel, container = chosen, signedAt = signedAt.value,
                attaching = label.isRunning, onAttach = ::attachLabel,
                // Below the step bar, down to the bottom edge; the details scroll, the button stays put.
                modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding()
                    .padding(start = Spacing.md, end = Spacing.md, top = 68.dp, bottom = Spacing.sm).width(LABEL_CARD_WIDTH),
            )
        }
    }
}

/** What actually goes in the container: the item, or what was taken from it. */
private fun itemNoun(s: PackagingSubject) = when (s.collectTool) {
    Tool.SWAB_KIT -> "swab"
    Tool.PRINT_KIT -> "lift card"
    Tool.CASTING_KIT -> "cast"
    else -> s.type.displayName.lowercase()
}

private fun containerFacts(tool: Tool) = when (tool) {
    Tool.PAPER_BAG -> "Breathable kraft paper: moisture can escape."
    Tool.PLASTIC_BAG -> "Airtight and see-through, with a tamper-evident seal strip."
    else -> "Rigid cardboard: nothing inside can be crushed or poke through."
}

/** Why a signature isn't acceptable yet, or null. It must sit on the seal and run off it onto the package. */
internal fun signatureProblem(strokes: List<List<FloatArray>>, rect: BenchRect?, container: Tool): String? {
    if (strokes.isEmpty() || rect == null) return "Sign your initials with your finger across the seal."
    val w = rect.width.coerceAtLeast(1).toFloat()
    val h = rect.height.coerceAtLeast(1).toFloat()
    var length = 0f
    for (s in strokes) for (i in 1 until s.size) length += hypot((s[i][0] - s[i - 1][0]) * w, (s[i][1] - s[i - 1][1]) * h)
    val points = strokes.flatten()
    val seal = if (container == Tool.PLASTIC_BAG) "seal strip" else "tape"
    val pack = if (container == Tool.EVIDENCE_BOX) "box" else "bag"
    return when {
        length < w * 0.3f -> "Write your initials a little bigger, across the $seal."
        points.none { it[1] in 0f..1f } -> "Your initials must touch the $seal itself."
        points.none { it[1] < -0.15f || it[1] > 1.15f } ->
            "Let your initials run off the $seal onto the $pack. If anyone opens it, the signature no longer lines up."
        else -> null
    }
}

@Composable
private fun BenchSurface(renderer: PackagingBenchRenderer) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var surface by remember { mutableStateOf<GLSurfaceView?>(null) }
    AndroidView(
        factory = { ctx ->
            GLSurfaceView(ctx).apply {
                setEGLContextClientVersion(3)
                setEGLConfigChooser(HdConfigChooser())
                // Above the (paused) scene view underneath, still below the bench's own controls.
                setZOrderMediaOverlay(true)
                setRenderer(renderer)
                renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                surface = this
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
    DisposableEffect(lifecycle, surface) {
        val s = surface
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_PAUSE -> s?.onPause()
                Lifecycle.Event.ON_RESUME -> s?.onResume()
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); s?.onPause() }
    }
}

/**
 * Every step by name: done ones ticked, the current one highlighted, the rest still to come. While
 * placing the item, "Choose" can be tapped to pick another container (nothing is sealed yet).
 */
@Composable
private fun StepBar(steps: List<BenchStage>, stage: BenchStage, onBackToChoose: (() -> Unit)?) {
    val current = steps.indexOf(stage).let { if (it < 0) steps.size else it }
    val colors = ForensimTheme.colors
    Surface(color = colors.hudScrim, contentColor = colors.onHud, shape = RoundedCornerShape(12.dp)) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            steps.forEachIndexed { i, s ->
                if (i > 0) Box(Modifier.width(10.dp).height(2.dp).background(if (i <= current) colors.success else Color.White.copy(alpha = 0.25f)))
                val done = i < current
                val now = i == current
                val tap = if (done && s == BenchStage.CHOOSE) onBackToChoose else null
                Row(
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .background(if (now) colors.hudAttention.copy(alpha = 0.22f) else Color.Transparent)
                        .then(if (tap != null) Modifier.clickable(onClick = tap) else Modifier)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .semantics { contentDescription = "Step ${i + 1} of ${steps.size}, ${stepName(s)}" + when { done -> ", done"; now -> ", current"; else -> "" } },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(18.dp).background(
                            when { done -> colors.success; now -> colors.hudAttention; else -> Color.White.copy(alpha = 0.18f) }, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (done) Icon(Icons.Outlined.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(12.dp))
                        else Text("${i + 1}", style = MaterialTheme.typography.labelSmall, color = if (now) Color.Black else colors.onHud)
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(stepName(s), style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (now) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (now || done) colors.onHud else colors.onHudMuted)
                }
            }
        }
    }
}

private fun stepName(s: BenchStage) = when (s) {
    BenchStage.CHOOSE -> "Choose"
    BenchStage.PLACE -> "Place"
    BenchStage.SEAL -> "Seal"
    BenchStage.TAPE -> "Tape"
    BenchStage.SIGN -> "Sign"
    BenchStage.LABEL -> "Label"
    BenchStage.DONE -> "Done"
}

/** The containers as a list on the left, so the turning 3D package stays in view on the right. */
@Composable
private fun ChoosePanel(
    containers: List<Tool>, selected: Int, recommended: Tool?, item: String, refusal: String?,
    onSelect: (Int) -> Unit, onUse: () -> Unit, modifier: Modifier,
) {
    val colors = ForensimTheme.colors
    Surface(color = colors.hudScrim, contentColor = colors.onHud, shape = RoundedCornerShape(16.dp), modifier = modifier) {
        Column(Modifier.padding(Spacing.sm)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Choose a container for the $item", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp))
                Text("Tap one to see it on the bench.", style = MaterialTheme.typography.labelSmall, color = colors.onHudMuted,
                    modifier = Modifier.padding(horizontal = 4.dp))
                containers.forEachIndexed { i, tool ->
                    val on = i == selected
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (on) colors.hudAttention.copy(alpha = 0.16f) else Color.Transparent)
                            .border(BorderStroke(if (on) 2.dp else 1.dp, if (on) colors.hudAttention else Color.White.copy(alpha = 0.22f)), RoundedCornerShape(12.dp))
                            .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(i) })
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tool.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            if (tool == recommended) Text("Recommended", style = MaterialTheme.typography.labelSmall, color = colors.success)
                        }
                        Text(containerFacts(tool), style = MaterialTheme.typography.labelSmall, color = colors.onHudMuted)
                    }
                }
                refusal?.let { Banner(it, Tone.ATTENTION) }
            }
            Spacer(Modifier.height(Spacing.sm))
            PrimaryButton("Use the ${containers[selected].label.lowercase()}", onClick = onUse, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Instruction(text: String, secondary: String? = null, progress: Float? = null, back: (() -> Unit)? = null) {
    Surface(color = ForensimTheme.colors.hudScrim, contentColor = ForensimTheme.colors.onHud, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            secondary?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = ForensimTheme.colors.onHudMuted, textAlign = TextAlign.Center) }
            progress?.let {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { it }, modifier = Modifier.width(220.dp), color = ForensimTheme.colors.hudAttention)
            }
            back?.let {
                Spacer(Modifier.height(4.dp))
                com.forensim.app.core.designsystem.TextButton(onClick = it) { Text("Choose another container") }
            }
        }
    }
}

@Composable
private fun SignPanel(container: Tool, problem: String?, hasInk: Boolean, onClear: () -> Unit, onDone: () -> Unit) {
    Surface(color = ForensimTheme.colors.hudScrim, contentColor = ForensimTheme.colors.onHud, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm), horizontalAlignment = Alignment.CenterHorizontally) {
            val seal = if (container == Tool.PLASTIC_BAG) "seal strip" else "tape"
            Text("Sign your initials across the $seal, running onto the ${if (container == Tool.EVIDENCE_BOX) "box" else "bag"}.",
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            problem?.let { Spacer(Modifier.height(6.dp)); Banner(it, Tone.ATTENTION) }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedButton(onClick = onClear, enabled = hasInk, modifier = Modifier.heightIn(min = Spacing.touchTarget)) { Text("Clear") }
                PrimaryButton("Done signing", onClick = onDone, enabled = hasInk)
            }
        }
    }
}

@Composable
private fun LabelCard(
    subject: PackagingSubject, caseLabel: String, container: Tool, signedAt: Instant?, attaching: Boolean,
    onAttach: () -> Unit, modifier: Modifier,
) {
    val fmt = remember { DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").withZone(ZoneId.systemDefault()) }
    val scroll = rememberScrollState()
    Surface(color = LABEL_PAPER, contentColor = Color(0xFF1B1B1F), shape = RoundedCornerShape(14.dp), shadowElevation = 6.dp, modifier = modifier) {
        Column {
            // Red header, like the printed strip on a real evidence label.
            Row(Modifier.fillMaxWidth().background(Color(0xFFB8211F)).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("EVIDENCE", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Color.White,
                    modifier = Modifier.weight(1f))
                subject.itemNumber?.let {
                    Text("Item $it", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Color(0xFFB8211F),
                        modifier = Modifier.background(Color.White, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp))
                }
            }
            // The details scroll; a fade at the bottom shows there is more.
            Box(Modifier.weight(1f, fill = false)) {
                Column(Modifier.verticalScroll(scroll).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LabelRow("Case", caseLabel)
                    LabelRow("Item", (subject.itemNumber?.let { "No. $it · " } ?: "Unmarked · ") + subject.type.displayName)
                    LabelRow("Contents", itemNoun(subject).replaceFirstChar { it.uppercase() })
                    LabelRow("Collected by", subject.investigator)
                    subject.collectedAt?.let { LabelRow("Collected", fmt.format(it)) }
                    LabelRow("Container", container.label)
                    LabelRow("Sealed by", "${subject.investigator}, signed across the seal")
                    signedAt?.let { LabelRow("Sealed", fmt.format(it), last = true) }
                }
                if (scroll.canScrollForward) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(36.dp)
                        .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(LABEL_PAPER.copy(alpha = 0f), LABEL_PAPER))))
                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Scroll for more details", tint = Color(0xFF6B6B73),
                        modifier = Modifier.align(Alignment.BottomCenter).size(20.dp))
                }
            }
            // Always in view: the check and the button.
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFD9D5C8)))
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Check the details match the item, then stick the label on.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF55555C))
                PrimaryButton(if (attaching) "Attaching…" else "Attach label", onClick = onAttach, enabled = !attaching, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun LabelRow(name: String, value: String, last: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(name.uppercase(), style = MaterialTheme.typography.labelSmall, color = Color(0xFF6B6B73))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        if (!last) Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(1.dp).background(Color(0xFFE2DED2)))
    }
}

/** A pulsing ring around the item on the tray. */
@Composable
private fun DragHint(p: BenchPoint) {
    val pulse = rememberInfiniteTransition(label = "drag").animateFloat(0f, 1f, infiniteRepeatable(tween(1200), RepeatMode.Restart), label = "pulse")
    val color = ForensimTheme.colors.hudAttention
    Canvas(Modifier.fillMaxSize()) {
        val r = p.r * (1f + 0.25f * pulse.value)
        drawCircle(color.copy(alpha = 0.9f * (1f - pulse.value)), r, Offset(p.x.toFloat(), p.y.toFloat()), style = Stroke(3.dp.toPx()))
        drawCircle(color, p.r.toFloat(), Offset(p.x.toFloat(), p.y.toFloat()), style = Stroke(2.dp.toPx()))
    }
}

/** A finger icon sliding down (fold / close) or across (seal strip). */
@Composable
private fun SwipeHint(vertical: Boolean, modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "swipe").animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "t")
    val distance = with(LocalDensity.current) { 90.dp.toPx() }
    val move = ((t.value - 0.5f) * distance).roundToInt()
    Icon(Icons.Outlined.TouchApp, contentDescription = null, tint = Color.White.copy(alpha = 1f - t.value * 0.6f),
        modifier = modifier.offset { if (vertical) IntOffset(0, move) else IntOffset(move, 0) }.size(44.dp))
}

/** The finger sliding along the seal, where the tape goes. */
@Composable
private fun SwipeAcross(r: BenchRect) {
    val t = rememberInfiniteTransition(label = "tape").animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "t")
    val half = with(LocalDensity.current) { 22.dp.toPx() }
    Icon(Icons.Outlined.TouchApp, contentDescription = null, tint = Color.White,
        modifier = Modifier.offset { IntOffset((r.left + r.width * t.value - half).roundToInt(), (r.bottom + 4).toFloat().roundToInt()) }.size(44.dp))
}

/** Where to sign: the seal band outlined, inside the dashed area that may be written on. */
@Composable
private fun SignZone(r: BenchRect) {
    val color = ForensimTheme.colors.hudAttention
    Canvas(Modifier.fillMaxSize()) {
        val h = r.height.toFloat()
        val dash = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))
        drawRoundRect(Color.White.copy(alpha = 0.7f), Offset(r.left - r.width * 0.05f, r.top - h * 1.6f),
            Size(r.width * 1.1f, h * 4.2f), CornerRadius(12f), style = Stroke(2.dp.toPx(), pathEffect = dash))
        drawRect(color, Offset(r.left.toFloat(), r.top.toFloat()), Size(r.width.toFloat(), h), style = Stroke(2.dp.toPx()))
    }
}

private val CHOOSE_PANEL_WIDTH = 300.dp
private val LABEL_CARD_WIDTH = 300.dp
private val LABEL_PAPER = Color(0xFFF7F5EE)
