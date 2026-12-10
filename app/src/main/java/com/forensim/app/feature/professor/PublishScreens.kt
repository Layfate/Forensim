package com.forensim.app.feature.professor

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.automirrored.outlined.ShortText
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.ThumbsUpDown
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import com.forensim.app.core.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import com.forensim.app.core.designsystem.OutlinedButton
import com.forensim.app.core.designsystem.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import com.forensim.app.core.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.forensim.app.core.data.QuizDraftQuestion
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.IconTile
import com.forensim.app.core.designsystem.LoadContent
import com.forensim.app.core.designsystem.PageIntro
import com.forensim.app.core.designsystem.PrimaryButton
import com.forensim.app.core.designsystem.ReadableColumn
import com.forensim.app.core.designsystem.ScreenScaffold
import com.forensim.app.core.designsystem.SectionHeader
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_PDF_BYTES = 25L * 1024 * 1024

/** Dropdown of the professor's subject classes: which class new material (PDF, quiz, case) goes to. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun ClassPicker(d: TeachingData, selected: String?, onSelect: (String) -> Unit) {
    SectionHeader("Class")
    if (d.classes.isEmpty()) {
        Banner("Create a subject class first (Classes tab). Material always belongs to one of your classes.", Tone.ATTENTION)
        return
    }
    fun label(k: com.forensim.app.core.model.CourseClass) = d.moduleOf(k)?.let { "${it.position}. ${d.classLabel(k)}" } ?: k.name
    var open by remember { mutableStateOf(false) }
    val current = selected?.let { d.classById(it) }
    androidx.compose.material3.ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(
            value = current?.let(::label) ?: "",
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text("Class") },
            placeholder = { Text("Choose a class") },
            trailingIcon = { androidx.compose.material3.ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            modifier = Modifier.fillMaxWidth()
                .menuAnchor(androidx.compose.material3.ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            d.sortedClasses.forEach { k ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(label(k), style = MaterialTheme.typography.bodyLarge) },
                    onClick = { onSelect(k.id); open = false },
                    trailingIcon = if (k.id == selected) ({ Icon(Icons.Outlined.Check, contentDescription = "Selected") }) else null,
                    contentPadding = androidx.compose.material3.ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

// ----------------------------------------------------------------------------- PDF upload

@Composable
fun UploadPdfScreen(vm: ProfessorViewModel, classId: String?, onBack: () -> Unit) {
    ScreenScaffold(title = "Upload PDF module", onBack = onBack) { inner ->
        LoadContent(vm.state, vm::load, Modifier.padding(inner)) { d, _ ->
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            var selected by rememberSaveable { mutableStateOf(classId ?: d.sortedClasses.firstOrNull()?.id) }
            var title by rememberSaveable { mutableStateOf("") }
            var minutes by rememberSaveable { mutableStateOf("10") }
            var pdfUri by rememberSaveable { mutableStateOf<String?>(null) }
            var pdfName by rememberSaveable { mutableStateOf("") }
            var pdfSize by rememberSaveable { mutableStateOf(0L) }
            var localError by remember { mutableStateOf<String?>(null) }

            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
                if (uri == null) return@rememberLauncherForActivityResult
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        pdfName = c.getString(0) ?: "document.pdf"
                        pdfSize = if (c.isNull(1)) 0L else c.getLong(1)
                    }
                }
                pdfUri = uri.toString()
                localError = if (pdfSize > MAX_PDF_BYTES) "This PDF is larger than 25 MB. Compress it or split it into smaller files." else null
                if (title.isBlank()) title = pdfName.substringBeforeLast('.').replace('_', ' ').trim()
            }

            val target = selected?.let { d.classById(it) }
            val ready = target != null && title.trim().length >= 3 && pdfUri != null && pdfSize <= MAX_PDF_BYTES && !vm.publishing

            Column(Modifier.fillMaxSize().padding(inner).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.md)) {
                ReadableColumn {
                    PageIntro("Upload a PDF", Modifier.padding(top = Spacing.md), description = "It is unlocked for the class you choose as soon as the upload finishes.")
                    ClassPicker(d, selected) { selected = it }
                    SectionHeader("Lesson")
                    OutlinedTextField(title, { title = it }, label = { Text("Lesson title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(Spacing.xs))
                    OutlinedTextField(minutes, { v -> minutes = v.filter(Char::isDigit).take(3) }, label = { Text("Reading time (minutes)") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(Spacing.md))
                    ForensimCard(onClick = { picker.launch(arrayOf("application/pdf")) }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                            IconTile(Icons.Outlined.PictureAsPdf, size = 44.dp)
                            Column(Modifier.weight(1f)) {
                                Text(if (pdfUri == null) "Choose a PDF" else pdfName, style = MaterialTheme.typography.titleSmall)
                                Text(if (pdfUri == null) "Up to 25 MB" else "%.1f MB · tap to change".format(pdfSize / 1_048_576.0),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    (localError ?: vm.publishError)?.let { Spacer(Modifier.height(Spacing.sm)); Banner(it, Tone.ERROR) }
                    Spacer(Modifier.height(Spacing.lg))
                    PrimaryButton(
                        text = if (vm.publishing) "Uploading" else "Publish PDF",
                        loading = vm.publishing,
                        enabled = ready,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        onClick = {
                            val uri = Uri.parse(pdfUri ?: return@PrimaryButton)
                            val t = target ?: return@PrimaryButton
                            scope.launch {
                                val bytes = runCatching {
                                    withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
                                }.getOrNull()
                                when {
                                    bytes == null -> localError = "Couldn't read that file. Choose it again."
                                    bytes.size > MAX_PDF_BYTES -> localError = "This PDF is larger than 25 MB."
                                    !(bytes.size > 4 && String(bytes, 0, 4, Charsets.US_ASCII) == "%PDF") -> localError = "That file isn't a PDF."
                                    else -> {
                                        localError = null
                                        vm.uploadPdf(t, title, minutes.toIntOrNull() ?: 10, bytes, onDone = onBack)
                                    }
                                }
                            }
                        },
                    )
                    Spacer(Modifier.height(Spacing.xl))
                }
            }
        }
    }
}

// ----------------------------------------------------------------------------- quiz builder

/** The three kinds of question a professor can write. [key] is the server's questions.kind. */
internal enum class QKind(val key: String, val label: String) {
    CHOICE("choice", "Multiple choice"),
    TRUE_FALSE("true_false", "True or false"),
    FILL_BLANK("fill_blank", "Fill in the blank");

