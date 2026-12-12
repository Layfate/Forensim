package com.forensim.app.feature.professor

import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import com.forensim.app.core.model.scheduleLine
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import com.forensim.app.core.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import com.forensim.app.core.designsystem.OutlinedButton
import com.forensim.app.core.designsystem.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.forensim.app.core.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.outlined.Search
import com.forensim.app.R
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.colors
import com.forensim.app.core.designsystem.DashboardStats
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.IconTile
import com.forensim.app.core.designsystem.LoadContent
import com.forensim.app.core.designsystem.PrimaryButton
import com.forensim.app.core.designsystem.ScreenScaffold
import com.forensim.app.core.designsystem.SectionHeader
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.StatusChip
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.core.designsystem.WorkspaceList
import com.forensim.app.core.designsystem.moduleIcon
import com.forensim.app.core.model.CourseClass
import com.forensim.app.core.model.Subject
import com.forensim.app.feature.classes.ClassCodeRow
import com.forensim.app.feature.classes.LockBadge
import com.forensim.app.feature.classes.SubjectClassCard
import com.forensim.app.feature.classes.shareCode

/** Server limit (professor_create_class). A subject can have several classes (sections). */
private const val MAX_CLASSES = 40

// ----------------------------------------------------------------------------- Classes tab

@Composable
internal fun ProfessorClasses(vm: ProfessorViewModel, openClass: (String) -> Unit) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var created by remember { mutableStateOf<CourseClass?>(null) }
    androidx.compose.runtime.LaunchedEffect(vm.message) {
        if (vm.message != null) { kotlinx.coroutines.delay(3000); vm.message = null }
    }
    val migrateContext = LocalContext.current
    val loaded = vm.state is com.forensim.app.core.designsystem.Load.Ready
    androidx.compose.runtime.LaunchedEffect(loaded) { if (loaded) vm.migrateLocalClassColors(migrateContext) }
    ScreenScaffold(title = "Classes") { inner ->
        LoadContent(vm.state, vm::load, Modifier.padding(inner)) { d, _ ->
            val subjects = d.subjects
            WorkspaceList(Modifier.padding(inner)) {
                item("intro") {
                    // Compact header card: title + count with a small Create pill, short hint below.
                    val canCreate = subjects.isNotEmpty() && d.classes.size < MAX_CLASSES
                    ForensimCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Spacing.md, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Subject classes", style = MaterialTheme.typography.titleMedium)
                                val subjectCount = d.classes.mapNotNull { it.moduleId }.distinct().size
                                Text("${d.classes.size} class${if (d.classes.size == 1) "" else "es"} · $subjectCount subject${if (subjectCount == 1) "" else "s"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            com.forensim.app.core.designsystem.Button(
                                onClick = { vm.createClassError = null; creating = true },
                                enabled = canCreate,
                                shape = androidx.compose.foundation.shape.CircleShape,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 16.dp),
                                modifier = Modifier.heightIn(min = 40.dp),
                            ) {
                                if (canCreate) {
                                    Icon(androidx.compose.material.icons.Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(if (d.classes.size >= MAX_CLASSES) "Limit reached" else "Create",
                                    style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Open a class for every section you teach, e.g. Forensic Photography 4A and 3A. Each class has its own code, students and unlocked lessons.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                vm.message?.let { m -> item("feedback") { Banner(m, Tone.PRIMARY) } }
                if (d.classes.isEmpty()) {
                    item("none") { Banner("No subject classes yet. Create one to get a class code for your students.", Tone.NEUTRAL) }
                } else {
                    // Grouped by subject: several sections of one subject sit under one header.
                    d.sortedClasses.groupBy { it.moduleId }.forEach { (moduleId, group) ->
                        val m = d.modules.firstOrNull { it.id == moduleId }
                        item("subject-header-$moduleId") {
                            SectionHeader(m?.let { "${it.position}. ${it.title}" } ?: "Other classes", trailing = if (group.size > 1) ({
                                com.forensim.app.core.designsystem.AccentChip("${group.size} sections",
                                    com.forensim.app.core.designsystem.Accent.of(m?.slug ?: moduleId.orEmpty()))
                            }) else null)
                        }
                        items(group, key = { it.id }) { k ->
                            ProfessorClassCard(k, d) { openClass(k.id) }
                            Spacer(Modifier.height(Spacing.sm))
                        }
                    }
                }
                val sims = d.simAttempts.filter { it.mode == "assessment" && it.status == "scored" }
                if (sims.isNotEmpty()) {
                    item("sim-header") { SectionHeader("Simulation assessments") }
                    items(sims, key = { "sim-" + it.id }) { a -> SimFeedbackCard(a, d, vm) }
                }
            }
            if (creating) {
                CreateClassDialog(vm, subjects, onDismiss = { creating = false }) { k -> creating = false; created = k }
            }
        }
    }
    created?.let { k -> ClassCreatedDialog(k, onOpen = { created = null; openClass(k.id) }, onDismiss = { created = null }) }
}

/** Big card for one of the professor's subject classes. */
@Composable
internal fun ProfessorClassCard(k: CourseClass, d: TeachingData, onClick: () -> Unit) {
    val m = d.moduleOf(k)
    val pending = d.pendingOf(k).size
    SubjectClassCard(
        slug = m?.slug ?: "",
        subjectNumber = m?.position ?: 0,
        title = m?.title ?: k.name,
        color = com.forensim.app.feature.classes.ClassColor.from(k.color),
        coverPath = k.coverPath,
        // Section (e.g. "CRIM 3A") replaces the "SUBJECT n" line, so no separate subtitle row below.
        label = listOfNotNull(k.name.substringAfter(" · ", "").ifBlank { null }, k.term).joinToString(" · ").ifBlank { null },
        subtitle = null,
        stats = emptyList(),
        code = k.joinCode,
        status = when {
            pending > 0 -> "$pending request${if (pending == 1) "" else "s"}" to Tone.ATTENTION
            k.requireApproval -> "Approval" to Tone.NEUTRAL
            else -> "Open" to Tone.SUCCESS
        },
        onClick = onClick,
    )
}

@Composable
private fun CreateClassDialog(vm: ProfessorViewModel, subjects: List<Subject>, onDismiss: () -> Unit, onCreated: (CourseClass) -> Unit) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var section by rememberSaveable { mutableStateOf("") }
    var term by rememberSaveable { mutableStateOf("") }
    val chosen = subjects.firstOrNull { it.moduleId == selected }
    // A second class of the same subject needs a section so the two can be told apart.
    val needsSection = chosen != null && chosen.classCount > 0 && section.isBlank()
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { if (!vm.creatingClass) onDismiss() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                // Top bar
                Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xs, vertical = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss, enabled = !vm.creatingClass) { Icon(Icons.Outlined.Close, contentDescription = "Close") }
                    Text("New subject class", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.md)) {
                    // Class details first
                    Text("Class details", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = Spacing.sm))
                    Text(if (chosen != null && chosen.classCount > 0)
                            "You already teach ${chosen.title}. Give this class its own section (e.g. 4A) to tell them apart."
                        else "Shown to your students under the subject name. Add a section for each class you teach (e.g. 4A, 3A).",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (needsSection) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(Spacing.sm))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        OutlinedTextField(section, { section = it.take(40) }, label = { Text(if ((chosen?.classCount ?: 0) > 0) "Section (required)" else "Section") },
                            placeholder = { Text("CRIM 3A") }, singleLine = true, isError = needsSection, modifier = Modifier.weight(1f))
                        OutlinedTextField(term, { term = it.take(40) }, label = { Text("Term") },
                            placeholder = { Text("2026-27 Sem 1") }, singleLine = true, modifier = Modifier.weight(1f))
                    }

                    // Subject picker
                    Row(Modifier.padding(top = Spacing.lg, bottom = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                        Text("Choose a subject", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text("${subjects.size} subjects", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        subjects.forEach { s -> SubjectOption(s, selected == s.moduleId) { selected = s.moduleId } }
                    }
                    Spacer(Modifier.height(Spacing.md))
                }
                // Bottom action
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(Modifier.padding(Spacing.md)) {
                    vm.createClassError?.let { Banner(it, Tone.ERROR); Spacer(Modifier.height(Spacing.sm)) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(Spacing.xs))
                        Text("Lessons start locked. You unlock them from the class page.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    PrimaryButton(
                        text = when {
                            vm.creatingClass -> "Creating…"
                            chosen == null -> "Choose a subject"
                            needsSection -> "Add a section first"
                            else -> "Create ${chosen.title}" + section.trim().takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
                        },
                        onClick = { chosen?.let { vm.createClass(it, section, term, onCreated) } },
                        enabled = chosen != null && !needsSection && !vm.creatingClass,
                        loading = vm.creatingClass,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SubjectOption(s: Subject, selected: Boolean, onSelect: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        shape = MaterialTheme.shapes.large,
        color = if (selected) cs.primaryContainer.copy(alpha = 0.45f) else cs.surfaceContainer,
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp, if (selected) cs.primary else cs.outlineVariant),
    ) {
        Row(Modifier.padding(Spacing.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            val accent = com.forensim.app.core.designsystem.Accent.of(s.slug).colors()
            IconTile(moduleIcon(s.slug), size = 48.dp,
                container = if (selected) cs.primary else accent.container,
                content = if (selected) cs.onPrimary else accent.content)
            Column(Modifier.weight(1f)) {
                Text("SUBJECT ${s.position}", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                Text(s.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${s.lessonCount} lessons", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                if (s.classCount > 0) {
                    Spacer(Modifier.height(4.dp))
                    com.forensim.app.core.designsystem.AccentChip(
                        "You have ${s.classCount} class${if (s.classCount == 1) "" else "es"}",
                        com.forensim.app.core.designsystem.Accent.of(s.slug))
                }
            }
            Icon(
                if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (selected) cs.primary else cs.outline,
            )
        }
    }
}

@Composable
private fun ClassCreatedDialog(k: CourseClass, onOpen: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Class created") },
        text = {
            Column {
                Text(k.name, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(Spacing.sm))
                Text("Give this code to your students. They enter it in Classes → Join a class.",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(Spacing.md))
                ClassCodeRow(k.joinCode, large = true)
            }
        },
        confirmButton = { TextButton(onClick = onOpen) { Text("Open class") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

// ----------------------------------------------------------------------------- class page

@Composable
internal fun ProfessorClassDetail(
    vm: ProfessorViewModel,
    classId: String,
    startOnStudents: Boolean = false,
    onBack: () -> Unit,
    openLesson: (String) -> Unit,
    openQuizBuilder: (String) -> Unit,
    openQuiz: (quizId: String) -> Unit,
    openUpload: (String) -> Unit,
    openChat: (classId: String, title: String) -> Unit = { _, _ -> },
    openStudent: (classId: String, studentId: String) -> Unit = { _, _ -> },
) {
    var confirmDelete by remember { mutableStateOf(false) }
    var pickColor by remember { mutableStateOf(false) }
    var confirmRemoveCover by remember { mutableStateOf(false) }
    val thisClass = (vm.state as? com.forensim.app.core.designsystem.Load.Ready)?.data?.classById(classId)
    val classColor = com.forensim.app.feature.classes.ClassColor.from(thisClass?.color)
    val coverContext = LocalContext.current
    val coverPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
    ) { uri -> if (uri != null && thisClass != null) vm.uploadClassCover(coverContext, thisClass, uri) }
    fun pickCover() = coverPicker.launch(androidx.activity.result.PickVisualMediaRequest(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
    if (pickColor && thisClass != null) {
        com.forensim.app.feature.classes.ClassColorDialog(
            current = classColor,
            onPick = { vm.setClassColor(thisClass, it); pickColor = false },
            onDismiss = { pickColor = false },
        )
    }
    if (confirmRemoveCover && thisClass != null) {
        AlertDialog(
            onDismissRequest = { confirmRemoveCover = false },
            title = { Text("Remove cover photo?") },
            text = { Text("The class card goes back to its color for you and your students.") },
            confirmButton = { TextButton(onClick = { confirmRemoveCover = false; vm.removeClassCover(thisClass) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmRemoveCover = false }) { Text("Cancel") } },
        )
    }
    var removing by remember { mutableStateOf<String?>(null) }
    var deletingQuiz by remember { mutableStateOf<com.forensim.app.core.model.Quiz?>(null) }
    var showRemoved by rememberSaveable(classId) { mutableStateOf(false) }
    // Load the chat in the background so it opens instantly.
    val chatRepo = com.forensim.app.ui.LocalAppContainer.current.chat
    androidx.compose.runtime.LaunchedEffect(classId) { chatRepo.prefetch(classId) }
    var headerExpanded by rememberSaveable(classId) { mutableStateOf(false) }
    // Roster search: by name, student ID or e-mail.
    var rosterQuery by rememberSaveable(classId) { mutableStateOf("") }
    var section by rememberSaveable(classId) {
        mutableStateOf(if (startOnStudents) com.forensim.app.core.designsystem.ClassSection.STUDENTS else com.forensim.app.core.designsystem.ClassSection.LESSONS)
    }
    val showQuizzes = section == com.forensim.app.core.designsystem.ClassSection.QUIZZES
    val showStudents = section == com.forensim.app.core.designsystem.ClassSection.STUDENTS
    // Quizzes tab: Graded or Practice (graded first, since those count).
    var gradedTab by rememberSaveable(classId) { mutableStateOf(true) }
    val context = LocalContext.current
    // Status messages ("... unlocked") clear themselves so they don't push the page down for long.
    // A quiz just published from this class: open the Quizzes tab on its kind, outline it, then fade the outline.
    // Keyed on the quiz being in the loaded data, since the list reloads just after publishing.
    val newQuiz = vm.highlightQuizId?.let { id -> (vm.state as? com.forensim.app.core.designsystem.Load.Ready)?.data?.quizzes?.firstOrNull { it.id == id } }
    androidx.compose.runtime.LaunchedEffect(newQuiz?.id) {
        val q = newQuiz ?: return@LaunchedEffect
        val id = q.id
        if (q.isInClass(classId)) {
            section = com.forensim.app.core.designsystem.ClassSection.QUIZZES
            gradedTab = q.isGraded
        }
        kotlinx.coroutines.delay(6_000)
        if (vm.highlightQuizId == id) vm.highlightQuizId = null
    }
    androidx.compose.runtime.LaunchedEffect(vm.message) {
        if (vm.message != null) { kotlinx.coroutines.delay(3000); vm.message = null }
    }
    val title = (vm.state as? com.forensim.app.core.designsystem.Load.Ready)?.data?.let { d ->
        d.classById(classId)?.let { k -> d.moduleOf(k)?.let { "Subject ${it.position}" } }
    } ?: "Class"
    val classLoaded = (vm.state as? com.forensim.app.core.designsystem.Load.Ready)?.data?.classById(classId) != null
    ScreenScaffold(title = title, onBack = onBack, actions = {
        // Overflow menu: destructive actions stay out of the way of everyday class work.
        if (classLoaded) {
            var menuOpen by remember { mutableStateOf(false) }
            Box {
                com.forensim.app.core.designsystem.IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "More options")
                }
                androidx.compose.material3.DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    // Compact rows: the default 48dp items made the menu look oversized.
                    val itemModifier = Modifier.height(40.dp)
                    val itemPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("Class color", style = MaterialTheme.typography.labelLarge) },
                        leadingIcon = { Icon(Icons.Outlined.Palette, contentDescription = null, modifier = Modifier.size(20.dp)) },
                        onClick = { menuOpen = false; pickColor = true },
                        modifier = itemModifier, contentPadding = itemPadding,
                    )
                    val hasCover = thisClass?.coverPath != null
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(if (hasCover) "Change cover photo" else "Add cover photo", style = MaterialTheme.typography.labelLarge) },
                        leadingIcon = { Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(20.dp)) },
                        onClick = { menuOpen = false; pickCover() },
                        enabled = vm.coverBusy == null,
                        modifier = itemModifier, contentPadding = itemPadding,
                    )
                    if (hasCover) androidx.compose.material3.DropdownMenuItem(
                        text = { Text("Remove cover photo", style = MaterialTheme.typography.labelLarge) },
                        leadingIcon = { Icon(Icons.Outlined.HideImage, contentDescription = null, modifier = Modifier.size(20.dp)) },
                        onClick = { menuOpen = false; confirmRemoveCover = true },
                        enabled = vm.coverBusy == null,
                        modifier = itemModifier, contentPadding = itemPadding,
                    )
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("Delete class", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp)) },
                        onClick = { menuOpen = false; confirmDelete = true },
                        modifier = itemModifier, contentPadding = itemPadding,
                    )
                }
            }
        }
    }) { inner ->
        LoadContent(vm.state, vm::load, Modifier.padding(inner)) { d, _ ->
            val k = d.classById(classId)
            if (k == null) {
                Banner("This class was deleted.", Tone.ATTENTION, modifier = Modifier.padding(inner).padding(Spacing.md))
                return@LoadContent
            }
            val m = d.moduleOf(k)
            val lessons = d.lessonsOf(k)
            val unlocked = lessons.count { d.isUnlocked(k, it) }
            val roster = d.activeRoster(k)
            val pending = d.pendingOf(k)
            val classQuizzes = d.classQuizzes(k)
            val shared = d.sharedQuizzes(k)
            val kindQuizzes = classQuizzes.filter { it.isGraded == gradedTab }
            val kindShared = shared.filter { it.isGraded == gradedTab }
            WorkspaceList(Modifier.padding(inner)) {
                item("header") {
                    ClassHeaderCard(
                        k = k, slug = m?.slug ?: "", title = m?.title ?: k.name,
                        color = classColor,
                        coverUploading = vm.coverBusy == k.id,
                        subtitle = listOfNotNull(k.name.substringAfter(" · ", "").ifBlank { null }, k.term).joinToString(" · ").ifBlank { null },
                        expanded = headerExpanded, onToggle = { headerExpanded = !headerExpanded },
                        onAnyoneCanJoin = { vm.setAnyoneCanJoin(k, it) },
                        onShare = { shareCode(context, k.joinCode, m?.title) },
                    )
                }
                vm.message?.let { msg -> item("feedback") { Spacer(Modifier.height(Spacing.sm)); Banner(msg, Tone.PRIMARY) } }
                item("stats") {
                    Spacer(Modifier.height(Spacing.sm))
                    DashboardStats("Students" to roster.size.toString(), "Unlocked" to "$unlocked/${lessons.size}",
                        "Quizzes" to (classQuizzes.size + shared.count { d.isQuizUnlocked(k, it) }).toString())
                }

                // Requests waiting: a clear button to the list (it lives under Students).
                if (pending.isNotEmpty() && section != com.forensim.app.core.designsystem.ClassSection.STUDENTS) item("requests-cta") {
                    Spacer(Modifier.height(Spacing.md))
                    com.forensim.app.core.designsystem.ForensimCard(onClick = { section = com.forensim.app.core.designsystem.ClassSection.STUDENTS },
                        borderColor = MaterialTheme.colorScheme.primary) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Join requests (${pending.size})", style = MaterialTheme.typography.titleSmall)
                                Text(pending.take(3).joinToString(", ") { d.name(it.studentId) } +
                                    if (pending.size > 3) " +${pending.size - 3} more" else "",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            com.forensim.app.core.designsystem.PrimaryButton("Review", onClick = { section = com.forensim.app.core.designsystem.ClassSection.STUDENTS })
                        }
                    }
                }
                item("tabs") {
                    Spacer(Modifier.height(Spacing.md))
                    com.forensim.app.core.designsystem.ClassSectionTabs(
                        section = section, lessons = lessons.size, quizzes = classQuizzes.size + shared.size,
                        onSelect = { section = it },
                        onOpenChat = { openChat(k.id, m?.title ?: k.name) },
                        students = roster.size, pendingRequests = pending.size,
                    )
                }

                // ---------------------------------------------------------------- lessons
                if (section == com.forensim.app.core.designsystem.ClassSection.LESSONS) item("lessons-header") {
                    SectionHeader("Lessons", trailing = {
                        if (lessons.isNotEmpty()) {
                            val allOpen = unlocked == lessons.size
                            val working = vm.bulkUnlocking == k.id
                            TextButton(onClick = { vm.setAllUnlocked(k, !allOpen) }, enabled = !working) {
                                if (working) {
                                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(Spacing.xs))
                                }
                                Text(if (allOpen) "Lock all" else "Unlock all")
                            }
                        }
                    })
                    Text("Students only see unlocked lessons. Tap a lesson to preview it.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = Spacing.sm))
                }
                if (section == com.forensim.app.core.designsystem.ClassSection.LESSONS) items(lessons, key = { "lesson-" + it.id }) { l ->
                    val open = d.isUnlocked(k, l)
                    com.forensim.app.core.designsystem.ListItemCard(
                        title = l.title,
                        details = listOfNotNull(if (l.isPdf) "PDF" else null, "${l.readingMinutes} min read",
                            if (open) "Visible to students" else "Locked").joinToString(" · "),
                        modifier = Modifier.padding(bottom = Spacing.xs),
                        onClick = { openLesson(l.id) },
                        trailing = {
                            Switch(checked = open, onCheckedChange = { vm.setLessonUnlocked(k, l, it) },
                                modifier = Modifier.semantics { contentDescription = "Unlock ${l.title} for students" })
                        },
                        dimmed = !open,
                    )
                }
                if (section == com.forensim.app.core.designsystem.ClassSection.LESSONS) item("upload") {
                    OutlinedButton(onClick = { openUpload(k.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.touchTarget)) {
                        Icon(Icons.Outlined.PictureAsPdf, contentDescription = null)
                        Spacer(Modifier.width(Spacing.xs))
                        Text("Upload a PDF lesson")
                    }
                }

                // ---------------------------------------------------------------- quizzes
                if (showQuizzes) item("quizzes-header") {
                    SectionHeader("Quizzes", trailing = {
                        TextButton(onClick = { openQuizBuilder(k.id) }) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("New quiz")
                        }
                    })
                    com.forensim.app.core.designsystem.QuizKindTabs(
                        graded = gradedTab,
                        gradedCount = (classQuizzes + shared).count { it.isGraded },
                        practiceCount = (classQuizzes + shared).count { !it.isGraded },
                        onSelect = { gradedTab = it },
                        modifier = Modifier.padding(bottom = Spacing.sm),
                    )
                    if (kindQuizzes.isEmpty()) {
                        Text(
                            when {
                                gradedTab -> "No graded quizzes in this class yet. Tap New quiz to create one; new quizzes are graded unless you choose Practice."
                                kindShared.isNotEmpty() -> "No practice quizzes of your own yet. You can unlock the built-in ones below."
                                else -> "No practice quizzes in this class yet. Tap New quiz and choose Practice."
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = Spacing.sm))
                    }
                }
                if (showQuizzes) items(kindQuizzes, key = { "quiz-" + it.id }) { q ->
                    // Only this class's students: a shared quiz has results from other sections too.
                    val classStudents = d.activeRoster(k).map { it.studentId }.toSet()
                    val submissions = d.quizAttempts.filter { it.quizId == q.id && it.status == "submitted" && it.studentId in classStudents }
                    val sharedWith = q.classIds.count { d.classById(it) != null }
                    com.forensim.app.core.designsystem.ListItemCard(
                        title = q.title,
                        details = "${submissions.map { it.studentId }.distinct().size} submitted · avg ${avgPct(submissions.map { it.score to it.maxScore })}",
                        modifier = Modifier.padding(bottom = Spacing.xs),
                        onClick = { openQuiz(q.id) }, onLongClick = { deletingQuiz = q }, onLongClickLabel = "Delete quiz",
                        leading = { com.forensim.app.core.designsystem.NeutralIconTile(com.forensim.app.core.designsystem.PhIcons.Exam) },
                        trailing = {
                            Switch(checked = q.published, onCheckedChange = { vm.setQuizPublished(q, it) },
                                modifier = Modifier.semantics { contentDescription = "Quiz open to students" })
                        },
                        tags = {
                            if (q.id == vm.highlightQuizId) com.forensim.app.core.designsystem.AccentChip("New", com.forensim.app.core.designsystem.Accent.AMBER)
                            com.forensim.app.core.designsystem.NeutralChip(listOfNotNull(if (q.isGraded) "Graded" else "Practice", q.timeLimitSeconds?.let { "${it / 60} min" }).joinToString(" · "))
                            if (sharedWith > 1) com.forensim.app.core.designsystem.NeutralChip("$sharedWith classes")
                            com.forensim.app.core.designsystem.NeutralChip(q.scheduleLine() ?: if (q.published) "Open" else "Hidden")
                        },
                        highlight = if (q.id == vm.highlightQuizId) com.forensim.app.core.designsystem.Accent.AMBER else null,
                    )
                }
                if (showQuizzes && kindShared.isNotEmpty()) {
                    item("shared-header") {
                        Text("Built-in quizzes for this subject", style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = Spacing.sm, bottom = Spacing.xs))
                    }
                    items(kindShared, key = { "shared-" + it.id }) { q ->
                        val open = d.isQuizUnlocked(k, q)
                        com.forensim.app.core.designsystem.ListItemCard(
                            title = q.title,
                            details = if (open) "Built-in · unlocked for students" else "Built-in · locked",
                            modifier = Modifier.padding(bottom = Spacing.xs),
                            onLongClick = { deletingQuiz = q }, onLongClickLabel = "Remove quiz from this class",
                            leading = { com.forensim.app.core.designsystem.AccentIconTile(com.forensim.app.core.designsystem.PhIcons.ClipboardText,
                                if (open) com.forensim.app.core.designsystem.Accent.EMERALD else com.forensim.app.core.designsystem.Accent.MAROON, size = 44.dp) },
                            trailing = {
                                Switch(checked = open, onCheckedChange = { vm.setQuizUnlocked(k, q, it) },
                                    modifier = Modifier.semantics { contentDescription = "Unlock ${q.title} for students" })
                            },
                            dimmed = !open,
                        )
                    }
                }
                if (showQuizzes && (kindQuizzes.isNotEmpty() || kindShared.isNotEmpty())) item("quiz-hint") {
                    Text("Press and hold a quiz to delete it.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Spacing.xs))
                }
                val removedQuizzes = d.removedQuizzes(k)
                if (showQuizzes && removedQuizzes.isNotEmpty()) {
                    item("removed-header") {
                        TextButton(onClick = { showRemoved = !showRemoved }) {
                            Text(if (showRemoved) "Hide removed built-in quizzes" else "Removed built-in quizzes (${removedQuizzes.size})")
                            Icon(if (showRemoved) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                        }
                    }
                    if (showRemoved) items(removedQuizzes, key = { "removed-" + it.id }) { q ->
                        ForensimCard(modifier = Modifier.padding(bottom = Spacing.xs),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Spacing.md, vertical = Spacing.xs)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(q.title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(if (q.isGraded) "Graded" else "Practice", style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { vm.setQuizHidden(k, q, false) }) { Text("Put back") }
                            }
                        }
                    }
                }

                // ---------------------------------------------------------------- students
                if (showStudents) {
                if (pending.isNotEmpty()) {
                    item("requests") {
                        // While "Approve all" runs, the single buttons wait (one decision per request).
                        val allBusy = "${k.id}:*" in vm.reviewing
                        SectionHeader("Requests to join (${pending.size})", trailing = {
                            if (pending.size > 1) TextButton(onClick = { vm.reviewJoin(k, null, true) }, enabled = !allBusy,
                                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = com.forensim.app.core.designsystem.ForensimTheme.colors.success)) { Text("Approve all") }
                        })
                        ForensimCard {
                            pending.forEachIndexed { i, e ->
                                if (i > 0) HorizontalDivider(Modifier.padding(vertical = Spacing.xs), color = MaterialTheme.colorScheme.outlineVariant)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(d.name(e.studentId), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("Wants to join", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    TextButton(onClick = { vm.reviewJoin(k, e.studentId, false) }, enabled = !allBusy,
                                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Decline") }
                                    com.forensim.app.core.designsystem.Button(onClick = { vm.reviewJoin(k, e.studentId, true) }, enabled = !allBusy,
                                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                            containerColor = com.forensim.app.core.designsystem.ForensimTheme.colors.success,
                                            contentColor = androidx.compose.ui.graphics.Color.White)) { Text("Approve") }
                                }
                            }
                        }
                    }
                }
                    item("students-header") {
                        SectionHeader("Students (${roster.size})")
                        if (roster.isNotEmpty()) Text("Tap a student to see their performance and download it as an Excel file.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = Spacing.sm))
                    }
                    if (roster.isEmpty()) item("no-students") {
                        Text("No students yet. Share the class code above.", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (roster.size > 1) item("roster-search") {
                        OutlinedTextField(
                            value = rosterQuery, onValueChange = { rosterQuery = it },
                            label = { Text(stringResource(R.string.search_roster)) },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            trailingIcon = if (rosterQuery.isNotEmpty()) {
                                { IconButton(onClick = { rosterQuery = "" }) { Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.clear_search)) } }
                            } else null,
                            singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                            modifier = Modifier.fillMaxWidth().padding(bottom = Spacing.sm),
                        )
                    }
                    val shown = roster.filter { e -> matchesRosterQuery(rosterQuery, d.name(e.studentId), d.profiles[e.studentId]) }
                    if (roster.isNotEmpty() && shown.isEmpty()) item("no-roster-match") {
                        Text(stringResource(R.string.no_roster_match, rosterQuery.trim()), style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
                    }
                    // Just the list: name, and the student ID (or e-mail) to tell students apart.
                    items(shown.sortedBy { d.name(it.studentId).lowercase() }, key = { "student-" + it.studentId }) { e ->
                        val p = d.profiles[e.studentId]
                        StudentRosterCard(
                            name = d.name(e.studentId),
                            details = p?.studentId?.takeIf { it.isNotBlank() }?.let { "Student ID $it" } ?: p?.email,
                            onOpen = { openStudent(k.id, e.studentId) },
                            onRemove = { removing = e.studentId },
                        )
                    }
                }

                item("bottom-space") { Spacer(Modifier.height(Spacing.xl)) }
            }
            removing?.let { sid ->
                AlertDialog(
                    onDismissRequest = { removing = null },
                    title = { Text("Remove ${d.name(sid)}?") },
                    text = { Text("They lose access to this class's lessons, quizzes and chat. Their past results are kept. They can ask to join again with the class code.") },
                    confirmButton = {
                        TextButton(onClick = { vm.removeStudent(k, sid); removing = null },
                            colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Remove") }
                    },
                    dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
                )
            }
            deletingQuiz?.let { q ->
                val builtIn = q.classId == null
                val others = q.classIds.filter { it != k.id && d.classById(it) != null }
                if (!builtIn && others.isNotEmpty()) {
                    // Shared quiz: usually the professor only wants it out of this one section.
                    AlertDialog(
                        onDismissRequest = { deletingQuiz = null },
                        title = { Text("Remove \"${q.title}\" from ${k.name}?") },
                        text = { Text("This quiz is shared with ${others.size} other class${if (others.size == 1) "" else "es"}. Remove it from this class only, or delete it everywhere (with all student results).") },
                        confirmButton = {
                            TextButton(onClick = { deletingQuiz = null; vm.setQuizClasses(q, others.toCollection(LinkedHashSet())) }) { Text("Remove from this class") }
                        },
                        dismissButton = {
                            Row {
                                TextButton(onClick = { deletingQuiz = null; vm.deleteQuiz(q) },
                                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete everywhere") }
                                TextButton(onClick = { deletingQuiz = null }) { Text("Cancel") }
                            }
                        },
                    )
                    return@let
                }
                AlertDialog(
                    onDismissRequest = { deletingQuiz = null },
                    title = { Text(if (builtIn) "Remove \"${q.title}\"?" else "Delete \"${q.title}\"?") },
                    text = {
                        Text(if (builtIn) "This built-in quiz is removed from this class only and locked for its students. Other classes keep it, and you can put it back from \"Removed built-in quizzes\"."
                             else "The quiz, its questions and all student results for it are deleted. This can't be undone.")
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            deletingQuiz = null
                            if (builtIn) vm.setQuizHidden(k, q, true) else vm.deleteQuiz(q)
                        }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                            Text(if (builtIn) "Remove" else "Delete")
                        }
                    },
                    dismissButton = { TextButton(onClick = { deletingQuiz = null }) { Text("Cancel") } },
                )
            }
            if (confirmDelete) {
                AlertDialog(
                    onDismissRequest = { confirmDelete = false },
                    title = { Text("Delete ${k.name}?") },
                    text = { Text("Students are removed from the class, and quizzes that only this class has are deleted with their results. Quizzes shared with your other classes stay there. The subject's lessons stay in ForenSim.") },
                    confirmButton = {
                        TextButton(onClick = { confirmDelete = false; vm.deleteClass(k, onDone = onBack) },
                            colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete") }
                    },
                    dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
                )
            }
        }
    }
}

/**
 * Class header on the class page: the class's banner (its colour, or the cover photo) with the
 * section, status and subject; tapping it shows the big code with copy/share, the "Anyone can
 * join" switch and a share button.
 */
@Composable
private fun ClassHeaderCard(
    k: CourseClass,
    slug: String,
    title: String,
    subtitle: String?,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAnyoneCanJoin: (Boolean) -> Unit,
    onShare: () -> Unit,
    color: com.forensim.app.feature.classes.ClassColor,
    coverUploading: Boolean = false,
) {
    val white = androidx.compose.ui.graphics.Color.White
    ForensimCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
      Column(Modifier.fillMaxWidth()) {
        com.forensim.app.feature.classes.ClassBanner(color, patternKey = k.joinCode, coverPath = k.coverPath, height = 140.dp,
            modifier = Modifier.clickable(onClickLabel = if (expanded) "Hide class settings" else "Show class settings", onClick = onToggle)) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                subtitle?.let { com.forensim.app.feature.classes.BannerTag(it) }
                Spacer(Modifier.weight(1f))
                com.forensim.app.feature.classes.BannerPill(if (k.requireApproval) "Approval" else "Open",
                    if (k.requireApproval) Tone.NEUTRAL else Tone.SUCCESS)
            }
            Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = Spacing.md, end = Spacing.sm, bottom = 12.dp),
                verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = white, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!expanded) Text("Code ${k.joinCode}", style = MaterialTheme.typography.bodySmall, color = white.copy(alpha = 0.85f), maxLines = 1)
                }
                Icon(moduleIcon(slug), contentDescription = null, tint = white.copy(alpha = 0.22f), modifier = Modifier.size(40.dp))
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null, tint = white)
            }
            if (coverUploading) androidx.compose.material3.CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp),
                strokeWidth = 3.dp, color = white)
        }
        androidx.compose.animation.AnimatedVisibility(visible = expanded) {
            Column(Modifier.fillMaxWidth().padding(start = Spacing.md, end = Spacing.md, top = Spacing.md, bottom = Spacing.md)) {
                ClassCodeRow(k.joinCode, large = true)
                Spacer(Modifier.height(Spacing.sm))
                com.forensim.app.feature.settings.SettingSwitch(
                    "Anyone can join",
                    if (k.requireApproval) "Off: students who enter the code wait for your approval"
                    else "On: the code adds students straight away",
                    checked = !k.requireApproval,
                    onChange = onAnyoneCanJoin,
                )
                Spacer(Modifier.height(Spacing.xs))
                OutlinedButton(onClick = onShare, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.touchTarget)) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.xs))
                    Text("Share code with students")
                }
            }
        }
      }
    }
}

