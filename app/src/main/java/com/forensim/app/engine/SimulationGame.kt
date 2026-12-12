package com.forensim.app.engine

import com.forensim.app.core.model.SimEventDto
import com.forensim.app.engine.interaction.Tool
import com.forensim.app.engine.interaction.ToolKind
import com.forensim.app.engine.math.Aabb
import com.forensim.app.engine.math.Vec3
import com.forensim.app.engine.physics.CollisionWorld
import com.forensim.app.engine.physics.PlayerController
import com.forensim.app.engine.physics.applyDeadZone
import com.forensim.app.engine.scene.EvidenceType
import com.forensim.app.engine.scene.ObjectKind
import com.forensim.app.engine.scene.PlacedEvidence
import com.forensim.app.engine.scene.SceneGenerator
import com.forensim.app.engine.scene.SceneLayout
import com.forensim.app.engine.scene.collectTip
import com.forensim.app.engine.scene.packagingTip
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.acos

enum class SimMode(val key: String) {
    TUTORIAL("tutorial"), PRACTICE("practice"), ASSESSMENT("assessment");

    val coaching: Boolean get() = this != ASSESSMENT

    companion object {
        fun from(key: String) = entries.first { it.key == key }
    }
}

/** Biological evidence degrades in plastic: it must be dried and packaged in paper. */
private val BIOLOGICAL = setOf(EvidenceType.BLOODSTAIN, EvidenceType.HAIR_FIBER, EvidenceType.BLUNT_WEAPON)

/** Photo id prefix for overall photos of the scene (not of an item). */
const val SCENE_ID = "scene"
/** Longest note, recipient name or open-questions text kept in the log. */
private const val NOTE_MAX = 200
private const val OPEN_QUESTIONS_MAX = 600
/** Overall photos of the scene to take before the first marker goes down. */
const val SCENE_SHOTS_WANTED = 2
const val DEFAULT_LEAVE_NOTE = "Possible connection, relevance uncertain."

/**
 * The three required training parts, played in order in the training scene. Each part teaches
 * one stage of scene processing and has its own completion rule (see SimulationGame.trainingDone).
 */
enum class TrainingPart(val number: Int, val title: String, val summary: String) {
    BASICS(1, "Your first scene", "Step by step: sign in, gloves on, document, collect and package two items. Every step explains why."),
    PACKAGING(2, "Collecting and packaging", "Guided: blood, hair and glass. Learn which tool collects each one and whether it goes in a paper bag, plastic bag or evidence box."),
    SOLO(3, "On your own", "Process the whole scene without step-by-step help, then submit your report. Mistakes are still explained.");

    /** Parts 1-2 show every step with arrows and refuse a wrong tool or container; Part 3 does not. */
    val guided: Boolean get() = this != SOLO

    companion object {
        fun of(number: Int?) = entries.firstOrNull { it.number == number }
    }
}

/** Evidence state machine (plan section 5.4). */
enum class EvidenceState { UNSEEN, DISCOVERED, DOCUMENTED, COLLECTED, PACKAGED, SUBMITTED }

class EvidenceRecord(val placed: PlacedEvidence) {
    var state = EvidenceState.UNSEEN
    var markerNumber: Int? = null
    var photographed = false
    var scalePhotographed = false
    var collectTool: Tool? = null
    var packageTool: Tool? = null
    var contaminated = false
    var collectedAt: Instant? = null
    var packagedAt: Instant? = null
    /** Documented and deliberately left where it was found, with the investigator's note. */
    var leftInPlace = false
    var leftNote: String? = null
    /** Collected with gloves that had already handled another item. */
    var glovesReused = false
    /** Evidence handoff: who received the sealed package, when, and the seal condition recorded. */
    var handedTo: String? = null
    var handedAt: Instant? = null
    var sealRecorded: String? = null

    val documented get() = markerNumber != null && photographed && scalePhotographed
    val inScene get() = collectTool == null
    val handedOver get() = handedTo != null
}

/** Seal condition of a package as it really is, and what checking it shows. */
data class SealCheck(val condition: String, val description: String) {
    val intact: Boolean get() = condition == SEAL_INTACT

    companion object {
        const val SEAL_INTACT = "intact"
        const val SEAL_DAMAGED = "damaged"
    }
}

/** How a cited item relates to the conclusion, in the case report. */
enum class Relation(val key: String, val label: String) {
    // Wire keys stay the same; labels use forensic reporting terms.
    SUPPORTS("supports", "Supports"),
    CONTRADICTS("contradicts", "Contradicts"),
    UNCERTAIN("uncertain", "Inconclusive");

    companion object {
        fun from(key: String?) = entries.firstOrNull { it.key == key }
    }
}

/**
 * The investigation in three stages. Progress follows the stages, never the number of items, so it
 * gives no clue about which items matter.
 */
enum class CaseStage(val number: Int, val label: String) {
    DOCUMENT_SCENE(1, "Document scene"),
    PROCESS_EVIDENCE(2, "Process evidence"),
    SUBMIT_REPORT(3, "Submit report");

    companion object { const val COUNT = 3 }
}

/** A collected item on the packaging bench: what it is, how it was collected, and for the label. */
data class PackagingSubject(
    val evidenceId: String,
    val type: com.forensim.app.engine.scene.EvidenceType,
    val itemNumber: Int?,
    /** Swab, lift card or cast instead of the item itself, depending on how it was collected. */
    val collectTool: Tool?,
    val investigator: String,
    val collectedAt: Instant?,
)

data class CustodyEntry(
    val evidenceId: String,
    val itemNumber: Int?,
    val description: String,
    val location: String,
    val collectedBy: String,
    val collectedAt: Instant,
    val collectionMethod: String,
    val packaging: String?,
    val sealedAt: Instant?,
    val contaminated: Boolean,
    val handedTo: String? = null,
    val handedAt: Instant? = null,
    val sealRecorded: String? = null,
    val glovesReused: Boolean = false,
)

/**
 * One item the investigator worked on (marked, photographed or collected), for the case report.
 * Items never touched are left out, so the report doesn't reveal what was missed.
 */
data class ReportItem(
    val evidenceId: String,
    val itemNumber: Int?,
    val description: String,
    val location: String,
    val marked: Boolean,
    val photographed: Boolean,
    val scalePhotographed: Boolean,
    /** Collection technique ("Swab the stain"), null while the item is still in the scene. */
    val collectionMethod: String?,
    val collectedAt: Instant?,
    val packaging: String?,
    val sealedAt: Instant?,
    val contaminated: Boolean,
    /** Documented and left where it was found, with the investigator's note. */
    val leftInPlace: Boolean = false,
    val note: String? = null,
    val handedTo: String? = null,
    val glovesReused: Boolean = false,
) {
    val collected: Boolean get() = collectionMethod != null
    val documented: Boolean get() = marked && photographed && scalePhotographed
    /** "Item 3 (Bloodstain)" or just "Bloodstain" when it has no marker. */
    val name: String get() = itemNumber?.let { "Item $it ($description)" } ?: description
}

private const val HUD_INTERVAL_S = 0.1f

enum class CoachTone { INFO, SUCCESS, WARNING }

data class CoachMessage(val id: Long, val text: String, val tone: CoachTone)

/**
 * Training guide: what the on-screen arrow points at for the current step. Only set in training
 * (and the classic tutorial); null once the last part's goal is met, so the guide disappears.
 */