    val icon: androidx.compose.ui.graphics.vector.ImageVector get() = when (this) {
        CHOICE -> Icons.Outlined.RadioButtonChecked
        TRUE_FALSE -> Icons.Outlined.ThumbsUpDown
        FILL_BLANK -> Icons.AutoMirrored.Outlined.ShortText
    }
}

/**
 * The quiz being written. Lives in a view model tied to the Create quiz screen, so nothing typed
 * is lost while the professor is on the separate "Generate with AI" page and comes back.
 */
class QuizDraftViewModel : androidx.lifecycle.ViewModel() {
    var title by mutableStateOf("")
    var graded by mutableStateOf(true)
    /** Time limit in minutes as typed; blank = none. */
    var minutes by mutableStateOf("")
    /** The professor picked "Custom" for the time limit (shows the minutes field). */
    var customTime by mutableStateOf(false)
    /** When students can start taking it; null = right away / no deadline. */
    var opensAt by mutableStateOf<java.time.Instant?>(null)
    var closesAt by mutableStateOf<java.time.Instant?>(null)
    internal val questions = mutableStateListOf<DraftQuestion>()
    /** How many AI questions were just added (shows the "check them" note). */
    var aiAdded by mutableStateOf<Int?>(null)
    /** Classes the quiz goes to; the first one chosen is its home class (and subject). */
    val classIds = mutableStateListOf<String>()
    /** Show (and publish) the questions grouped: multiple choice, true or false, fill in the blank. */
    var groupByType by mutableStateOf(true)
    /** Set after Publish was tapped with something missing: problems are then marked in red. */
    var showProblems by mutableStateOf(false)
    /** The question just deleted and where it was, for Undo. */
    internal var removed by mutableStateOf<Pair<Int, DraftQuestion>?>(null)

    /** Questions in the order they are shown and published. */
    internal val ordered: List<DraftQuestion> get() =
        if (groupByType) questions.sortedBy { it.kind.ordinal } else questions.toList()

    /** Anything typed that leaving the page would throw away. */
    val hasContent: Boolean get() = title.isNotBlank() || questions.any { !it.blank }

    internal fun add(kind: QKind): DraftQuestion {
        // Keep the page tidy: finished questions fold up when a new one is started.
        questions.forEach { if (it.complete) it.expanded = false }
        return DraftQuestion(kind).also { questions.add(it) }
    }

    internal fun remove(q: DraftQuestion) {
        val i = questions.indexOf(q)
        if (i < 0) return
        questions.removeAt(i)
        removed = i to q
    }

    fun undoRemove() {
        removed?.let { (i, q) -> questions.add(i.coerceAtMost(questions.size), q) }
        removed = null
    }

    internal fun duplicate(q: DraftQuestion): DraftQuestion {
        val copy = q.copy()
        questions.add(questions.indexOf(q) + 1, copy)
        return copy
    }

    /** The question shown [by] places before (-1) or after (+1) [q], if it can swap with it. */
    private fun neighbour(q: DraftQuestion, by: Int): DraftQuestion? {
        val list = ordered
        val other = list.getOrNull(list.indexOf(q) + by) ?: return null
        // When grouped, a question only moves inside its own part.
        return other.takeIf { !groupByType || it.kind == q.kind }
    }

    internal fun canMove(q: DraftQuestion, by: Int) = neighbour(q, by) != null

    internal fun move(q: DraftQuestion, by: Int) {
        val other = neighbour(q, by) ?: return
        val i = questions.indexOf(q)
        val j = questions.indexOf(other)
        questions[i] = other
        questions[j] = q
    }