/** One tappable card per student: initials, name, student ID, a remove button and a chevron. */
@Composable
private fun StudentRosterCard(name: String, details: String?, onOpen: () -> Unit, onRemove: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    com.forensim.app.core.designsystem.ForensimCard(onClick = onOpen, modifier = Modifier.padding(bottom = Spacing.xs),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = Spacing.md, end = Spacing.xs, top = 10.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            val initials = name.split(' ').filter { it.isNotBlank() && it.first().isLetter() }.take(2)
                .joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
            androidx.compose.foundation.layout.Box(Modifier.size(40.dp).background(cs.surfaceContainerHighest, androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center) {
                Text(initials, style = MaterialTheme.typography.titleSmall)
            }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                details?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            com.forensim.app.core.designsystem.IconButton(onClick = onRemove) {
                Icon(Icons.Outlined.PersonRemove, contentDescription = "Remove $name from the class", tint = cs.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant)
        }
    }
}

/**
 * Roster search: every word of [query] must appear in the student's name, student ID or e-mail
 * (case and accents ignored). A blank query matches everyone.
 */
internal fun matchesRosterQuery(query: String, name: String, profile: com.forensim.app.core.model.Profile?): Boolean {
    fun norm(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
    val words = norm(query).split(Regex("\\s+")).filter { it.isNotBlank() }
    if (words.isEmpty()) return true
    val hay = norm(listOfNotNull(name, profile?.studentId, profile?.email).joinToString(" "))
    return words.all { it in hay }
}