sealed interface GuideTarget {
    /** A spot in the room to walk to and aim at. */
    data class World(val point: Vec3) : GuideTarget
    data object Interact : GuideTarget
    data object Gloves : GuideTarget
    data class ToolChip(val tool: Tool) : GuideTarget
    /** Open the inventory and seal [evidenceId] in [tool]. */
    data class Package(val evidenceId: String, val tool: Tool) : GuideTarget
    /** Photograph the whole scene (the scene-photo button, camera selected). */
    data object SceneShot : GuideTarget
    /** Change gloves before touching the next item. */
    data object ChangeGloves : GuideTarget
    /** Open the inventory and hand the sealed evidence over. */
    data object Handoff : GuideTarget
    /** Open the menu and finish with the case report. */
    data object Report : GuideTarget
    data object FinishPart : GuideTarget
}

data class FocusInfo(val label: String, val detail: String, val evidenceId: String?, val isSceneLog: Boolean)

data class HudState(
    val focus: FocusInfo? = null,
    val interactLabel: String? = null,
    val selectedTool: Tool = Tool.MARKER,
    val glovesOn: Boolean = false,
    val logSigned: Boolean = false,
    val found: Int = 0,
    val packaged: Int = 0,
    /** Hidden (null) during assessments so the count is not a hint. */
    val total: Int? = null,
    val coach: CoachMessage? = null,
    val tutorialStep: String? = null,
    val guide: GuideTarget? = null,
    /** Training only: true once this part's goal is met (the screen then offers "Finish part"). */
    val trainingComplete: Boolean = false,
    val inventory: List<CustodyEntry> = emptyList(),
    val awaitingPackaging: List<String> = emptyList(),
    val reportSubmitted: Boolean = false,
    /** Training: every item is collected and packaged. */
    val allPackaged: Boolean = false,
    /** Where the investigation is (Document scene, Process evidence, Submit report). */
    val stage: CaseStage = CaseStage.DOCUMENT_SCENE,
    /** Overall photos of the scene taken so far. */
    val sceneShots: Int = 0,
    /** The item the gloves on now have already collected ("Item 2"), or null for a fresh pair. */
    val glovesUsedOn: String? = null,
    /** Sealed packages not yet handed over. */
    val awaitingHandoff: List<String> = emptyList(),
    /** Something was handed over and nothing is waiting to be packaged or handed over: the HUD offers the report. */
    val readyToReport: Boolean = false,
    /** The focused item can be documented and left in place (it is in the scene, not yet left). */
    val canLeaveFocused: Boolean = false,
    /** Compass heading (8-wise) plus the wall the exit door is on, for orientation. */
    val heading: String = "N",
    val doorWall: String = "S",
    /** Set while the camera viewfinder is open. */
    val photo: PhotoHud? = null,
    /** The last shutter press (for the flash, sound and photo preview). */
    val lastShot: ShotResult? = null,
)

/**
 * The open viewfinder. [framing] is live framing advice, only outside graded cases (a real
 * camera doesn't tell you; the shot is still checked when the shutter is pressed).
 */
data class PhotoHud(val label: String, val kind: ShotKind, val markerNumber: Int?, val framing: Framing?)

/**
 * One press of the shutter. [recorded]: the shot showed the item and went into the photo log
 * as photo [photoNumber]; otherwise [note] says why it doesn't count.
 */
data class ShotResult(
    val id: Long, val evidenceId: String, val kind: ShotKind, val label: String,
    val recorded: Boolean, val quality: String, val note: String?, val photoNumber: Int,
)

data class MarkerPlacement(val number: Int, val bounds: Aabb)

/** Immutable view for the renderer, rebuilt only when the scene changes. */
data class RenderSnapshot(
    val evidence: List<Pair<PlacedEvidence, Boolean>>,
    val markers: List<MarkerPlacement>,
    val focusedId: String?,
    /** The photo scale lying beside an item while its close-up is being taken. */
    val scale: List<PhotoScale.Part> = emptyList(),
)

sealed interface GameAction {
    data object Interact : GameAction
    data class SelectTool(val tool: Tool) : GameAction
    data object ToggleGloves : GameAction
    /** Gloves off into the waste bag and a fresh pair on (between items). */
    data object ChangeGloves : GameAction
    /** Open the viewfinder for an overall photo of the scene (no item targeted). */
    data object PhotographScene : GameAction
    /** Document the item where it lies, note why, and leave it in place. */
    data class LeaveInPlace(val evidenceId: String, val note: String) : GameAction
    /** Hand the sealed packages over: who received them and the seal condition recorded for each. */
    data class Handoff(val recipient: String, val seals: Map<String, String>) : GameAction
    data class Package(val evidenceId: String, val tool: Tool) : GameAction
    data object Recenter : GameAction
    data object SubmitReport : GameAction
    /**
     * Case report conclusion: what happened ([caseType], or [INSUFFICIENT]), how each cited item
     * relates to it, and what still needs confirmation.
     */
    data class Conclude(val caseType: String, val reasoning: Map<String, Relation>, val openQuestions: String = "") : GameAction {
        companion object { const val INSUFFICIENT = "insufficient" }
    }
    /** Shutter pressed in the viewfinder; [image] is the captured frame (JPEG), if any. */
    class TakePhoto(val image: ByteArray?) : GameAction
    /** Viewfinder closed without a usable photo. */
    data object CancelPhoto : GameAction
}

/** Thread-safe input written by the UI thread, read by the game loop. */
class InputState {
    @Volatile var moveX = 0f
    @Volatile var moveY = 0f
    private val lookLock = Any()
    private var lookX = 0f
    private var lookY = 0f

    fun addLook(dxRadians: Float, dyRadians: Float) = synchronized(lookLock) { lookX += dxRadians; lookY += dyRadians }
    fun drainLook(): Pair<Float, Float> = synchronized(lookLock) { val r = lookX to lookY; lookX = 0f; lookY = 0f; r }

    /** Viewfinder zoom (1x..8x), set by the UI. */
    @Volatile var photoZoom = 1f
    /** Set by the renderer: the view's width / height and the unzoomed horizontal field of view. */
    @Volatile var viewAspect = 16f / 9f
    @Volatile var horizontalFov = 90f
}

/**
 * The playable investigation (plan section 5): player movement with collision, center-reticle
 * targeting, tools, evidence states, chain of custody, practice coaching and an event log for
 * server-side scoring. Not thread-safe except via [input], [post] and the published flows;
 * [step] must be called from a single game-loop thread.
 */