    fun addGenerated(draft: com.forensim.app.core.data.GeneratedQuiz) {
        if (title.isBlank() && draft.title.isNotBlank()) title = draft.title
        val fresh = draft.questions.map(DraftQuestion::from)
        // Drop untouched empty questions; otherwise add after what's already written.
        questions.removeAll { it.blank }
        questions.forEach { if (it.complete) it.expanded = false }
        questions.addAll(fresh)
        aiAdded = fresh.size
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal class DraftQuestion(kind: QKind = QKind.CHOICE) {
    var kind by mutableStateOf(kind)
    var prompt by mutableStateOf("")
    /** Multiple choice: the choices, and the 0-based index of the right one (-1 = not marked). */
    val options = mutableStateListOf("", "", "", "")
    var correct by mutableIntStateOf(-1)
    /** True or false: 0 = the statement is true, 1 = false, -1 = not chosen yet. */
    var truth by mutableIntStateOf(-1)
    /** Fill in the blank: every answer that counts as correct (case and extra spaces are ignored). */
    val answers = mutableStateListOf("")
    var explanation by mutableStateOf("")
    var showExplanation by mutableStateOf(false)
    /** Open for editing, or folded to a one-line summary. */
    var expanded by mutableStateOf(true)
    /** Scrolls the page to this question (from the Publish bar's "what's missing"). */
    val bring = androidx.compose.foundation.relocation.BringIntoViewRequester()

    /** What is still missing, as the end of "Question 3: ...", or null when it can be published. */
    val problem: String? get() = when {
        prompt.isBlank() -> when (kind) {
            QKind.CHOICE -> "write the question"
            QKind.TRUE_FALSE -> "write the statement"
            QKind.FILL_BLANK -> "write the sentence"
        }
        kind == QKind.CHOICE && options.any { it.isBlank() } -> "fill in every choice or remove the empty ones"
        kind == QKind.CHOICE && options.map { it.trim().lowercase() }.distinct().size < options.size -> "two choices are the same"
        kind == QKind.CHOICE && correct !in options.indices -> "mark the correct choice"
        kind == QKind.TRUE_FALSE && truth !in 0..1 -> "choose whether the statement is true or false"
        kind == QKind.FILL_BLANK && answers.none { it.isNotBlank() } -> "add the correct answer"
        else -> null
    }
    val complete: Boolean get() = problem == null
    val blank: Boolean get() = prompt.isBlank() && options.all { it.isBlank() } && answers.all { it.isBlank() } &&
        explanation.isBlank() && correct < 0 && truth < 0

    /** The answer in a few words, for the folded card. */
    val answerSummary: String? get() = when (kind) {
        QKind.CHOICE -> options.getOrNull(correct)?.takeIf { it.isNotBlank() }
        QKind.TRUE_FALSE -> when (truth) { 0 -> "True"; 1 -> "False"; else -> null }
        QKind.FILL_BLANK -> answers.filter { it.isNotBlank() }.joinToString(" / ").ifBlank { null }
    }

    fun toDraft() = when (kind) {
        QKind.CHOICE -> QuizDraftQuestion(prompt, options.map { it.trim() }, correct, explanation, kind = kind.key)
        QKind.TRUE_FALSE -> QuizDraftQuestion(prompt, listOf("True", "False"), truth, explanation, kind = kind.key)
        QKind.FILL_BLANK -> QuizDraftQuestion(prompt, emptyList(), 0, explanation, kind = kind.key,
            answers = answers.map { it.trim() }.filter { it.isNotEmpty() })
    }

    fun copy() = DraftQuestion(kind).also {
        it.prompt = prompt
        it.options.clear(); it.options.addAll(options)
        it.correct = correct; it.truth = truth
        it.answers.clear(); it.answers.addAll(answers)
        it.explanation = explanation; it.showExplanation = showExplanation
    }

    companion object {
        fun from(g: com.forensim.app.core.data.GeneratedQuestion) = DraftQuestion().apply {
            prompt = g.prompt
            explanation = g.explanation
            when {
                g.kind == "fill_blank" && g.answers.isNotEmpty() -> {
                    kind = QKind.FILL_BLANK
                    answers.clear(); answers.addAll(g.answers.take(10))
                }
                g.kind == "true_false" -> {
                    kind = QKind.TRUE_FALSE
                    truth = g.correct.takeIf { it in 0..1 } ?: -1
                }
                else -> {
                    options.clear(); options.addAll(g.options.take(6).ifEmpty { listOf("", "") })
                    correct = g.correct.takeIf { it in options.indices } ?: -1
                }
            }
            // AI questions arrive folded, so the professor can scan them and open any to check;
            // one that still needs something stays open.
            expanded = !complete
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CreateQuizScreen(vm: ProfessorViewModel, classId: String?, onBack: () -> Unit, openAiGenerator: (String?) -> Unit) {
    val draft = androidx.lifecycle.viewmodel.compose.viewModel { QuizDraftViewModel() }
    // Questions drafted on the AI page arrive here once, then land in the editor below.
    androidx.compose.runtime.LaunchedEffect(vm.aiDraft) {
        vm.aiDraft?.let { draft.addGenerated(it); vm.aiDraft = null }
    }
    // An error from an earlier quiz shouldn't greet a new one.
    androidx.compose.runtime.LaunchedEffect(Unit) { if (!vm.publishing) vm.publishError = null }

    // Leaving with questions written asks first, so a stray back tap doesn't lose them.
    var confirmDiscard by remember { mutableStateOf(false) }
    val leave = { if (draft.hasContent && !vm.publishing) confirmDiscard = true else onBack() }
    androidx.activity.compose.BackHandler(enabled = draft.hasContent && !vm.publishing) { confirmDiscard = true }
    if (confirmDiscard) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this quiz?") },
            text = { Text("The title and questions you wrote will be lost.") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; onBack() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } },
        )
    }

    ScreenScaffold(title = "Create quiz", onBack = leave) { inner ->
        LoadContent(vm.state, vm::load, Modifier.padding(inner)) { d, _ ->
            androidx.compose.runtime.LaunchedEffect(d.classes) {
                // Start with the class the professor came from (or their first class).
                draft.classIds.retainAll { id -> d.classById(id) != null }
                if (draft.classIds.isEmpty()) (classId?.takeIf { d.classById(it) != null } ?: d.sortedClasses.firstOrNull()?.id)?.let { draft.classIds.add(it) }
            }
            val scope = rememberCoroutineScope()
            val titleBring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
            val classesBring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
            val scheduleBring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
            val questionsBring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
            /** Scrolls to [r] once the next frames are laid out (a card may just have unfolded). */
            fun reveal(r: androidx.compose.foundation.relocation.BringIntoViewRequester) {
                scope.launch {
                    androidx.compose.runtime.withFrameNanos { }
                    androidx.compose.runtime.withFrameNanos { }
                    r.bringIntoView()
                }
            }

            val selected = draft.classIds.firstOrNull()
            val target = selected?.let { d.classById(it) }
            val ordered = draft.ordered
            val scheduleIssue = scheduleProblem(draft.opensAt, draft.closesAt)
            val firstIncomplete = ordered.indexOfFirst { !it.complete }
            // The first thing stopping the quiz from being published, in page order, and how to get to it.
            val problem: Pair<String, () -> Unit>? = when {
                draft.title.trim().length < 3 -> "Give the quiz a title." to { reveal(titleBring) }
                target == null -> "Choose at least one class." to { reveal(classesBring) }
                scheduleIssue != null -> scheduleIssue to { reveal(scheduleBring) }
                ordered.isEmpty() -> "Add at least one question." to { reveal(questionsBring) }
                firstIncomplete >= 0 -> {
                    val q = ordered[firstIncomplete]
                    "Question ${firstIncomplete + 1}: ${q.problem}." to { q.expanded = true; reveal(q.bring) }
                }
                else -> null
            }
            val imeOpen = WindowInsets.isImeVisible

            Column(Modifier.fillMaxSize().padding(inner).imePadding()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.md)) {
                    ReadableColumn {
                        // ---- Details
                        SectionHeader("Details", topPadding = Spacing.md)
                        ForensimCard {
                            OutlinedTextField(draft.title, { draft.title = it.take(120) }, label = { Text("Quiz title") },
                                placeholder = { Text("e.g. Fingerprint patterns") }, singleLine = true,
                                isError = draft.showProblems && draft.title.trim().length < 3,
                                modifier = Modifier.fillMaxWidth().bringIntoViewRequester(titleBring))
                            Spacer(Modifier.height(Spacing.md))
                            FieldLabel("Type")
                            Segmented(listOf("Graded", "Practice"), if (draft.graded) 0 else 1, { draft.graded = it == 0 })
                            Hint(if (draft.graded) "Counts toward grades. Each student can take it once, and questions stay hidden until they start."
                                else "Students get instant feedback after each answer. Not graded.")
                            if (draft.graded) {
                                Spacer(Modifier.height(Spacing.md))
                                FieldLabel("Time limit")
                                TimeLimitPicker(draft)
                            }
                        }

                        // ---- Classes
                        Column(Modifier.bringIntoViewRequester(classesBring)) { ClassMultiPicker(d, draft.classIds) }

                        // ---- Schedule
                        SectionHeader("Schedule")
                        Column(Modifier.bringIntoViewRequester(scheduleBring)) {
                            QuizScheduleEditor(draft.opensAt, draft.closesAt, onOpensAt = { draft.opensAt = it }, onClosesAt = { draft.closesAt = it })
                        }

                        // ---- Questions
                        SectionHeader("Questions", trailing = if (ordered.size > 1) ({
                            val anyOpen = ordered.any { it.expanded }
                            TextButton(onClick = { ordered.forEach { it.expanded = !anyOpen } }) { Text(if (anyOpen) "Fold all" else "Open all") }
                        }) else null)
                        Column(Modifier.bringIntoViewRequester(questionsBring)) {
                            AiDraftCard(onClick = { openAiGenerator(selected) })
                            draft.aiAdded?.let { n -> AiAddedNotice(vm, n, ordered) }
                            if (ordered.isEmpty()) {
                                Spacer(Modifier.height(Spacing.md))
                                Text("No questions yet. Add them one at a time below, or let AI draft them for you.",
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                Spacer(Modifier.height(Spacing.md))
                                QuestionsSummary(draft, ordered)
                            }
                            var number = 0
                            val kindsUsed = ordered.map { it.kind }.distinct()
                            val parts = if (draft.groupByType && kindsUsed.size > 1) ordered.groupBy { it.kind }.toList()
                                else listOf(null to ordered)
                            parts.forEachIndexed { pi, (kind, list) ->
                                if (kind != null) PartHeader("Part ${listOf("I", "II", "III")[pi]} · ${kind.label}", list.size)
                                list.forEach { q ->
                                    number += 1
                                    val n = number
                                    androidx.compose.runtime.key(q) {
                                        Spacer(Modifier.height(Spacing.sm))
                                        QuestionCard(q, n, draft, onDuplicate = { reveal(draft.duplicate(q).bring) })
                                    }
                                }
                            }
                            Spacer(Modifier.height(Spacing.lg))
                            AddQuestionRow(enabled = draft.questions.size < 100) { kind -> reveal(draft.add(kind).bring) }
                        }
                        Spacer(Modifier.height(Spacing.xl))
                    }
                }
                // Hidden while typing, so the keyboard leaves room for the question being written.
                if (!imeOpen) {
                    PublishBar(
                        draft = draft,
                        problem = problem?.first,
                        error = vm.publishError,
                        publishing = vm.publishing,
                        classes = draft.classIds.size,
                        onShowProblem = { draft.showProblems = true; problem?.second?.invoke() },
                        onPublish = {
                            if (problem != null) {
                                draft.showProblems = true
                                problem.second()
                            } else if (target != null) {
                                vm.createQuiz(target, draft.classIds.mapNotNull { d.classById(it) }, draft.title, draft.graded,
                                    if (draft.graded) draft.minutes.toIntOrNull()?.takeIf { it > 0 } else null,
                                    draft.opensAt, draft.closesAt,
                                    ordered.map { it.toDraft() }, onDone = onBack)
                            }
                        },
                    )
                }
            }
        }
    }
}

/** Small label above a control. */
@Composable
private fun FieldLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = Spacing.xs))
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = Spacing.xs))
}

/** A neutral segmented control: one of a few options, the chosen one raised on a grey track. */
@Composable
internal fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.CircleShape, color = cs.surfaceContainerHighest) {
        Row(Modifier.padding(3.dp).selectableGroup()) {
            options.forEachIndexed { i, label ->
                val on = i == selected
                androidx.compose.material3.Surface(
                    selected = on, onClick = { onSelect(i) },
                    shape = androidx.compose.foundation.shape.CircleShape,
                    color = if (on) cs.surface else androidx.compose.ui.graphics.Color.Transparent,
                    shadowElevation = if (on) 1.dp else 0.dp,
                    modifier = Modifier.weight(1f).semantics { role = androidx.compose.ui.semantics.Role.RadioButton },
                ) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 40.dp), contentAlignment = Alignment.Center) {
                        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                            color = if (on) cs.onSurface else cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** Neutral filter chip: grey fill, dark outline and a check when chosen (colour is kept for meaning). */
@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    val cs = MaterialTheme.colorScheme
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) },
        leadingIcon = when {
            selected -> ({ Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp)) })
            icon != null -> ({ Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) })
            else -> null
        },
        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
            selectedContainerColor = cs.surfaceContainerHighest, selectedLabelColor = cs.onSurface, selectedLeadingIconColor = cs.onSurface,
        ),
        border = androidx.compose.material3.FilterChipDefaults.filterChipBorder(
            enabled = true, selected = selected, selectedBorderColor = cs.onSurface, selectedBorderWidth = 1.5.dp,
        ),
    )
}