class SimulationGame(
    val layout: SceneLayout,
    val mode: SimMode,
    private val investigatorName: String,
    /** Set when this run is one of the required training parts. */
    val trainingPart: TrainingPart? = null,
    /** Step-by-step hints and guide arrows outside the tutorial (the built-in practice case). */
    val guided: Boolean = false,
    private val clock: () -> Instant = { Instant.now() },
) {
    val input = InputState()
    private val actions = ConcurrentLinkedQueue<GameAction>()

    private val room = layout.template.room
    private val world = CollisionWorld(layout.objects.filter { it.solid }.map { it.bounds }, 0f, 0f, room.width, room.depth)
    val player = PlayerController(layout.start.x, layout.start.z, layout.start.yaw, world)

    private val records = layout.evidence.associate { it.id to EvidenceRecord(it) }
    private val occluders = layout.objects.filter { it.occludes && it.kind != ObjectKind.SCENE_LOG }.map { it.bounds }
    private val events = mutableListOf<SimEventDto>()
    private var seq = 0
    private var nextMarker = 1
    private var tool = Tool.MARKER
    private var gloves = false
    /** The item the gloves on now already collected (a used pair), or null for a fresh pair. */
    private var gloveUsedBy: String? = null
    /** Overall photos of the scene taken so far. */
    private var sceneShots = 0
    private var logSigned = false
    private var submitted = false
    private var focus: Target? = null
    /** The open viewfinder, or null. */
    private var photo: PhotoSubject? = null
    private var lastShot: ShotResult? = null
    private var shotSeq = 0L
    private var photoCount = 0
    /** Captured photos for this run (not saved with the case), keyed by evidence id and shot kind. */
    private val photos = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    /** True while the viewfinder is open (read by the renderer to zoom the view). */
    @Volatile var photoActive = false; private set

    /** The photo taken of an item this run (overall or close-up), as JPEG bytes. */
    fun photoOf(evidenceId: String, kind: ShotKind): ByteArray? = photos["$evidenceId/${kind.name}"]
    private var coach: CoachMessage? = null
    private var coachSeq = 0L
    private var sceneVersion = 0
    private var publishedSceneVersion = -1
    private var publishedFocus: String? = "init"
    /** HUD is rebuilt on any game change, otherwise ~10x a second (for the compass heading). */
    private var hudDirty = true
    private var sinceHud = 0f

    private val _hud = MutableStateFlow(HudState(total = countedTotal()))
    val hud: StateFlow<HudState> = _hud.asStateFlow()

    @Volatile var renderSnapshot: RenderSnapshot = buildRenderSnapshot(); private set

    init {
        // The investigation starts once first responders have made the scene safe and taped it off.
        // Graded runs give no coaching at all: the briefing says it instead.
        if (trainingPart == null && mode.coaching) {
            say("First responders have secured the scene and taped it off. Sign the entry log at the door, then photograph the scene as you find it.",
                CoachTone.INFO)
        }
    }

    /**
     * Item totals are shown only in training, where every item is meant to be processed. In cases,
     * a total would turn the scene into a checklist and hint at what matters.
     */
    private fun countedTotal(): Int? = if (trainingPart != null || mode == SimMode.TUTORIAL) records.size else null

    /** Items a guided run walks through: distractors are never pointed out. */
    private fun guidedItems() = records.values.filter { !it.placed.type.redHerring && !it.leftInPlace }.sortedBy { it.placed.id }

    private sealed interface Target {
        data class Evidence(val record: EvidenceRecord) : Target
        data object SceneLog : Target
        data object Victim : Target
    }

    fun post(action: GameAction) {
        actions.add(action)
    }

    /** Advance one frame. */
    fun step(dt: Float) {
        val clampedDt = dt.coerceIn(0f, 0.1f)
        while (true) {
            val a = actions.poll() ?: break
            handle(a)
            hudDirty = true
        }
        sinceHud += clampedDt
        // Standing still while looking through the camera: aiming and zoom only.
        val (mx, my) = if (photo != null) 0f to 0f else applyDeadZone(input.moveX, input.moveY)
        val (lx, ly) = input.drainLook()
        player.update(clampedDt, mx, my, lx, ly)
        updateFocus()
        publish()
    }

    // ------------------------------------------------------------------ targeting

    private fun updateFocus() {
        val eye = player.eye
        val dir = player.forward
        val blockT = occluders.mapNotNull { it.raycast(eye, dir) }.minOrNull() ?: Float.MAX_VALUE

        var best: Target? = null
        var bestT = Float.MAX_VALUE
        fun reachable(t: Float) = t < bestT && t <= SceneGenerator.INTERACT_RANGE && t <= blockT + 0.05f
        // 1) What the reticle is exactly on: the item's real shape, or the scene log.
        for (r in records.values) {
            if (!r.inScene) continue
            val t = r.placed.bounds.raycast(eye, dir) ?: continue
            if (reachable(t)) { best = Target.Evidence(r); bestT = t }
        }
        layout.sceneLog.raycast(eye, dir)?.let { t -> if (reachable(t)) { best = Target.SceneLog; bestT = t } }
        // 2) Only if nothing is exactly under it: the slightly enlarged box that makes tiny items tappable.
        if (best == null) for (r in records.values) {
            if (!r.inScene) continue
            val t = pickBox(r.placed.bounds).raycast(eye, dir) ?: continue
            if (reachable(t)) { best = Target.Evidence(r); bestT = t }
        }
        // The victim's body, when nothing smaller is in the way.
        if (best == null) layout.victim?.let { v ->
            v.bounds.raycast(eye, dir)?.let { t -> if (reachable(t)) { best = Target.Victim; bestT = t } }
        }
        // 3) Aim assist for small items on a phone screen: the item closest to the reticle within
        // ~4 degrees with line of sight (tight, so focus lands on what you are actually pointing at).
        if (best == null) {
            var bestAngle = Math.toRadians(4.0).toFloat()
            for (r in records.values) {
                if (!r.inScene) continue
                val to = r.placed.bounds.center - eye
                val dist = to.length()
                if (dist > SceneGenerator.INTERACT_RANGE) continue
                val angle = acos(to.normalized().dot(dir).coerceIn(-1f, 1f))
                if (angle < bestAngle) {
                    val los = occluders.mapNotNull { it.raycast(eye, to.normalized()) }.minOrNull() ?: Float.MAX_VALUE
                    if (los >= dist - 0.08f) { best = Target.Evidence(r); bestAngle = angle }
                }
            }
        }
        focus = best
        (best as? Target.Evidence)?.record?.let { r ->
            if (r.state == EvidenceState.UNSEEN) {
                r.state = EvidenceState.DISCOVERED
                record("discover", r.placed.id, null)
                sceneVersion++
                if (mode == SimMode.TUTORIAL) say("You found evidence: ${r.placed.type.displayName}. Document it before touching it.", CoachTone.INFO)
            }
        }
    }

    private fun pickBox(b: Aabb): Aabb {
        // Ensure tiny items have a usable pick volume.
        val s = b.size
        val padX = maxOf(0f, (0.16f - s.x) / 2) + 0.03f
        val padY = maxOf(0f, (0.08f - s.y) / 2) + 0.03f
        val padZ = maxOf(0f, (0.16f - s.z) / 2) + 0.03f
        return Aabb(Vec3(b.min.x - padX, b.min.y - padY, b.min.z - padZ), Vec3(b.max.x + padX, b.max.y + padY, b.max.z + padZ))
    }

    // ------------------------------------------------------------------ actions

    private fun handle(a: GameAction) {
        if (submitted && a !is GameAction.SelectTool) return
        when (a) {
            is GameAction.SelectTool -> tool = a.tool
            GameAction.ToggleGloves -> {
                gloves = !gloves
                gloveUsedBy = null
                record(if (gloves) "don_gloves" else "remove_gloves", null, null)
                if (mode.coaching) say(if (gloves) "Gloves on." else "Gloves removed.", CoachTone.INFO)
            }
            GameAction.ChangeGloves -> changeGloves()
            GameAction.PhotographScene -> if (photo == null) openScenePhoto()
            is GameAction.LeaveInPlace -> leaveInPlace(a.evidenceId, a.note)
            is GameAction.Handoff -> handoff(a.recipient, a.seals)
            GameAction.Recenter -> player.recenterPitch()
            GameAction.Interact -> if (photo == null) interact()
            is GameAction.TakePhoto -> takePhoto(a.image)
            GameAction.CancelPhoto -> closePhoto()
            is GameAction.Package -> packageItem(a.evidenceId, a.tool)
            is GameAction.Conclude -> conclude(a.caseType, a.reasoning, a.openQuestions)
            GameAction.SubmitReport -> {
                submitted = true
                record("submit_report", null, null)
                records.values.filter { it.state == EvidenceState.PACKAGED }.forEach { it.state = EvidenceState.SUBMITTED }
                sceneVersion++
            }
        }
    }

    private fun interact() {
        // With the camera and no item under the reticle, the shot is an overall photo of the scene.
        if (tool == Tool.CAMERA && (focus == null || focus == Target.Victim)) return openScenePhoto()
        when (val target = focus) {
            null -> if (mode.coaching) say("Aim the centre reticle at an object within reach.", CoachTone.INFO)
            Target.SceneLog -> {
                if (logSigned) {
                    say("You have already signed the scene entry log.", CoachTone.INFO)
                } else {
                    logSigned = true
                    record("sign_log", null, null)
                    if (mode.coaching) say("Entry recorded in the scene log.", CoachTone.SUCCESS)
                }
            }
            is Target.Evidence -> useToolOn(target.record)
            Target.Victim -> say("Leave the body exactly as it lies for the medical examiner. Document and collect the evidence around it.", CoachTone.INFO)
        }
    }

    private fun useToolOn(r: EvidenceRecord) {
        val type = r.placed.type
        if (tool.kind != ToolKind.PACKAGE && mode.coaching && !logSigned) {
            say("Sign the scene entry log at the door before handling evidence.", CoachTone.WARNING)
        }
        when (tool) {
            Tool.MARKER -> {
                if (r.markerNumber != null) return say("This item already has marker ${r.markerNumber}.", CoachTone.INFO)
                r.markerNumber = nextMarker++
                record("marker", r.placed.id, null)
                if (mode.coaching) say("Marker ${r.markerNumber} placed beside the ${type.displayName.lowercase()}.", CoachTone.SUCCESS)
            }
            Tool.CAMERA -> {
                if (mode.coaching && r.markerNumber == null) {
                    say("Tip: place a numbered marker first so the item is identified in every image.", CoachTone.WARNING)
                }
                openPhoto(r, ShotKind.OVERALL)
            }
            Tool.SCALE -> {
                if (mode.coaching && !r.photographed) say("Take the photograph without a scale first, so the original condition is shown.", CoachTone.WARNING)
                else if (mode.coaching) say("Scale placed beside the item.", CoachTone.INFO)
                openPhoto(r, ShotKind.SCALE)
            }
            Tool.HAND, Tool.PRINT_KIT, Tool.SWAB_KIT, Tool.FORCEPS, Tool.CASTING_KIT -> collect(r)
            Tool.PAPER_BAG, Tool.PLASTIC_BAG, Tool.EVIDENCE_BOX -> say("Collect the item first, then package it from your inventory.", CoachTone.INFO)
        }
        if (r.documented && r.state == EvidenceState.DISCOVERED) r.state = EvidenceState.DOCUMENTED
        sceneVersion++
    }

    // ------------------------------------------------------------------ photography

    private fun openPhoto(r: EvidenceRecord, kind: ShotKind) {
        val b = r.placed.bounds
        val marker = r.markerNumber?.let { markerBox(b) }
        photo = PhotoSubject(
            evidenceId = r.placed.id,
            kind = kind,
            label = r.markerNumber?.let { "Item $it · ${r.placed.type.displayName}" } ?: r.placed.type.displayName,
            item = b,
            companion = if (kind == ShotKind.SCALE) PhotoScale.bounds(b) else marker,
            markerNumber = r.markerNumber,
        )
        photoActive = true
        input.photoZoom = 1f
    }

    /** The viewfinder for an overall photo of the room: no item, any direction, a wide lens. */
    private fun openScenePhoto() {
        val room = Aabb(Vec3(0f, 0f, 0f), Vec3(layout.template.room.width, layout.template.room.height, layout.template.room.depth))
        photo = PhotoSubject(SCENE_ID, ShotKind.SCENE, "Scene overview", room, companion = null, markerNumber = null)
        photoActive = true
        input.photoZoom = 1f
    }

    private fun changeGloves() {
        if (!gloves) {
            gloves = true
            gloveUsedBy = null
            record("don_gloves", null, null)
            if (mode.coaching) say("Gloves on.", CoachTone.INFO)
            return
        }
        gloveUsedBy = null
        record("change_gloves", null, null)
        if (mode.coaching) say("Used gloves off into the waste bag, fresh pair on.", CoachTone.SUCCESS)
    }

    private fun leaveInPlace(id: String, note: String) {
        val r = records[id] ?: return
        if (!r.inScene || r.state == EvidenceState.UNSEEN) return
        val text = note.trim().take(NOTE_MAX).ifEmpty { DEFAULT_LEAVE_NOTE }
        r.leftInPlace = true
        r.leftNote = text
        record("leave_in_place", id, null, mapOf("note" to JsonPrimitive(text), "location" to JsonPrimitive(r.placed.locationLabel)))
        if (mode.coaching) {
            say("Noted where it lies (${r.placed.locationLabel}) and left in place." +
                if (!r.photographed) " Photograph it too, so the record shows what you saw." else "", CoachTone.INFO)
        }
        sceneVersion++
    }

    /** The real state of a package's seal: a blade or point needing a rigid box cuts through a bag. */
    fun sealCheck(id: String): SealCheck? {
        val r = records[id]?.takeIf { it.packageTool != null } ?: return null
        val type = r.placed.type
        val rigidOnly = type.recommendedPackaging == setOf(Tool.EVIDENCE_BOX)
        return if (rigidOnly && r.packageTool != Tool.EVIDENCE_BOX) {
            SealCheck(SealCheck.SEAL_DAMAGED, "The ${type.displayName.lowercase()} has pierced the ${r.packageTool!!.label.lowercase()}; the seal is broken.")
        } else {
            SealCheck(SealCheck.SEAL_INTACT, "Evidence tape unbroken, your signature across the seal.")
        }
    }

    private fun handoff(recipient: String, seals: Map<String, String>) {
        val name = recipient.trim().take(NOTE_MAX)
        if (records.values.any { it.state == EvidenceState.COLLECTED }) {
            return say("Package and seal every collected item before handing evidence over.", CoachTone.WARNING)
        }
        val due = records.values.filter { it.packageTool != null && !it.handedOver }
        if (due.isEmpty()) return
        val at = clock()
        for (r in due.sortedBy { it.markerNumber ?: Int.MAX_VALUE }) {
            val seal = seals[r.placed.id]?.takeIf { it == SealCheck.SEAL_INTACT || it == SealCheck.SEAL_DAMAGED } ?: SealCheck.SEAL_INTACT
            r.handedTo = name
            r.handedAt = at
            r.sealRecorded = seal
            record("handoff", r.placed.id, null, mapOf(
                "recipient" to JsonPrimitive(name), "seal" to JsonPrimitive(seal), "received_at" to JsonPrimitive(at.toString())))
        }
        if (mode.coaching) say("Handed over to ${name.ifEmpty { "the custodian" }} and entered in the chain of custody.", CoachTone.SUCCESS)
        sceneVersion++
    }

    private fun closePhoto() {
        if (photo?.kind == ShotKind.SCALE) sceneVersion++ // the scale is picked up again
        photo = null
        photoActive = false
        input.photoZoom = 1f
    }

    /** How the current view frames the open subject (zoomed field of view, live). */
    private fun currentFraming(s: PhotoSubject): Framing {
        if (s.kind == ShotKind.SCENE) return PhotoFraming.evaluateScene(input.photoZoom)
        val fov = input.horizontalFov / input.photoZoom.coerceIn(PhotoFraming.MIN_ZOOM, PhotoFraming.MAX_ZOOM)
        return PhotoFraming.evaluate(player.eye, player.yaw, player.pitch, fov, input.viewAspect, s)
    }

    private fun takePhoto(image: ByteArray?) {
        val s = photo ?: return
        if (s.kind == ShotKind.SCENE) return takeScenePhoto(s, image)
        val r = records[s.evidenceId] ?: return closePhoto()
        val framing = currentFraming(s)
        val blocking = framing.issues.firstOrNull { it.blocking }
        if (blocking != null) {
            // Doesn't count; the viewfinder stays open for another try.
            lastShot = ShotResult(++shotSeq, s.evidenceId, s.kind, s.label, false, framing.quality,
                "This photo can't be used. ${blocking.hint}", 0)
            say("This photo can't be used. ${blocking.hint}", CoachTone.WARNING)
            return
        }
        photoCount++
        image?.let { photos["${s.evidenceId}/${s.kind.name}"] = it }
        val extra = mapOf(
            "quality" to JsonPrimitive(framing.quality),
            "zoom" to JsonPrimitive((input.photoZoom * 10).toInt() / 10f),
            "fill" to JsonPrimitive((framing.fill * 100).toInt() / 100f),
            "photo" to JsonPrimitive(photoCount),
        )
        if (s.kind == ShotKind.OVERALL) {
            r.photographed = true
            record("photograph", r.placed.id, null, extra)
        } else {
            r.scalePhotographed = true
            record("photograph_scale", r.placed.id, null, extra)
        }
        val advice = framing.issues.firstOrNull()?.hint
        lastShot = ShotResult(++shotSeq, s.evidenceId, s.kind, s.label, true, framing.quality,
            if (mode.coaching && advice != null) "Usable. Next time: ${advice.replaceFirstChar { it.lowercase() }}" else null, photoCount)
        if (mode.coaching) {
            val what = if (s.kind == ShotKind.OVERALL) "Photo $photoCount recorded in the photo log." else "Close-up with scale recorded as photo $photoCount."
            say(if (framing.good) "$what Well framed." else what, CoachTone.SUCCESS)
        }
        if (r.documented && r.state == EvidenceState.DISCOVERED) r.state = EvidenceState.DOCUMENTED
        closePhoto()
        sceneVersion++
    }

    private fun takeScenePhoto(s: PhotoSubject, image: ByteArray?) {
        val framing = currentFraming(s)
        val blocking = framing.issues.firstOrNull { it.blocking }
        if (blocking != null) {
            lastShot = ShotResult(++shotSeq, SCENE_ID, s.kind, s.label, false, framing.quality, "This photo can't be used. ${blocking.hint}", 0)
            say("This photo can't be used. ${blocking.hint}", CoachTone.WARNING)
            return
        }
        photoCount++
        sceneShots++
        val id = "$SCENE_ID:$sceneShots"
        image?.let { photos["$id/${ShotKind.SCENE.name}"] = it }
        val markersPlaced = nextMarker - 1
        record("photograph_scene", null, null, mapOf(
            "photo" to JsonPrimitive(photoCount),
            "zoom" to JsonPrimitive((input.photoZoom * 10).toInt() / 10f),
            "heading" to JsonPrimitive(compass(player.yaw)),
            "markers" to JsonPrimitive(markersPlaced),
        ))
        lastShot = ShotResult(++shotSeq, id, s.kind, "Scene overview $sceneShots", true, framing.quality, null, photoCount)
        if (mode.coaching) {
            say(when {
                markersPlaced > 0 -> "Photo $photoCount recorded. Markers are already in it, so it no longer shows the scene as found: take overviews before marking."
                sceneShots == 1 -> "Scene photo recorded as photo $photoCount. Take another from a different side before marking anything."
                else -> "Scene photo recorded as photo $photoCount."
            }, if (markersPlaced > 0) CoachTone.WARNING else CoachTone.SUCCESS)
        }
        closePhoto()
        sceneVersion++
    }

    private fun collect(r: EvidenceRecord) {
        val type = r.placed.type
        // The gloves already touched a different item: whatever is on them can transfer.
        val usedOn = gloveUsedBy?.takeIf { gloves && it != r.placed.id }?.let { records[it] }
        // Guided training parts don't let a mistake through: they explain it and wait for the fix.
        if (trainingPart?.guided == true) {
            val problem = when {
                r.state != EvidenceState.DOCUMENTED && r.state != EvidenceState.DISCOVERED -> return
                !gloves -> "Put on gloves before you touch any evidence."
                usedOn != null -> "Change gloves first: this pair touched ${nameOf(usedOn)}, and traces could transfer to this item."
                !r.documented -> "Not yet: document it first (marker, photograph, then photograph with scale). Once moved, its original position is lost."
                tool != type.recommendedCollect -> "Wrong tool for a ${type.displayName.lowercase()}. Use the ${type.recommendedCollect.label}: ${type.collectTip}"
                else -> null
            }
            if (problem != null) return say(problem, CoachTone.WARNING)
        }
        if (mode.coaching && !r.documented) {
            say("Document before collecting: marker, photograph, then photograph with scale.", CoachTone.WARNING)
        }
        r.collectTool = tool
        r.collectedAt = clock()
        r.contaminated = !gloves || usedOn != null
        r.glovesReused = gloves && usedOn != null
        r.state = EvidenceState.COLLECTED
        r.leftInPlace = false
        if (gloves) gloveUsedBy = r.placed.id
        record("collect", r.placed.id, tool.key)
        if (mode.coaching) {
            when {
                !gloves -> say("Collected without gloves: the ${type.displayName.lowercase()} may now be contaminated.", CoachTone.WARNING)
                usedOn != null -> say("These gloves had already handled ${nameOf(usedOn)}: traces may have transferred. Change gloves between items.", CoachTone.WARNING)
                tool != type.recommendedCollect -> say("That technique isn't suited to a ${type.displayName.lowercase()}. Recommended: ${type.recommendedCollect.actionLabel.lowercase()}.", CoachTone.WARNING)
                r.documented -> say("Collected. Now open your inventory and package it.", CoachTone.SUCCESS)
            }
        }
    }

    /** What the packaging bench needs about collected item [id], or null when it isn't waiting to be packaged. */
    fun packagingSubject(id: String): PackagingSubject? {
        val r = records[id]?.takeIf { it.state == EvidenceState.COLLECTED } ?: return null
        return PackagingSubject(id, r.placed.type, r.markerNumber, r.collectTool, investigatorName, r.collectedAt)
    }

    /**
     * Guided training refuses a wrong container (as [GameAction.Package] does): the reason to show
     * on the bench, or null when [packaging] may be used. Other modes allow any container and score it.
     */
    fun packagingRefusal(id: String, packaging: Tool): String? {
        val type = records[id]?.placed?.type ?: return null
        if (packaging in type.recommendedPackaging || trainingPart?.guided != true) return null
        return wrongPackaging(type, packaging) + " " + type.packagingTip
    }

    private fun packageItem(id: String, packaging: Tool) {
        val r = records[id] ?: return
        if (r.state != EvidenceState.COLLECTED) return
        val wrong = packaging !in r.placed.type.recommendedPackaging
        if (wrong && trainingPart?.guided == true) return say(wrongPackaging(r.placed.type, packaging) + " " + r.placed.type.packagingTip, CoachTone.WARNING)
        r.packageTool = packaging
        r.packagedAt = clock()
        r.state = EvidenceState.PACKAGED
        record("package", id, packaging.key)
        if (mode.coaching) {
            if (wrong) {
                say(wrongPackaging(r.placed.type, packaging), CoachTone.WARNING)
            } else if (trainingPart != null || mode == SimMode.TUTORIAL) {
                say("Packaged in a ${packaging.label.lowercase()}, sealed with evidence tape and signed across the seal. " +
                    "Label: case number, item ${r.markerNumber ?: "?"}, date, time and your name. Entered in the chain of custody.", CoachTone.SUCCESS)
            } else {
                say("Sealed, labelled and entered in the chain of custody.", CoachTone.SUCCESS)
            }
        }
        sceneVersion++
    }

    private fun wrongPackaging(type: EvidenceType, packaging: Tool): String {
        val use = type.recommendedPackaging.joinToString(" or ") { it.label.lowercase() }
        return "${type.displayName} should not go in a ${packaging.label.lowercase()}. " + when {
            packaging == Tool.PLASTIC_BAG && type in BIOLOGICAL -> "Plastic traps moisture and degrades biological material. Use $use."
            Tool.EVIDENCE_BOX in type.recommendedPackaging -> "Sharp or fragile items need a rigid container: $use."
            else -> "Use $use."
        }
    }

    private fun conclude(caseType: String, reasoning: Map<String, Relation>, openQuestions: String) {
        val known = reasoning.filterKeys { it in records }.toSortedMap()
        record("conclude", null, null, mapOf(
            "case_type" to JsonPrimitive(caseType.take(40)),
            "reasoning" to kotlinx.serialization.json.JsonArray(known.map { (id, rel) ->
                JsonObject(mapOf("evidence_id" to JsonPrimitive(id), "relation" to JsonPrimitive(rel.key)))
            }),
            // Older servers read only this list of supporting items.
            "evidence" to kotlinx.serialization.json.JsonArray(known.filterValues { it == Relation.SUPPORTS }.keys.map { JsonPrimitive(it) }),
            "open_questions" to JsonPrimitive(openQuestions.trim().take(OPEN_QUESTIONS_MAX)),
        ))
        hudDirty = true
    }

    private fun nameOf(r: EvidenceRecord): String =
        r.markerNumber?.let { "item $it (${r.placed.type.displayName.lowercase()})" } ?: r.placed.type.displayName.lowercase()

    // ------------------------------------------------------------------ recording

    private fun record(action: String, evidenceId: String?, toolKey: String?, extra: Map<String, kotlinx.serialization.json.JsonElement> = emptyMap()) {
        seq += 1
        val px = JsonPrimitive((player.x * 100).toInt() / 100f)
        val pz = JsonPrimitive((player.z * 100).toInt() / 100f)
        val event = SimEventDto(seq, action, evidenceId, toolKey, JsonObject(mapOf("x" to px, "z" to pz) + extra), clock().toString())
        synchronized(events) { events += event }
    }

    /**
     * Resume: rebuilds an unfinished run from its saved event log. Call once, before the game loop
     * starts. Only scene work is restored; the conclusion and report are done again at the end.
     * Restored events are renumbered 1..n so the log stays in order for the server.
     */
    fun restore(saved: List<SimEventDto>) {
        if (seq != 0 || saved.isEmpty()) return
        for (e in saved.sortedBy { it.seq }) {
            val r = e.evidenceId?.let { records[it] }
            val at = e.clientTs?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: clock()
            val tool = Tool.entries.firstOrNull { it.key == e.tool }
            fun text(key: String) = (e.payload[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val kept = when (e.action) {
                "don_gloves" -> { gloves = true; gloveUsedBy = null; true }
                "remove_gloves" -> { gloves = false; gloveUsedBy = null; true }
                "change_gloves" -> { gloves = true; gloveUsedBy = null; true }
                "sign_log" -> { logSigned = true; true }
                "photograph_scene" -> { sceneShots++; true }
                "discover" -> r != null
                "marker" -> r != null && r.markerNumber == null && run { r.markerNumber = nextMarker++; true }
                "photograph" -> r != null && run { r.photographed = true; true }
                "photograph_scale" -> r != null && run { r.scalePhotographed = true; true }
                "leave_in_place" -> r != null && r.inScene && run { r.leftInPlace = true; r.leftNote = text("note"); true }
                "collect" -> r != null && tool != null && r.collectTool == null && run {
                    val reused = gloves && gloveUsedBy != null && gloveUsedBy != r.placed.id
                    r.collectTool = tool; r.collectedAt = at; r.contaminated = !gloves || reused; r.glovesReused = reused
                    r.state = EvidenceState.COLLECTED; r.leftInPlace = false
                    if (gloves) gloveUsedBy = r.placed.id
                    true
                }
                "package" -> r != null && tool != null && r.state == EvidenceState.COLLECTED && run {
                    r.packageTool = tool; r.packagedAt = at; r.state = EvidenceState.PACKAGED; true
                }
                "handoff" -> r != null && r.packageTool != null && !r.handedOver && run {
                    r.handedTo = text("recipient").orEmpty(); r.handedAt = at; r.sealRecorded = text("seal"); true
                }
                else -> false // conclude, submit_report, anything unknown
            }
            if (!kept) continue
            if (r != null) {
                if (r.state == EvidenceState.UNSEEN) r.state = EvidenceState.DISCOVERED
                if (r.documented && r.state == EvidenceState.DISCOVERED) r.state = EvidenceState.DOCUMENTED
            }
            seq += 1
            synchronized(events) { events += e.copy(seq = seq) }
        }
        if (seq > 0) say("Welcome back. Your earlier work on this scene has been restored.", CoachTone.INFO)
        sceneVersion++
        hudDirty = true
    }

    /** How far through the case this run is, by stage (0-99; 100 once the report is submitted). */
    fun progressPercent(): Int = CaseProgress.percent(eventLog())

    /** The stage the investigation is at. */
    private fun currentStage(): CaseStage = when {
        submitted || readyToReport() -> CaseStage.SUBMIT_REPORT
        !logSigned || (sceneShots == 0 && records.values.none { it.markerNumber != null || !it.inScene || it.leftInPlace }) -> CaseStage.DOCUMENT_SCENE
        else -> CaseStage.PROCESS_EVIDENCE
    }

    /**
     * The report is ready to write once something has been dealt with and every collected item is
     * packaged and handed over. Not every item has to be collected: leaving one documented in place
     * is a choice the report explains.
     */
    private fun readyToReport(): Boolean = logSigned &&
        records.values.none { it.state == EvidenceState.COLLECTED || (it.packageTool != null && !it.handedOver) } &&
        records.values.any { it.packageTool != null || it.leftInPlace }

    /** Event log for submit-simulation. Safe to call after the loop is paused. */
    fun eventLog(): List<SimEventDto> = synchronized(events) { events.toList() }

    fun custody(): List<CustodyEntry> = records.values.filter { it.collectTool != null }
        .sortedBy { it.markerNumber ?: 999 }
        .map { r ->
            CustodyEntry(
                evidenceId = r.placed.id,
                itemNumber = r.markerNumber,
                description = r.placed.type.displayName,
                location = r.placed.locationLabel,
                collectedBy = investigatorName,
                collectedAt = r.collectedAt!!,
                collectionMethod = r.collectTool!!.method,
                packaging = r.packageTool?.label,
                sealedAt = r.packagedAt,
                contaminated = r.contaminated,
                handedTo = r.handedTo,
                handedAt = r.handedAt,
                sealRecorded = r.sealRecorded,
                glovesReused = r.glovesReused,
            )
        }

    fun recordsSnapshot(): List<EvidenceRecord> = records.values.toList()

    /** Items worked on, by marker number. Call only while the game loop is paused (report page). */
    fun reportItems(): List<ReportItem> = records.values
        .filter { it.markerNumber != null || it.photographed || it.scalePhotographed || it.collectTool != null || it.leftInPlace }
        .sortedWith(compareBy<EvidenceRecord>({ it.markerNumber ?: Int.MAX_VALUE }, { it.placed.id }))
        .map { r ->
            ReportItem(
                evidenceId = r.placed.id,
                itemNumber = r.markerNumber,
                description = r.placed.type.displayName,
                location = r.placed.locationLabel,
                marked = r.markerNumber != null,
                photographed = r.photographed,
                scalePhotographed = r.scalePhotographed,
                collectionMethod = r.collectTool?.method,
                collectedAt = r.collectedAt,
                packaging = r.packageTool?.label,
                sealedAt = r.packagedAt,
                contaminated = r.contaminated,
                leftInPlace = r.leftInPlace && r.collectTool == null,
                note = r.leftNote,
                handedTo = r.handedTo,
                glovesReused = r.glovesReused,
            )
        }

    private fun say(text: String, tone: CoachTone) {
        coach = CoachMessage(++coachSeq, text, tone)
    }

    /** Training goal for the current part; null outside training. */
    private fun trainingDone(): Boolean = when (trainingPart) {
        null -> false
        TrainingPart.BASICS, TrainingPart.PACKAGING -> logSigned && gloves && records.values.all { it.state == EvidenceState.PACKAGED && it.handedOver }
        TrainingPart.SOLO -> submitted && records.values.all { it.state == EvidenceState.PACKAGED || it.state == EvidenceState.SUBMITTED }
    }

    private fun tutorialStep(): String? {
        when (val part = trainingPart) {
            // Part 3 is the test of Parts 1-2: the goal only, no step-by-step hints or arrows.
            TrainingPart.SOLO -> return if (trainingDone()) "Part 3 complete! Training is finished."
                else "On your own now: photograph the scene, process every item the way you learned, package and hand it over, then submit your report from the menu."
            null -> if (mode != SimMode.TUTORIAL && !guided) return null
            else -> if (trainingDone()) return "Part ${part.number} complete! Every item is collected, sealed, labelled and handed over. Tap Finish part to continue."
        }
        // Training and the tutorial explain why; the guided practice case only says what.
        val teach = trainingPart != null || mode == SimMode.TUTORIAL
        photo?.let { p ->
            return when (p.kind) {
                ShotKind.SCENE -> "Keep the lens wide and take in as much of the room as you can, then press the shutter." +
                    if (teach) " Overall photos record the scene exactly as you found it." else ""
                ShotKind.OVERALL -> "Frame the whole item with its marker and some of its surroundings, then press the shutter." +
                    if (teach) " Drag to aim, pinch or use the slider to zoom." else ""
                ShotKind.SCALE -> "Zoom in for a close-up: fill the frame with the item and the scale, then press the shutter." +
                    if (teach) " The scale lets the item be measured from the photo later." else ""
            }
        }
        if (!logSigned) return "Walk to the clipboard stand by the door and sign the scene entry log." +
            if (teach) " Everyone who enters a scene is logged, so it is known who could have touched what." else ""
        if (!gloves) return "Put on gloves using the glove button." +
            if (teach) " Gloves stop your own DNA and fingerprints getting onto the evidence." else ""
        if (sceneShots < SCENE_SHOTS_WANTED && nextMarker == 1) {
            return "Photograph the scene as you found it: tap Scene photo and take " +
                (if (sceneShots == 0) "two overall photos from different sides." else "one more from another side.") +
                if (teach) " Do it before placing any marker, so the record shows the scene untouched." else ""
        }
        val next = guidedItems().firstOrNull { it.state != EvidenceState.PACKAGED && it.state != EvidenceState.SUBMITTED }
        if (next == null) return when {
            submitted -> null
            records.values.any { it.packageTool != null && !it.handedOver } ->
                "Hand the sealed evidence over: open the inventory, tap Hand over, enter who receives it and check each seal." +
                    if (teach) " Every transfer goes in the chain of custody with the time and the seal's condition." else ""
            else -> "Evidence handed over. Open the menu and submit your case report."
        }
        val type = next.placed.type
        val name = type.displayName.lowercase()
        val collect = type.recommendedCollect
        val bag = type.recommendedPackaging.first()
        return when {
            next.state == EvidenceState.UNSEEN -> "Search the room. Look for a $name on the ${next.placed.locationLabel}."
            next.markerNumber == null -> "Select the Marker tool and place a numbered marker beside the $name." +
                if (teach) " Never move evidence before it is documented." else ""
            !next.photographed -> "Select the Camera and photograph the $name exactly as it lies."
            !next.scalePhotographed -> "Select the Scale tool and take a close-up with a scale" +
                if (teach) ", so its size can be measured later." else "."
            next.collectTool == null && gloveUsedBy != null && gloveUsedBy != next.placed.id ->
                "Change gloves before you collect the $name." +
                    if (teach) " The pair you're wearing touched another item; a fresh pair stops traces moving between items." else ""
            next.collectTool == null -> "Collect it: select the ${collect.label} tool and ${collect.actionLabel.lowercase()}." +
                if (teach) " ${type.collectTip}" else ""
            else -> "Open the inventory and package the $name in a${if (bag.label.first().lowercase() in "aeiou") "n" else ""} ${bag.label.lowercase()}." +
                if (teach) " ${type.packagingTip} Then it is sealed with evidence tape, signed across the seal and labelled." else ""
        }
    }

    /** Mirrors [tutorialStep]: walk to the item, pick the right tool, then press the action button. */
    private fun guide(): GuideTarget? {
        if (trainingPart == null && mode != SimMode.TUTORIAL && !guided) return null
        if (mode == SimMode.ASSESSMENT) return null // graded: never any help
        if (trainingPart == TrainingPart.SOLO) return null // Part 3: students work it out themselves
        if (submitted) return null
        if (photo != null) return null // the viewfinder gives its own framing hints
        if (trainingDone()) return if (trainingPart != null) GuideTarget.FinishPart else null
        if (!logSigned) return if (focus == Target.SceneLog) GuideTarget.Interact else GuideTarget.World(layout.sceneLog.center)
        if (!gloves) return GuideTarget.Gloves
        if (sceneShots < SCENE_SHOTS_WANTED && nextMarker == 1) return GuideTarget.SceneShot
        val next = guidedItems().firstOrNull { it.state != EvidenceState.PACKAGED && it.state != EvidenceState.SUBMITTED }
        if (next == null) {
            if (records.values.any { it.packageTool != null && !it.handedOver }) return GuideTarget.Handoff
            return if (trainingPart == null) GuideTarget.Report else null
        }
        if (next.state == EvidenceState.UNSEEN) return GuideTarget.World(next.placed.bounds.center)
        if (next.state == EvidenceState.COLLECTED) return GuideTarget.Package(next.placed.id, next.placed.type.recommendedPackaging.first())
        if (next.documented && next.collectTool == null && gloveUsedBy != null && gloveUsedBy != next.placed.id) return GuideTarget.ChangeGloves
        val aimed = (focus as? Target.Evidence)?.record === next
        if (!aimed) return GuideTarget.World(next.placed.bounds.center)
        val needed = when {
            next.markerNumber == null -> Tool.MARKER
            !next.photographed -> Tool.CAMERA
            !next.scalePhotographed -> Tool.SCALE
            else -> next.placed.type.recommendedCollect
        }
        return if (tool != needed) GuideTarget.ToolChip(needed) else GuideTarget.Interact
    }

    /** Where an item's numbered marker stands: just to its right. */
    private fun markerBox(b: Aabb) = Aabb.onSurface(b.max.x + 0.09f, b.min.y, b.center.z, 0.07f, 0.1f, 0.05f)

    private fun buildRenderSnapshot(): RenderSnapshot = RenderSnapshot(
        evidence = records.values.map { it.placed to it.inScene },
        markers = records.values.mapNotNull { r -> r.markerNumber?.let { n -> MarkerPlacement(n, markerBox(r.placed.bounds)) } },
        scale = photo?.takeIf { it.kind == ShotKind.SCALE }?.let { PhotoScale.parts(it.item) }.orEmpty(),
        focusedId = when (val f = focus) {
            is Target.Evidence -> f.record.placed.id
            Target.SceneLog -> "scene_log"
            Target.Victim -> "victim"
            null -> null
        },
    )

    private fun publish() {
        val focusKey = when (val f = focus) {
            is Target.Evidence -> f.record.placed.id
            Target.SceneLog -> "scene_log"
            Target.Victim -> "victim"
            null -> null
        }
        if (sceneVersion != publishedSceneVersion || focusKey != publishedFocus) {
            renderSnapshot = buildRenderSnapshot()
            publishedSceneVersion = sceneVersion
            publishedFocus = focusKey
            hudDirty = true
        }
        // Building the HUD allocates lists; doing it every frame at 90-120 fps churns the GC on
        // the render thread and causes hitches. Rebuild on change, or at 10 Hz for the heading.
        if (!hudDirty && sinceHud < HUD_INTERVAL_S) return
        hudDirty = false
        sinceHud = 0f
        val f = focus
        val focusInfo = when (f) {
            is Target.Evidence -> FocusInfo(
                label = f.record.markerNumber?.let { "Item $it · ${f.record.placed.type.displayName}" } ?: f.record.placed.type.displayName,
                detail = stateLabel(f.record),
                evidenceId = f.record.placed.id,
                isSceneLog = false,
            )
            Target.SceneLog -> FocusInfo("Scene entry log", if (logSigned) "Signed" else "Not signed", null, true)
            Target.Victim -> FocusInfo("Victim", (layout.victim?.victim?.label ?: "") + ". Do not move the body.", null, false)
            null -> null
        }
        val interactLabel = when (f) {
            Target.SceneLog -> if (logSigned) null else "Sign scene log"
            Target.Victim -> if (tool == Tool.CAMERA) "Photograph scene" else "Examine"
            is Target.Evidence -> if (tool.kind == ToolKind.PACKAGE) null else tool.actionLabel
            null -> if (tool == Tool.CAMERA) "Photograph scene" else null
        }
        val next = HudState(
            focus = focusInfo,
            interactLabel = interactLabel,
            selectedTool = tool,
            glovesOn = gloves,
            logSigned = logSigned,
            found = records.values.count { it.state != EvidenceState.UNSEEN },
            packaged = records.values.count { it.state == EvidenceState.PACKAGED || it.state == EvidenceState.SUBMITTED },
            total = countedTotal(),
            coach = coach,
            tutorialStep = tutorialStep(),
            guide = guide(),
            trainingComplete = trainingDone(),
            inventory = custody(),
            awaitingPackaging = records.values.filter { it.state == EvidenceState.COLLECTED }.map { it.placed.id },
            reportSubmitted = submitted,
            allPackaged = records.isNotEmpty() && records.values.all { it.state == EvidenceState.PACKAGED || it.state == EvidenceState.SUBMITTED },
            stage = currentStage(),
            sceneShots = sceneShots,
            glovesUsedOn = gloveUsedBy?.takeIf { gloves }?.let { records[it] }?.let { r -> r.markerNumber?.let { "Item $it" } ?: r.placed.type.displayName },
            awaitingHandoff = records.values.filter { it.packageTool != null && !it.handedOver }.sortedBy { it.markerNumber ?: Int.MAX_VALUE }.map { it.placed.id },
            readyToReport = !submitted && readyToReport(),
            canLeaveFocused = (f as? Target.Evidence)?.record?.let { it.inScene && !it.leftInPlace } == true,
            heading = compass(player.yaw),
            doorWall = layout.template.door.wall.take(1).uppercase(),
            photo = photo?.let { PhotoHud(it.label, it.kind, it.markerNumber, if (mode.coaching) currentFraming(it) else null) },
            lastShot = lastShot,
        )
        if (next != _hud.value) _hud.value = next
    }

    private fun compass(yaw: Float): String {
        val names = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        var deg = Math.toDegrees(yaw.toDouble())
        if (deg < 0) deg += 360.0
        return names[((deg + 22.5) / 45.0).toInt() % 8]
    }

    private fun stateLabel(r: EvidenceRecord): String {
        val parts = mutableListOf<String>()
        if (r.markerNumber != null) parts += "marked"
        if (r.photographed) parts += "photographed"
        if (r.scalePhotographed) parts += "scaled"
        if (r.leftInPlace) parts += "left in place"
        return if (parts.isEmpty()) "Not documented" else parts.joinToString(", ").replaceFirstChar { it.uppercase() }
    }
}

/**
 * Progress through a case by stage (Document scene, Process evidence, Submit report), from its
 * event log. It never depends on how many items there are or which were collected, so it gives
 * no clue about which items matter. Capped at 99 until the report is submitted, which is 100.
 */
object CaseProgress {
    private val ITEM_WORK = setOf("marker", "photograph", "photograph_scale", "collect", "leave_in_place")

    fun percent(events: List<SimEventDto>): Int {
        val done = events.mapTo(HashSet()) { it.action }
        if ("submit_report" in done) return 100
        // Stage 1, document the scene: sign in, then overall photos as found.
        var p = (if ("sign_log" in done) 15 else 0) + (if ("photograph_scene" in done) 15 else 0)
        // Stage 2, process evidence: any item work, then packaging, then handing over.
        if (done.any { it in ITEM_WORK }) {
            p = maxOf(p, 33) + (if ("package" in done) 15 else 0) + (if ("handoff" in done) 15 else 0)
        }
        // Stage 3, the report: a conclusion has been drafted.
        if ("conclude" in done) p = maxOf(p, 85)
        return p.coerceIn(0, 99)
    }
}

/**
 * Qualitative local review for practice/offline runs. Deliberately has no point values: the
 * authoritative score comes from the server rubric.
 */
object LocalReview {
    fun issues(game: SimulationGame): List<String> {
        val out = mutableListOf<String>()
        val log = game.eventLog()
        val firstLog = log.firstOrNull { it.action == "sign_log" }?.seq
        val firstEvidence = log.firstOrNull { it.action in setOf("marker", "photograph", "photograph_scale", "collect") }?.seq
        if (firstLog == null) out += "The scene entry log was not signed."
        else if (firstEvidence != null && firstEvidence < firstLog) out += "Evidence was handled before signing the scene log."
        // Overall photos of the scene as found, before any marker changes it.
        val firstMarker = log.firstOrNull { it.action == "marker" }?.seq ?: Int.MAX_VALUE
        val asFound = log.count { it.action == "photograph_scene" && it.seq < firstMarker }
        if (asFound == 0) out += "The scene wasn't photographed as found before markers were placed."
        else if (asFound < SCENE_SHOTS_WANTED) out += "Only one overall photo was taken before marking. Take at least two, from different sides."
        for (r in game.recordsSnapshot()) {
            val name = r.markerNumber?.let { "Item $it (${r.placed.type.displayName})" } ?: r.placed.type.displayName
            // Whatever was packaged is in the chain of custody and has to be handed over properly.
            if (r.packageTool != null) {
                val seal = game.sealCheck(r.placed.id)
                if (!r.handedOver) out += "$name was packaged but never handed over."
                else if (seal != null && r.sealRecorded != seal.condition) out += "The seal condition recorded for $name doesn't match the package (${seal.condition})."
            }
            // Distractors carry no procedure marks either way: leaving one in place is fine.
            if (r.placed.type.redHerring) continue
            when {
                r.state == EvidenceState.UNSEEN -> out += "$name was never found."
                r.collectTool == null && r.leftInPlace -> out += "$name was left in place, but it is linked to the incident and should have been collected."
                r.collectTool == null -> out += "$name was not collected."
                else -> {
                    if (!r.documented) out += "$name was collected before it was fully documented."
                    if (r.glovesReused) out += "$name was collected with gloves that had already handled another item."
                    else if (r.contaminated) out += "$name was collected without gloves."
                    if (r.collectTool != r.placed.type.recommendedCollect) out += "$name was collected with an unsuitable technique."
                    if (r.packageTool == null) out += "$name was not packaged."
                    else if (r.packageTool !in r.placed.type.recommendedPackaging) out += "$name was packaged in an unsuitable container."
                }
            }
        }
        return out
    }
}