@Composable
private fun TimeLimitPicker(draft: QuizDraftViewModel) {
    val presets = listOf(10, 15, 30, 60)
    val m = draft.minutes.toIntOrNull()?.takeIf { it > 0 }
    val custom = draft.customTime || (m != null && m !in presets)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        ChoiceChip("No limit", !custom && m == null, { draft.customTime = false; draft.minutes = "" })
        presets.forEach { p -> ChoiceChip("$p min", !custom && m == p, { draft.customTime = false; draft.minutes = "$p" }) }
        ChoiceChip("Custom", custom, { draft.customTime = true })
    }
    if (custom) {
        OutlinedTextField(draft.minutes, { v -> draft.minutes = v.filter(Char::isDigit).take(3) }, label = { Text("Minutes") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
    }
}

/** Entry to the AI page, at the top of the questions. */
@Composable
private fun AiDraftCard(onClick: () -> Unit) {
    ForensimCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            IconTile(Icons.Outlined.AutoAwesome, size = 40.dp)
            Column(Modifier.weight(1f)) {
                Text("Generate questions with AI", style = MaterialTheme.typography.titleSmall)
                Text("From a topic or a PDF. Multiple choice, true or false and fill in the blank.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** "Check the AI questions" note, with the Play-policy report link for the AI draft. */
@Composable
private fun AiAddedNotice(vm: ProfessorViewModel, n: Int, ordered: List<DraftQuestion>) {
    var reportingDraft by remember { mutableStateOf(false) }
    var reportNotice by remember { mutableStateOf<String?>(null) }
    Spacer(Modifier.height(Spacing.sm))
    Banner("Added $n AI-drafted question${if (n == 1) "" else "s"}. Open each one to check the question, answer and explanation before publishing.", Tone.ATTENTION)
    // Google Play AI-Generated Content policy: offensive or wrong AI output can be reported in the app.
    TextButton(onClick = { reportingDraft = true }) { Text("Report a problem with the AI draft") }
    reportNotice?.let { Banner(it, Tone.NEUTRAL) }
    if (reportingDraft) {
        com.forensim.app.feature.report.ReportDialog(
            title = "Report the AI draft",
            explanation = "Tell us what's wrong with the AI-generated questions. The current questions are sent to the administrators for review.",
            reasons = com.forensim.app.feature.report.AI_REASONS,
            onDismiss = { reportingDraft = false },
            onSubmit = { reason, details ->
                reportingDraft = false
                val excerpt = ordered.mapIndexed { i, q ->
                    "${i + 1}. [${q.kind.label}] ${q.prompt}\n" + when (q.kind) {
                        QKind.FILL_BLANK -> "  Answer: " + q.answers.filter { it.isNotBlank() }.joinToString(" / ")
                        QKind.TRUE_FALSE -> "  Answer: " + (q.answerSummary ?: "-")
                        QKind.CHOICE -> q.options.mapIndexed { j, o -> "  ${if (j == q.correct) "*" else "-"} $o" }.joinToString("\n")
                    }
                }.joinToString("\n")
                vm.reportAiDraft(reason, details, excerpt) { reportNotice = it }
            },
        )
    }
}

/** How many questions of each kind, and the switch that groups them into parts. */
@Composable
private fun QuestionsSummary(draft: QuizDraftViewModel, ordered: List<DraftQuestion>) {
    val counts = QKind.entries.mapNotNull { k -> ordered.count { it.kind == k }.takeIf { it > 0 }?.let { "$it ${k.label.lowercase()}" } }
    val done = ordered.count { it.complete }
    Text("${ordered.size} question${if (ordered.size == 1) "" else "s"} · ${counts.joinToString(", ")}",
        style = MaterialTheme.typography.bodyMedium)
    Text(if (done == ordered.size) "All questions are complete." else "$done of ${ordered.size} complete.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (ordered.map { it.kind }.distinct().size > 1) {
        Row(Modifier.fillMaxWidth().padding(top = Spacing.xs)
            .toggleable(draft.groupByType, role = androidx.compose.ui.semantics.Role.Switch) { draft.groupByType = it },
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Group by question type", style = MaterialTheme.typography.titleSmall)
                Text(if (draft.groupByType) "Students answer the parts in order: multiple choice, true or false, then fill in the blank."
                    else "Questions stay in the order you add them.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            androidx.compose.material3.Switch(checked = draft.groupByType, onCheckedChange = null)
        }
    }
}

@Composable
private fun PartHeader(title: String, count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = Spacing.md)) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
        com.forensim.app.core.designsystem.NeutralChip("$count question${if (count == 1) "" else "s"}")
    }
}

/** One question: a header that folds and unfolds it, and the editor for its type. */
@Composable
private fun QuestionCard(q: DraftQuestion, n: Int, draft: QuizDraftViewModel, onDuplicate: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val problem = q.problem
    val flagged = draft.showProblems && problem != null
    ForensimCard(
        modifier = Modifier.bringIntoViewRequester(q.bring),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        borderColor = if (flagged) cs.error else cs.outlineVariant,
    ) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(onClickLabel = if (q.expanded) "Fold question $n" else "Open question $n") { q.expanded = !q.expanded }
                .padding(start = Spacing.md, end = Spacing.xs, top = Spacing.sm, bottom = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QuestionNumber(n, done = problem == null)
            Spacer(Modifier.width(Spacing.sm))
            Column(Modifier.weight(1f)) {
                Text(q.kind.label, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                if (!q.expanded) {
                    Text(q.prompt.ifBlank { "No question written yet" }, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        color = if (q.prompt.isBlank()) cs.onSurfaceVariant else cs.onSurface)
                    q.answerSummary?.let {
                        Text("Answer: $it", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
                if (flagged && problem != null) {
                    Text(problem.replaceFirstChar { it.uppercase() } + ".", style = MaterialTheme.typography.bodySmall, color = cs.error)
                }
            }
            QuestionMenu(q, n, draft, onDuplicate)
            Icon(if (q.expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null,
                tint = cs.onSurfaceVariant, modifier = Modifier.padding(end = Spacing.xs))
        }
        androidx.compose.animation.AnimatedVisibility(q.expanded) {
            Column(Modifier.padding(start = Spacing.md, end = Spacing.md, bottom = Spacing.md)) {
                androidx.compose.material3.HorizontalDivider(color = cs.outlineVariant, modifier = Modifier.padding(bottom = Spacing.md))
                QuestionEditor(q, draft.showProblems)
            }
        }
    }
}

/** The question's number; a green check once the question is complete. */
@Composable
private fun QuestionNumber(n: Int, done: Boolean) {
    val fx = com.forensim.app.core.designsystem.ForensimTheme.colors
    Box(Modifier.size(30.dp).background(if (done) fx.successContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        androidx.compose.foundation.shape.CircleShape)
        .semantics { contentDescription = if (done) "Question $n, complete" else "Question $n, not finished" },
        contentAlignment = Alignment.Center) {
        if (done) Icon(Icons.Outlined.Check, contentDescription = null, tint = fx.onSuccessContainer, modifier = Modifier.size(16.dp))
        else Text("$n", style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun QuestionMenu(q: DraftQuestion, n: Int, draft: QuizDraftViewModel, onDuplicate: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "Options for question $n") }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            androidx.compose.material3.DropdownMenuItem(text = { Text("Duplicate") }, onClick = { open = false; onDuplicate() },
                leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) })
            androidx.compose.material3.DropdownMenuItem(text = { Text("Move up") }, onClick = { open = false; draft.move(q, -1) },
                enabled = draft.canMove(q, -1), leadingIcon = { Icon(Icons.Outlined.ArrowUpward, contentDescription = null) })
            androidx.compose.material3.DropdownMenuItem(text = { Text("Move down") }, onClick = { open = false; draft.move(q, 1) },
                enabled = draft.canMove(q, 1), leadingIcon = { Icon(Icons.Outlined.ArrowDownward, contentDescription = null) })
            androidx.compose.material3.HorizontalDivider()
            androidx.compose.material3.DropdownMenuItem(text = { Text("Delete") }, onClick = { open = false; draft.remove(q) },
                leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) })
        }
    }
}

@Composable
private fun QuestionEditor(q: DraftQuestion, showProblems: Boolean) {
    FieldLabel("Question type")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        QKind.entries.forEach { k -> ChoiceChip(k.label, q.kind == k, { q.kind = k }, icon = k.icon) }
    }
    Spacer(Modifier.height(Spacing.sm))
    val (label, example) = when (q.kind) {
        QKind.CHOICE -> "Question" to "e.g. Which fingerprint pattern is the most common?"
        QKind.TRUE_FALSE -> "Statement" to "e.g. Fingerprints are formed before birth."
        QKind.FILL_BLANK -> "Sentence with a blank" to "e.g. The most common fingerprint pattern is the ____."
    }
    OutlinedTextField(q.prompt, { q.prompt = it.take(1000) }, label = { Text(label) }, placeholder = { Text(example) },
        isError = showProblems && q.prompt.isBlank(), modifier = Modifier.fillMaxWidth(), minLines = 2)
    if (q.kind == QKind.FILL_BLANK && !q.prompt.contains("___")) {
        TextButton(onClick = { q.prompt = q.prompt.trimEnd().let { if (it.isEmpty()) "____" else "$it ____" } }) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.xs))
            Text("Insert blank (____)")
        }
    }
    Spacer(Modifier.height(Spacing.md))
    when (q.kind) {
        QKind.CHOICE -> ChoiceEditor(q)
        QKind.TRUE_FALSE -> TrueFalseEditor(q)
        QKind.FILL_BLANK -> FillBlankAnswers(q)
    }
    Spacer(Modifier.height(Spacing.sm))
    if (q.showExplanation || q.explanation.isNotBlank()) {
        OutlinedTextField(q.explanation, { q.explanation = it.take(1000) }, label = { Text("Explanation (optional)") },
            placeholder = { Text("Shown to students after they answer") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
    } else {
        TextButton(onClick = { q.showExplanation = true }) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.xs))
            Text("Add an explanation (optional)")
        }
    }
}

/** "Add a question" buttons, one per type. */
@Composable
private fun AddQuestionRow(enabled: Boolean, onAdd: (QKind) -> Unit) {
    FieldLabel("Add a question")
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), modifier = Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
        QKind.entries.forEach { k ->
            OutlinedButton(onClick = { onAdd(k) }, enabled = enabled, shape = MaterialTheme.shapes.medium,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 64.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(k.icon, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(k.label, style = MaterialTheme.typography.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}

/** Fixed bar under the page: what's left to do (tap to go there) and the Publish button. */
@Composable
private fun PublishBar(
    draft: QuizDraftViewModel, problem: String?, error: String?, publishing: Boolean, classes: Int,
    onShowProblem: () -> Unit, onPublish: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(color = cs.surface, shadowElevation = 6.dp) {
        Column {
            androidx.compose.material3.HorizontalDivider(color = cs.outlineVariant)
            draft.removed?.let { removed ->
                // Undo stays for a few seconds after a delete.
                androidx.compose.runtime.LaunchedEffect(removed) {
                    kotlinx.coroutines.delay(6_000)
                    if (draft.removed === removed) draft.removed = null
                }
                Row(Modifier.fillMaxWidth().padding(start = Spacing.md, end = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    Text("Question deleted", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = draft::undoRemove) { Text("Undo") }
                }
                androidx.compose.material3.HorizontalDivider(color = cs.outlineVariant)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                val n = draft.questions.size
                Column(Modifier.weight(1f).then(if (problem != null) Modifier.clickable(onClickLabel = "Show what's missing", onClick = onShowProblem) else Modifier)) {
                    Text(when {
                        n == 0 -> "No questions"
                        classes > 1 -> "$n question${if (n == 1) "" else "s"} · $classes classes"
                        else -> "$n question${if (n == 1) "" else "s"}"
                    }, style = MaterialTheme.typography.titleSmall)
                    Text(error ?: problem ?: "Ready to publish",
                        style = MaterialTheme.typography.bodySmall, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        color = when {
                            error != null || (problem != null && draft.showProblems) -> cs.error
                            problem == null -> com.forensim.app.core.designsystem.ForensimTheme.colors.success
                            else -> cs.onSurfaceVariant
                        })
                }
                Spacer(Modifier.width(Spacing.sm))
                PrimaryButton(text = if (publishing) "Publishing" else "Publish", loading = publishing, onClick = onPublish)
            }
        }
    }
}

/**
 * Which classes get the quiz: every class of the professor, grouped by subject, as checkboxes.
 * The first class ticked is the home class (its subject is used for AI drafts and the quiz).
 */
@Composable
internal fun ClassMultiPicker(d: TeachingData, selected: MutableList<String>) {
    SectionHeader("Classes", trailing = if (selected.isNotEmpty()) ({
        com.forensim.app.core.designsystem.NeutralChip("${selected.size} selected")
    }) else null)
    if (d.classes.isEmpty()) {
        Banner("Create a subject class first (Classes tab). Quizzes always belong to your classes.", Tone.ATTENTION)
        return
    }
    Text("Tick every class (section) that should take this quiz. You can add more classes later from the quiz page.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(Spacing.xs))
    ForensimCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = Spacing.xs)) {
        d.sortedClasses.groupBy { it.moduleId }.entries.forEachIndexed { gi, (moduleId, group) ->
            val m = d.modules.firstOrNull { it.id == moduleId }
            if (gi > 0) androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(start = Spacing.md, end = Spacing.xs, top = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                Text(m?.let { "${it.position}. ${it.title}" } ?: "Other", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (group.size > 1) {
                    val all = group.all { it.id in selected }
                    TextButton(onClick = {
                        if (all) selected.removeAll(group.map { it.id }.toSet())
                        else group.forEach { if (it.id !in selected) selected.add(it.id) }
                    }) { Text(if (all) "Clear" else "All sections") }
                }
            }
            group.forEach { k ->
                val on = k.id in selected
                Row(Modifier.fillMaxWidth()
                    .toggleable(value = on, role = androidx.compose.ui.semantics.Role.Checkbox) { if (on) selected.remove(k.id) else selected.add(k.id) }
                    .padding(horizontal = Spacing.sm, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(checked = on, onCheckedChange = null)
                    Spacer(Modifier.width(Spacing.xs))
                    Column(Modifier.weight(1f)) {
                        Text(k.name.substringAfter(" · ", "").ifBlank { k.name }, style = MaterialTheme.typography.bodyLarge)
                        val students = d.activeRoster(k).size
                        Text("$students student${if (students == 1) "" else "s"}" + (k.term?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (selected.firstOrNull() == k.id && selected.size > 1) {
                        com.forensim.app.core.designsystem.NeutralChip("Home")
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceEditor(q: DraftQuestion) {
    val success = com.forensim.app.core.designsystem.ForensimTheme.colors.success
    FieldLabel("Choices")
    Text("Tap the circle beside the correct answer.", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(Spacing.xs))
    q.options.forEachIndexed { oi, text ->
        val letter = 'A' + oi
        val right = q.correct == oi
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = Spacing.xs)) {
            RadioButton(selected = right, onClick = { q.correct = oi },
                colors = androidx.compose.material3.RadioButtonDefaults.colors(selectedColor = success),
                modifier = Modifier.semantics { contentDescription = "Mark choice $letter correct" })
            OutlinedTextField(text, { q.options[oi] = it.take(300) },
                label = { Text(if (right) "Choice $letter · correct answer" else "Choice $letter") }, singleLine = true,
                modifier = Modifier.weight(1f))
            if (q.options.size > 2) {
                IconButton(onClick = {
                    q.options.removeAt(oi)
                    q.correct = when {
                        q.correct == oi -> -1
                        q.correct > oi -> q.correct - 1
                        else -> q.correct
                    }
                }) { Icon(Icons.Outlined.Close, contentDescription = "Remove choice $letter") }
            }
        }
    }
    if (q.options.size < 6) {
        TextButton(onClick = { q.options.add("") }) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.xs))
            Text("Add choice")
        }
    }
}

/** True or false: two large buttons; the correct one is marked green with a check. */
@Composable
private fun TrueFalseEditor(q: DraftQuestion) {
    val cs = MaterialTheme.colorScheme
    val fx = com.forensim.app.core.designsystem.ForensimTheme.colors
    FieldLabel("Correct answer")
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), modifier = Modifier.selectableGroup()) {
        listOf("True", "False").forEachIndexed { i, label ->
            val on = q.truth == i
            androidx.compose.material3.Surface(
                selected = on, onClick = { q.truth = i },
                shape = MaterialTheme.shapes.medium,
                color = if (on) fx.successContainer else cs.surface,
                border = androidx.compose.foundation.BorderStroke(if (on) 2.dp else 1.dp, if (on) fx.success else cs.outlineVariant),
                modifier = Modifier.weight(1f).semantics { role = androidx.compose.ui.semantics.Role.RadioButton },
            ) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    if (on) {
                        Icon(Icons.Outlined.Check, contentDescription = null, tint = fx.success, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(Spacing.xs))
                    }
                    Text(label, style = MaterialTheme.typography.titleMedium, color = if (on) fx.onSuccessContainer else cs.onSurface)
                }
            }
        }
    }
    Text("Students see the statement and choose True or False.", style = MaterialTheme.typography.bodySmall,
        color = cs.onSurfaceVariant, modifier = Modifier.padding(top = Spacing.xs))
}

/** Accepted answers for a fill-in-the-blank question: the first is the main one, the rest alternatives. */
@Composable
private fun FillBlankAnswers(q: DraftQuestion) {
    FieldLabel("Correct answer")
    Text("Students type the missing word. Capital letters and extra spaces don't matter. Add other spellings or wordings that should also count.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(Spacing.xs))
    q.answers.forEachIndexed { ai, text ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { q.answers[ai] = it.take(200) },
                label = { Text(if (ai == 0) "Answer" else "Also accept") }, singleLine = true, modifier = Modifier.weight(1f))
            if (q.answers.size > 1) {
                IconButton(onClick = { q.answers.removeAt(ai) }) {
                    Icon(Icons.Outlined.Close, contentDescription = if (ai == 0) "Remove answer" else "Remove alternative answer $ai")
                }
            }
        }
        Spacer(Modifier.height(Spacing.xs))
    }
    if (q.answers.size < 10) {
        TextButton(onClick = { q.answers.add("") }) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.xs))
            Text("Add another accepted answer")
        }
    }
}

// ----------------------------------------------------------------------------- AI quiz generator

/**
 * "Generate quiz with AI" page: drafts questions from a topic or from a PDF. PDF text is extracted
 * on the phone and only the text is sent. The draft goes back to Create quiz for review.
 */
@Composable
fun AiQuizScreen(vm: ProfessorViewModel, classId: String?, onBack: () -> Unit) {
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    ScreenScaffold(title = "Generate with AI", onBack = onBack) { inner ->
        LoadContent(vm.state, vm::load, Modifier.padding(inner)) { d, _ ->
            val subject = classId?.let { d.classById(it) }?.let { d.moduleOf(it)?.title }
            Column(Modifier.fillMaxSize().padding(inner).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.md)) {
                ReadableColumn {
                    PageIntro("Generate quiz with AI", Modifier.padding(top = Spacing.md), description = "Draft questions from a topic or a PDF. They are added to your quiz, " +
                        "where you check each question, answer and explanation before publishing.")
                    AiQuizGenerator(vm, subjectHint = subject) { generated ->
                        // Hand the questions to Create quiz. Only go back if this page is still open;
                        // if the professor already left while it was generating, don't pop a second screen.
                        vm.aiDraft = generated
                        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) onBack()
                    }
                    Spacer(Modifier.height(Spacing.xl))
                }
            }
        }
    }
}

private const val AI_MAX_QUESTIONS = 20
private const val AI_MIN_QUESTIONS = 3

@Composable
private fun AiQuizGenerator(vm: ProfessorViewModel, subjectHint: String?, onDraft: (com.forensim.app.core.data.GeneratedQuiz) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fromPdf by rememberSaveable { mutableStateOf(false) }
    var topic by rememberSaveable { mutableStateOf("") }
    var difficulty by rememberSaveable { mutableIntStateOf(1) }
    // How many of each kind; 3-20 in total.
    var choice by rememberSaveable { mutableIntStateOf(5) }
    var trueFalse by rememberSaveable { mutableIntStateOf(3) }
    var fillBlank by rememberSaveable { mutableIntStateOf(2) }
    val total = choice + trueFalse + fillBlank
    var pdfUri by rememberSaveable { mutableStateOf<String?>(null) }
    var pdfName by rememberSaveable { mutableStateOf("") }
    var reading by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        pdfName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "document.pdf"
        pdfUri = uri.toString(); localError = null
    }
    val busy = reading || vm.generating
    val sourceReady = if (fromPdf) pdfUri != null else topic.trim().length >= 3
    val ready = !busy && sourceReady && total in AI_MIN_QUESTIONS..AI_MAX_QUESTIONS

    SectionHeader("Source", topPadding = Spacing.md)
    Segmented(listOf("From a topic", "From a PDF"), if (fromPdf) 1 else 0, { fromPdf = it == 1; localError = null })
    Spacer(Modifier.height(Spacing.sm))
    if (fromPdf) {
        ForensimCard(onClick = { picker.launch(arrayOf("application/pdf")) }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                IconTile(Icons.Outlined.PictureAsPdf, size = 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(if (pdfUri == null) "Choose a PDF" else pdfName, style = MaterialTheme.typography.titleSmall)
                    Text(if (pdfUri == null) "Text PDFs work best. The first 60 pages are used." else "Tap to choose another",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        OutlinedTextField(topic, { topic = it.take(600) }, label = { Text("Focus (optional)") },
            placeholder = { Text("e.g. only chapter 2, chain of custody") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    } else {
        OutlinedTextField(topic, { topic = it.take(600) }, label = { Text("Topic or instructions") },
            placeholder = { Text(subjectHint?.let { "e.g. key concepts of $it" } ?: "e.g. fingerprint ridge patterns") },
            minLines = 2, modifier = Modifier.fillMaxWidth())
    }

    SectionHeader("Questions", trailing = { com.forensim.app.core.designsystem.NeutralChip("$total of $AI_MAX_QUESTIONS") })
    ForensimCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Spacing.md, vertical = Spacing.xs)) {
        val room = AI_MAX_QUESTIONS - total
        CountRow(QKind.CHOICE, "Four choices, one correct", choice, room) { choice = it }
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        CountRow(QKind.TRUE_FALSE, "A statement to mark true or false", trueFalse, room) { trueFalse = it }
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        CountRow(QKind.FILL_BLANK, "Students type the missing word", fillBlank, room) { fillBlank = it }
    }
    Hint(if (total < AI_MIN_QUESTIONS) "Choose at least $AI_MIN_QUESTIONS questions."
        else "If the AI can't write enough of one type, the other types you chose fill the gap.")

    SectionHeader("Difficulty")
    Segmented(listOf("Easy", "Medium", "Hard"), difficulty, { difficulty = it })

    (localError ?: vm.generateError)?.let { Spacer(Modifier.height(Spacing.md)); Banner(it, Tone.ERROR) }
    Spacer(Modifier.height(Spacing.lg))
    PrimaryButton(
        text = when {
            reading -> "Reading PDF"
            vm.generating -> "Generating"
            else -> "Generate $total question${if (total == 1) "" else "s"}"
        },
        loading = busy,
        enabled = ready,
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            localError = null; vm.generateError = null
            val mix = com.forensim.app.core.data.QuestionMix(choice, trueFalse, fillBlank)
            val level = listOf("easy", "medium", "hard")[difficulty]
            if (!fromPdf) {
                vm.generateQuiz(topic, null, mix, level, onDraft)
            } else {
                val uri = Uri.parse(pdfUri ?: return@PrimaryButton)
                scope.launch {
                    reading = true
                    val text = try {
                        extractPdfText(context, uri).text
                    } catch (e: PdfTextException) {
                        localError = e.message; null
                    } catch (e: Exception) {
                        localError = "Couldn't read that PDF."; null
                    } finally {
                        reading = false
                    }
                    if (text != null) vm.generateQuiz(topic.ifBlank { null }, text, mix, level, onDraft)
                }
            }
        },
    )
    if (vm.generating) Hint("This can take up to a minute. You can go back to your quiz; the questions are added when they're ready.")
}

/** One question type with a − n + stepper. [room] is how many more fit in the quiz. */
@Composable
private fun CountRow(kind: QKind, description: String, value: Int, room: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Icon(kind.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(Spacing.sm))
        Column(Modifier.weight(1f)) {
            Text(kind.label, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { onChange(value - 1) }, enabled = value > 0) {
            Icon(Icons.Outlined.Remove, contentDescription = "Fewer ${kind.label.lowercase()} questions")
        }
        Text("$value", style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.width(28.dp).semantics { contentDescription = "$value ${kind.label.lowercase()}" })
        IconButton(onClick = { onChange(value + 1) }, enabled = room > 0) {
            Icon(Icons.Outlined.Add, contentDescription = "More ${kind.label.lowercase()} questions")
        }
    }
}
