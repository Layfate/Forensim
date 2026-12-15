package com.forensim.app.feature.professor

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.background
import com.forensim.app.core.designsystem.colors
import com.forensim.app.core.designsystem.outOf
import com.forensim.app.core.designsystem.NavMotion
import androidx.navigation.NavDestination.Companion.hierarchy

import androidx.compose.ui.res.stringResource
import com.forensim.app.R
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import com.forensim.app.core.designsystem.SuccessToastHost
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.outlined._3dRotation
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import com.forensim.app.core.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.forensim.app.core.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.forensim.app.AppContainer
import com.forensim.app.core.data.QuizDraftQuestion
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.DashboardStats
import com.forensim.app.core.designsystem.FeaturePanel
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.IconTile
import com.forensim.app.core.designsystem.Load
import com.forensim.app.core.designsystem.LoadContent
import com.forensim.app.core.designsystem.LocalReducedMotion
import com.forensim.app.core.designsystem.Motion
import com.forensim.app.core.designsystem.PageIntro
import com.forensim.app.core.designsystem.ProgressRow
import com.forensim.app.core.designsystem.ScreenScaffold
import com.forensim.app.core.designsystem.SectionHeader
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.StatusChip
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.core.designsystem.WorkspaceDestination
import com.forensim.app.core.designsystem.WorkspaceList
import com.forensim.app.core.designsystem.WorkspaceScaffold
import com.forensim.app.core.designsystem.pct
import com.forensim.app.core.model.Course
import com.forensim.app.core.model.CourseClass
import com.forensim.app.core.model.Enrollment
import com.forensim.app.core.model.LearningModule
import com.forensim.app.core.model.Lesson
import com.forensim.app.core.model.LessonProgress
import com.forensim.app.core.model.Profile
import com.forensim.app.core.model.Quiz
import com.forensim.app.core.model.QuizAttempt
import com.forensim.app.core.model.SimulationAttempt
import com.forensim.app.core.model.UserAccount
import com.forensim.app.core.network.ApiException
import com.forensim.app.feature.ar.ArHubScreen
import com.forensim.app.feature.ar.EvidenceViewerScreen
import com.forensim.app.feature.lms.LessonScreen
import com.forensim.app.feature.settings.ControlSettingsScreen
import androidx.compose.material.icons.filled.ViewInAr
import com.forensim.app.feature.simulation.ScenarioListScreen
import com.forensim.app.feature.simulation.SimulationSessionScreen
import com.forensim.app.feature.student.ArRoute
import com.forensim.app.feature.student.ControlsRoute
import com.forensim.app.feature.student.EvidenceViewerRoute
import com.forensim.app.feature.student.ArCameraRoute
import com.forensim.app.feature.student.ScanEvidenceRoute
import com.forensim.app.feature.student.LessonRoute
import com.forensim.app.feature.student.SimSessionRoute
import com.forensim.app.feature.student.SimulateRoute
import com.forensim.app.feature.student.SettingsRoute
import com.forensim.app.feature.student.AccountRoute
import com.forensim.app.feature.settings.SettingsScreen
import com.forensim.app.feature.student.TutorRoute
import com.forensim.app.feature.student.navigateTopLevel
import com.forensim.app.feature.tutor.AssistantCard
import com.forensim.app.feature.tutor.TutorScreen
import com.forensim.app.ui.appViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

// ----------------------------------------------------------------------------- data

data class TeachingData(
    val courses: List<Course>,
    val classes: List<CourseClass>,
    val roster: Map<String, List<Enrollment>>,
    val profiles: Map<String, Profile>,
    val modules: List<LearningModule>,
    val lessons: List<Lesson>,
    val quizzes: List<Quiz>,
    val quizAttempts: List<QuizAttempt>,
    val simAttempts: List<SimulationAttempt>,
    val progress: List<LessonProgress>,
    /** The seven subjects, with this professor's class for each (if opened). */
    val subjects: List<com.forensim.app.core.model.Subject> = emptyList(),
    val lessonUnlocks: Set<com.forensim.app.core.model.LessonUnlock> = emptySet(),
    val quizUnlocks: Set<com.forensim.app.core.model.QuizUnlock> = emptySet(),
    /** Built-in quizzes the professor removed from a class (same class/quiz pair shape as unlocks). */
    val hiddenQuizzes: Set<com.forensim.app.core.model.QuizUnlock> = emptySet(),
) {
    /** Approved students only; pending join requests are listed separately. */
    val students: List<String> get() = roster.values.flatten().filter { it.status == "active" }.map { it.studentId }.distinct()
    fun activeRoster(k: CourseClass) = roster[k.id].orEmpty().filter { it.status == "active" }
    fun pendingOf(k: CourseClass) = roster[k.id].orEmpty().filter { it.status == "pending" }
    fun name(id: String) = profiles[id]?.fullName?.ifBlank { null } ?: profiles[id]?.email ?: id.take(8)

    /** Subjects this professor teaches (one or more classes each). */
    val ownModules: List<LearningModule> get() {
        val ids = classes.mapNotNull { it.moduleId }.toSet()
        return modules.filter { it.id in ids }.sortedBy { it.position }
    }

    fun classById(id: String) = classes.firstOrNull { it.id == id }
    fun moduleOf(k: CourseClass) = modules.firstOrNull { it.id == k.moduleId }
    fun lessonsOf(k: CourseClass) = lessons.filter { it.moduleId == k.moduleId && it.published }.sortedBy { it.position }
    fun isUnlocked(k: CourseClass, l: Lesson) = com.forensim.app.core.model.LessonUnlock(k.id, l.id) in lessonUnlocks
    /** Professor-made quizzes assigned to this class (made here or shared from another class). */
    fun classQuizzes(k: CourseClass) = quizzes.filter { it.classId != null && it.isInClass(k.id) }
        .sortedByDescending { it.createdAt.orEmpty() }
    /** Built-in quizzes of the subject, which the professor can unlock for the class. */
    fun sharedQuizzes(k: CourseClass) = allSharedQuizzes(k).filterNot { isQuizHidden(k, it) }
    /** Built-in quizzes removed from this class, which can be put back. */
    fun removedQuizzes(k: CourseClass) = allSharedQuizzes(k).filter { isQuizHidden(k, it) }
    private fun allSharedQuizzes(k: CourseClass) = quizzes.filter { it.classId == null && it.moduleId == k.moduleId }
    fun isQuizHidden(k: CourseClass, q: Quiz) = com.forensim.app.core.model.QuizUnlock(k.id, q.id) in hiddenQuizzes
    fun isQuizUnlocked(k: CourseClass, q: Quiz) = com.forensim.app.core.model.QuizUnlock(k.id, q.id) in quizUnlocks
    /** Classes sorted by subject number, then section. */
    val sortedClasses: List<CourseClass> get() = classes.sortedWith(compareBy({ k -> moduleOf(k)?.position ?: 99 }, { it.name.lowercase() }))
    /** "Forensic Photography · 4A" style label used in pickers. */
    fun classLabel(k: CourseClass): String = k.name.ifBlank { moduleOf(k)?.title ?: "Class" }
}

class ProfessorViewModel(private val c: AppContainer) : ViewModel() {
    var state by mutableStateOf<Load<TeachingData>>(Load.Loading); private set
    var message by mutableStateOf<String?>(null)
    /** Success message shown at the top of every professor screen (quiz published, PDF uploaded). */
    var toast by mutableStateOf<com.forensim.app.core.designsystem.ToastData?>(null)
    /** Quiz the toast's "View" opens. */
    var toastQuizId by mutableStateOf<String?>(null)
    /** Students' quiz submissions in this professor's classes, newest first (bell on Home). */
    var notifications by mutableStateOf<List<com.forensim.app.core.model.AppNotification>>(emptyList()); private set
    val unreadNotifications: Int get() = notifications.count { it.unread }

    private suspend fun refreshNotificationsNow() {
        runCatching { c.learning.notifications(50) }.onSuccess { list ->
            val requests = { l: List<com.forensim.app.core.model.AppNotification> ->
                l.filter { it.kind == "join_request" }.map { it.id to it.createdAt }.toSet() }
            val changed = requests(list) != requests(notifications)
            val first = notifications.isEmpty() && list.isNotEmpty()
            notifications = list
            // A new join request: reload classes so it shows on Home and in the class's Students tab.
            if (changed && !first && state is Load.Ready) load()
        }
    }
    fun refreshNotifications() { viewModelScope.launch { refreshNotificationsNow() } }

    /** Marks notifications read on screen at once; the server catches up behind. */
    fun markNotificationsRead(ids: Collection<Long>? = null) {
        val now = java.time.OffsetDateTime.now().toString()
        notifications = notifications.map { if (it.unread && (ids == null || it.id in ids)) it.copy(readAt = now) else it }
        viewModelScope.launch { runCatching { c.learning.markNotificationsRead(ids) } }
    }

    /** Live: a submission adds or updates a row; the socket tells us at once, a slow poll covers drops. */
    private fun watchNotifications() {
        viewModelScope.launch {
            refreshNotificationsNow()
            launch {
                while (true) {
                    runCatching { c.learning.notificationChanges().collect { refreshNotificationsNow() } }
                    kotlinx.coroutines.delay(5_000)
                }
            }
            while (true) {
                kotlinx.coroutines.delay(60_000)
                refreshNotificationsNow()
            }
        }
    }

    /** Admin announcement (system_settings.system_notice), shown on Home; null when blank. */
    var notice by mutableStateOf<String?>(null); private set
    /** The quiz just published: listed first and outlined for a moment on the class page. */
    var highlightQuizId by mutableStateOf<String?>(null)
    var publishing by mutableStateOf(false); private set
    var publishError by mutableStateOf<String?>(null)

    init { load(); watchNotifications() }

    private var loadJob: kotlinx.coroutines.Job? = null

    fun load() {
        // A newer load replaces one still running, so quick actions don't stack up full reloads.
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            // From an error page ("Try again"), show the loading state so the tap visibly does something.
            if (state is Load.Error) state = Load.Loading
            state = try { kotlinx.coroutines.coroutineScope {
                // Requests that don't depend on the class list start straight away.
                val courses = async { c.staff.courses() }
                val modules = async { c.learning.modules().value }
                val lessons = async { c.learning.lessons().value }
                val quizzes = async { c.learning.quizzes() }
                val qa = async { c.staff.quizAttempts() }
                val sa = async { c.staff.simulationAttempts() }
                val subjects = async { runCatching { c.staff.subjects() }.getOrDefault(emptyList()) }
                launch { notice = c.learning.systemNotice() }
                val classes = c.staff.classes()
                val classIds = classes.map { it.id }
                val lu = async { c.staff.lessonUnlocks(classIds).toSet() }
                val qu = async { c.staff.quizUnlocks(classIds).toSet() }
                val hq = async { c.staff.hiddenQuizzes(classIds).toSet() }
                // Every class's roster in one request (was one request per class, one after another).
                val all = c.staff.enrollments(classIds).groupBy { it.classId }
                val roster = classIds.associateWith { all[it].orEmpty() }
                val ids = roster.values.flatten().map { it.studentId }.toSet()
                val profiles = async { c.staff.profiles(ids).associateBy { it.id } }
                val pr = async { c.staff.lessonProgress(ids) }
                Load.Ready(TeachingData(courses.await(), classes, roster, profiles.await(), modules.await().sortedBy { it.position },
                    lessons.await(), quizzes.await(), qa.await().filter { it.studentId in ids },
                    sa.await().filter { it.studentId in ids }, pr.await(), subjects.await(), lu.await(), qu.await(), hq.await())) }
            } catch (e: ApiException) {
                Load.Error(e.message)
            }
        }
    }

    /** Actions running now (by their success message), so a double tap doesn't send one twice. */
    private val running = mutableSetOf<String>()

    private fun act(success: String, block: suspend () -> Unit) {
        if (!running.add(success)) return
        viewModelScope.launch {
            try {
                message = try { block(); load(); success } catch (e: ApiException) { e.message }
            } finally {
                running.remove(success)
            }
        }
    }

    fun setPublished(m: LearningModule, on: Boolean) = act(if (on) "Published ${m.title}" else "Hid ${m.title}") { c.staff.setModulePublished(m.id, on) }
    fun setLessonPublished(l: Lesson, on: Boolean) = act(if (on) "\"${l.title}\" is visible to students" else "\"${l.title}\" is hidden") { c.staff.setLessonPublished(l.id, on) }
    fun setQuizPublished(q: Quiz, on: Boolean) = act(if (on) "\"${q.title}\" is open to students" else "\"${q.title}\" is hidden") { c.staff.setQuizPublished(q.id, on) }
    fun approve(l: Lesson) = act("Approved \"${l.title}\"") { c.staff.approveLesson(l.id) }
    /** Answer visibility switches the moment it is tapped; the server call runs behind and a failure switches it back. */
    fun setPolicy(q: Quiz, p: String) {
        val before = q.reviewPolicy
        if (before == p) return
        fun put(policy: String) = edit { d -> d.copy(quizzes = d.quizzes.map { if (it.id == q.id) it.copy(reviewPolicy = policy) else it }) }
        put(p)
        viewModelScope.launch {
            message = try {
                c.staff.setReviewPolicy(q.id, p)
                "Answer visibility updated"
            } catch (e: ApiException) {
                put(before)
                e.message
            }
        }
    }
    /** Changes when a quiz opens and closes; the list updates once the server accepts it. */
    fun setQuizSchedule(q: Quiz, opensAt: java.time.Instant?, closesAt: java.time.Instant?, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            message = try {
                val saved = c.staff.setQuizSchedule(q.id, opensAt, closesAt)
                edit { d -> d.copy(quizzes = d.quizzes.map { if (it.id == q.id) it.copy(availableFrom = saved.availableFrom, availableUntil = saved.availableUntil) else it }) }
                onDone()
                "Quiz schedule updated"
            } catch (e: ApiException) {
                e.message
            }
        }
    }
    fun release(a: SimulationAttempt, on: Boolean) = act(if (on) "Feedback released" else "Feedback hidden") { c.staff.releaseSimulationFeedback(a.id, on) }
    // Class settings switches flip the moment they are tapped, like the lock/unlock switches below:
    // the class is updated in place, the server call runs behind, and a failure flips it back.
    fun setAnyoneCanJoin(k: CourseClass, on: Boolean) = classChange(k.id, { it.copy(requireApproval = !on) },
        if (on) "Anyone with the code can join" else "New students need your approval") { c.staff.setRequireApproval(k.id, !on) }

    private fun classChange(classId: String, change: (CourseClass) -> CourseClass, success: String, call: suspend () -> Unit) {
        val before = (state as? Load.Ready)?.data?.classes?.firstOrNull { it.id == classId } ?: return
        fun put(f: (CourseClass) -> CourseClass) = edit { d -> d.copy(classes = d.classes.map { if (it.id == classId) f(it) else it }) }
        put(change)
        viewModelScope.launch {
            message = try {
                call()
                success
            } catch (e: ApiException) {
                put { now -> change(before).let { wanted -> if (now == wanted) before else now } }
                e.message
            }
        }
    }
    /** Join requests being approved or declined right now ("classId:studentId", or "classId:*" for all). */
    val reviewing = androidx.compose.runtime.mutableStateListOf<String>()

    fun reviewJoin(k: CourseClass, studentId: String?, approve: Boolean) {
        val key = "${k.id}:${studentId ?: "*"}"
        // One decision per request: ignore repeat taps, and single taps while "all" is running.
        if (key in reviewing || "${k.id}:*" in reviewing) return
        val before = (state as? Load.Ready)?.data?.roster?.get(k.id) ?: return
        fun hit(e: Enrollment) = e.status == "pending" && (studentId == null || e.studentId == studentId)
        val after = if (approve) before.map { if (hit(it)) it.copy(status = "active") else it } else before.filterNot(::hit)
        if (after == before) return
        reviewing.add(key)
        edit { d -> d.copy(roster = d.roster + (k.id to after)) }
        viewModelScope.launch {
            message = try {
                c.staff.reviewJoin(k.id, studentId, approve)
                load() // quiet refresh in the background; the list already shows the result
                when {
                    studentId == null && approve -> "All requests approved"
                    studentId == null -> "All requests declined"
                    approve -> "${(state as? Load.Ready)?.data?.name(studentId) ?: "Student"} approved"
                    else -> "Request declined"
                }
            } catch (e: ApiException) {
                // Put the requests back as they were (keeping anything else that changed since).
                edit { d -> d.copy(roster = d.roster + (k.id to before)) }
                if (e.isNetwork) "Not saved: you're offline. The request is still waiting." else e.message
            } finally {
                reviewing.remove(key)
            }
        }
    }
    fun removeStudent(k: CourseClass, studentId: String) {
        val name = (state as? Load.Ready)?.data?.name(studentId) ?: "Student"
        val key = "remove:${k.id}:$studentId"
        if (!running.add(key)) return
        viewModelScope.launch {
            message = try {
                c.staff.removeStudent(k.id, studentId)
                load()
                toastQuizId = null
                toast = com.forensim.app.core.designsystem.ToastData("Student removed",
                    "$name was removed from ${k.name}. They've been notified, and their past results are kept.")
                null
            } catch (e: ApiException) {
                if (e.code == "PGRST202" || e.status == 404) "Removing students needs a server update first." else e.message
            } finally {
                running.remove(key)
            }
        }
    }

    // ---------------------------------------------------------------- class color and cover
    // Both live on the class row, so the student's class card shows them too.
    fun setClassColor(k: CourseClass, color: com.forensim.app.feature.classes.ClassColor) =
        classChange(k.id, { it.copy(color = color.key) }, "Class color updated") { c.staff.setClassColor(k.id, color.key) }

    /** Class whose cover photo is uploading or being removed. */
    var coverBusy by mutableStateOf<String?>(null); private set

    fun uploadClassCover(context: android.content.Context, k: CourseClass, uri: android.net.Uri) {
        if (coverBusy != null) return
        coverBusy = k.id
        viewModelScope.launch {
            message = try {
                val jpeg = com.forensim.app.feature.classes.ClassCovers.prepareCover(context, uri)
                val path = c.staff.uploadClassCover(k.id, jpeg, oldPath = currentClass(k.id)?.coverPath)
                com.forensim.app.feature.classes.ClassCovers.prime(context, path, jpeg)
                edit { d -> d.copy(classes = d.classes.map { if (it.id == k.id) it.copy(coverPath = path) else it }) }
                "Cover photo updated"
            } catch (e: ApiException) {
                e.message
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("ClassCovers", "Cover upload failed", e)
                "Couldn't use that image. Try another photo."
            } finally {
                coverBusy = null
            }
        }
    }

    fun removeClassCover(k: CourseClass) {
        if (coverBusy != null) return
        coverBusy = k.id
        viewModelScope.launch {
            message = try {
                c.staff.removeClassCover(k.id, currentClass(k.id)?.coverPath)
                edit { d -> d.copy(classes = d.classes.map { if (it.id == k.id) it.copy(coverPath = null) else it }) }
                "Cover photo removed"
            } catch (e: ApiException) {
                e.message
            } finally {
                coverBusy = null
            }
        }
    }

    private fun currentClass(id: String) = (state as? Load.Ready)?.data?.classes?.firstOrNull { it.id == id }

    /**
     * Class colors used to be saved only on the professor's phone. Copies any such color to the
     * server once (when the class has none there yet), so students see it, then forgets it.
     */
    fun migrateLocalClassColors(context: android.content.Context) {
        val classes = (state as? Load.Ready)?.data?.classes ?: return
        viewModelScope.launch {
            val local = runCatching { com.forensim.app.feature.classes.LegacyClassColors.read(context) }.getOrDefault(emptyMap())
            for (k in classes) {
                val color = local[k.id] ?: continue
                try {
                    if (k.color == null && color.key != null) {
                        c.staff.setClassColor(k.id, color.key)
                        edit { d -> d.copy(classes = d.classes.map { if (it.id == k.id) it.copy(color = color.key) else it }) }
                    }
                    com.forensim.app.feature.classes.LegacyClassColors.forget(context, k.id)
                } catch (_: ApiException) {
                    // Offline or not allowed: keep the local color and try again next time.
                }
            }
        }
    }

    fun setJoinOpen(k: CourseClass, on: Boolean) = classChange(k.id, { it.copy(joinOpen = on) },
        if (on) "Students can join with the code" else "Joining is closed") { c.staff.setJoinOpen(k.id, on) }

    // ---------------------------------------------------------------- subject classes
    var creatingClass by mutableStateOf(false); private set
    var createClassError by mutableStateOf<String?>(null)

    fun createClass(subject: com.forensim.app.core.model.Subject, section: String, term: String, onCreated: (CourseClass) -> Unit) {
        if (creatingClass) return
        creatingClass = true; createClassError = null
        viewModelScope.launch {
            try {
                val k = c.staff.createClass(subject.moduleId, section, term)
                load(); onCreated(k)
            } catch (e: ApiException) {
                createClassError = e.message
            } finally {
                creatingClass = false
            }
        }
    }

    fun deleteClass(k: CourseClass, onDone: () -> Unit) = viewModelScope.launch {
        message = try { c.staff.deleteClass(k.id); load(); onDone(); "Deleted ${k.name}" } catch (e: ApiException) { e.message }
    }

    // ---------------------------------------------------------------- lock / unlock (optimistic)
    // Switches flip the moment they are tapped; the server call runs behind, then only the unlock
    // tables are re-read (not the whole dashboard). A failure puts the previous state back.

    /** Class whose "Unlock all / Lock all" is in flight (button shows progress, ignores repeat taps). */
    var bulkUnlocking by mutableStateOf<String?>(null); private set

    private fun edit(f: (TeachingData) -> TeachingData) {
        (state as? Load.Ready)?.let { state = it.copy(data = f(it.data)) }
    }

    private fun unlockChange(optimistic: (TeachingData) -> TeachingData, success: String, call: suspend () -> Unit, after: () -> Unit = {}) {
        val before = (state as? Load.Ready)?.data ?: return
        edit(optimistic)
        viewModelScope.launch {
            message = try {
                call()
                refreshUnlocks()
                success
            } catch (e: ApiException) {
                edit { it.copy(lessonUnlocks = before.lessonUnlocks, quizUnlocks = before.quizUnlocks) }
                e.message
            } finally {
                after()
            }
        }
    }

    private suspend fun refreshUnlocks() {
        val ids = (state as? Load.Ready)?.data?.classes?.map { it.id } ?: return
        val lu = c.staff.lessonUnlocks(ids).toSet()
        val qu = c.staff.quizUnlocks(ids).toSet()
        edit { it.copy(lessonUnlocks = lu, quizUnlocks = qu) }
    }

    fun setLessonUnlocked(k: CourseClass, l: Lesson, on: Boolean) {
        val key = com.forensim.app.core.model.LessonUnlock(k.id, l.id)
        unlockChange({ d -> d.copy(lessonUnlocks = if (on) d.lessonUnlocks + key else d.lessonUnlocks - key) },
            if (on) "\"${l.title}\" unlocked" else "\"${l.title}\" locked",
            { c.staff.setLessonUnlocked(k.id, l.id, on) })
    }

    fun setAllUnlocked(k: CourseClass, on: Boolean) {
        if (bulkUnlocking == k.id) return
        bulkUnlocking = k.id
        unlockChange({ d ->
            val others = d.lessonUnlocks.filterNot { it.classId == k.id }.toSet()
            d.copy(lessonUnlocks = if (on) others + d.lessonsOf(k).map { com.forensim.app.core.model.LessonUnlock(k.id, it.id) } else others)
        }, if (on) "All lessons unlocked" else "All lessons locked",
            { c.staff.setAllLessonsUnlocked(k.id, on) }, after = { bulkUnlocking = null })
    }

    fun setQuizUnlocked(k: CourseClass, q: Quiz, on: Boolean) {
        val key = com.forensim.app.core.model.QuizUnlock(k.id, q.id)
        unlockChange({ d -> d.copy(quizUnlocks = if (on) d.quizUnlocks + key else d.quizUnlocks - key) },
            if (on) "\"${q.title}\" unlocked" else "\"${q.title}\" locked",
            { c.staff.setQuizUnlocked(k.id, q.id, on) })
    }

    // ---------------------------------------------------------------- deleting quizzes (optimistic)
    // The quiz leaves the list at once; a failure (or a server without the delete-quizzes
    // migration) puts it back.

    private fun quizRemoval(optimistic: (TeachingData) -> TeachingData, success: String, call: suspend () -> Unit) {
        val before = (state as? Load.Ready)?.data ?: return
        edit(optimistic)
        viewModelScope.launch {
            message = try {
                call()
                success
            } catch (e: ApiException) {
                edit { it.copy(quizzes = before.quizzes, quizUnlocks = before.quizUnlocks, hiddenQuizzes = before.hiddenQuizzes) }
                if (e.code == "PGRST202" || e.status == 404) "Deleting quizzes needs a server update first." else e.message
            }
        }
    }

    /** Deletes a quiz the professor made in [k], with its questions and results. */
    fun deleteQuiz(q: Quiz) = quizRemoval({ d -> d.copy(quizzes = d.quizzes.filterNot { it.id == q.id }) },
        "Deleted \"${q.title}\"") { c.staff.deleteQuiz(q.id) }

    /** Removes a built-in quiz from [k] only (it stays in other classes), or puts it back. */
    fun setQuizHidden(k: CourseClass, q: Quiz, hidden: Boolean) {
        val key = com.forensim.app.core.model.QuizUnlock(k.id, q.id)
        quizRemoval({ d ->
            d.copy(hiddenQuizzes = if (hidden) d.hiddenQuizzes + key else d.hiddenQuizzes - key,
                quizUnlocks = if (hidden) d.quizUnlocks - key else d.quizUnlocks)
        }, if (hidden) "Removed \"${q.title}\" from ${k.name}" else "\"${q.title}\" is back (locked)") {
            c.staff.setQuizHidden(k.id, q.id, hidden)
        }
    }

    fun uploadPdf(k: CourseClass, title: String, minutes: Int, pdf: ByteArray, onDone: () -> Unit) {
        if (publishing) return
        publishing = true; publishError = null
        viewModelScope.launch {
            try {
                val moduleId = k.moduleId ?: throw ApiException(400, "This class has no subject.")
                c.staff.uploadPdfLesson(moduleId, title.trim(), minutes, pdf, classId = k.id)
                toastQuizId = null
                toast = com.forensim.app.core.designsystem.ToastData("PDF lesson uploaded", "\"${title.trim()}\" is unlocked for ${k.name}.")
                load(); onDone()
            } catch (e: ApiException) {
                publishError = e.message
            } finally {
                publishing = false
            }
        }
    }

    // ---------------------------------------------------------------- AI quiz drafts
    var generating by mutableStateOf(false); private set
    var generateError by mutableStateOf<String?>(null)
    /** Questions drafted on the AI page, waiting to be added to the quiz on Create quiz. */
    var aiDraft by mutableStateOf<com.forensim.app.core.data.GeneratedQuiz?>(null)

    /** Reports an AI quiz draft (Google Play AI-Generated Content policy); [onDone] gets a message to show. */
    fun reportAiDraft(reason: String, details: String, excerpt: String, onDone: (String) -> Unit) {
        viewModelScope.launch {
            onDone(try {
                c.reports.report(kind = "ai_quiz", reason = reason, details = details, excerpt = excerpt)
                "Thanks. The AI draft was reported for review."
            } catch (e: com.forensim.app.core.network.ApiException) {
                if (e.isNetwork) "Report not sent: you're offline." else e.message
            })
        }
    }

    /** Drafts questions with AI from a topic and/or extracted PDF text; [onResult] fills the editor. */
    fun generateQuiz(topic: String?, sourceText: String?, mix: com.forensim.app.core.data.QuestionMix, difficulty: String,
                     onResult: (com.forensim.app.core.data.GeneratedQuiz) -> Unit) {
        if (generating) return
        generating = true; generateError = null
        viewModelScope.launch {
            try {
                val draft = c.staff.generateQuizDraft(topic, sourceText, mix, difficulty)
                if (draft.questions.isEmpty()) generateError = "The AI didn't return any usable questions. Try again."
                else onResult(draft)
            } catch (e: ApiException) {
                generateError = e.message
            } finally {
                generating = false
            }
        }
    }

    /**
     * Publishes a quiz to [k] (its home class) and also assigns it to [alsoIn], so the professor
     * writes it once for every section that should take it.
     */
    fun createQuiz(
        k: CourseClass, alsoIn: List<CourseClass>, title: String, graded: Boolean, minutes: Int?,
        opensAt: java.time.Instant?, closesAt: java.time.Instant?, questions: List<QuizDraftQuestion>, onDone: () -> Unit,
    ) {
        if (publishing) return
        publishing = true; publishError = null
        viewModelScope.launch {
            try {
                val moduleId = k.moduleId ?: throw ApiException(400, "This class has no subject.")
                val quiz = c.staff.createQuiz(moduleId, title.trim(), graded, minutes, opensAt, closesAt, questions, classId = k.id)
                val extra = alsoIn.filter { it.id != k.id }
                val sharedOk = extra.isEmpty() || try {
                    c.staff.setQuizClasses(quiz.id, listOf(k.id) + extra.map { it.id }); true
                } catch (e: ApiException) {
                    message = "The quiz is in ${k.name}, but it couldn't be added to the other classes: ${e.message}. Add them from the quiz page."
                    false
                }
                val where = if (sharedOk && extra.isNotEmpty()) (listOf(k) + extra).joinToString(", ") { it.name.substringAfter(" · ") }
                    else k.name
                toastQuizId = quiz.id
                highlightQuizId = quiz.id
                toast = com.forensim.app.core.designsystem.ToastData(
                    title = if (graded) "Graded quiz published" else "Practice quiz published",
                    body = if (opensAt != null && opensAt.isAfter(java.time.Instant.now())) "\"${title.trim()}\" is scheduled in $where. Students were notified."
                        else "\"${title.trim()}\" is now open in $where. Students were notified.",
                    actionLabel = "View",
                )
                load(); onDone()
            } catch (e: ApiException) {
                publishError = e.message
            } finally {
                publishing = false
            }
        }
    }

    /** Assigns a quiz to exactly [classIds]; the list updates in place once the server accepts it. */
    fun setQuizClasses(q: Quiz, classIds: Set<String>, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            message = try {
                c.staff.setQuizClasses(q.id, classIds)
                val home = if (q.classId in classIds) q.classId else classIds.first()
                edit { d -> d.copy(quizzes = d.quizzes.map {
                    if (it.id == q.id) it.copy(classId = home, assignments = classIds.map { com.forensim.app.core.model.QuizClassRef(it) }) else it
                }) }
                onDone()
                "\"${q.title}\" is now in ${classIds.size} class${if (classIds.size == 1) "" else "es"}"
            } catch (e: ApiException) {
                e.message
            }
        }
    }
}

// ----------------------------------------------------------------------------- navigation

@Serializable data object ProfHomeRoute
@Serializable data object ProfClassesRoute
@Serializable data object ProfProfileRoute
@Serializable data class ProfClassRoute(val classId: String, val showStudents: Boolean = false)
@Serializable data class ProfQuizRoute(val quizId: String)
@Serializable data class ProfStudentRoute(val classId: String, val studentId: String)
@Serializable data class UploadPdfRoute(val classId: String? = null)
@Serializable data class CreateQuizRoute(val classId: String? = null)
@Serializable data class AiQuizRoute(val classId: String? = null)
@Serializable data object CaseBuilderRoute
@Serializable data object ProfReportsRoute
@Serializable data class CaseDetailRoute(val caseId: String)

private data class ProfTab(
    @androidx.annotation.StringRes val label: Int,
    val route: Any,
    val selected: ImageVector,
    val unselected: ImageVector,
    val prominent: Boolean = false,
    val matches: (NavDestination) -> Boolean,
)

private val profTabs = listOf(
    ProfTab(R.string.nav_home, ProfHomeRoute, Icons.Filled.Home, Icons.Outlined.Home) { it.hasRoute(ProfHomeRoute::class) },
    ProfTab(R.string.nav_classes, ProfClassesRoute, Icons.Filled.Groups, Icons.Outlined.Groups) { it.hasRoute(ProfClassesRoute::class) },
    ProfTab(R.string.nav_simulate, SimulateRoute, com.forensim.app.core.designsystem.Rotate3dIcon, com.forensim.app.core.designsystem.Rotate3dIcon, prominent = true) { it.hasRoute(SimulateRoute::class) },
    ProfTab(R.string.nav_ar, ArRoute, Icons.Filled.ViewInAr, Icons.Outlined.ViewInAr) { it.hasRoute(ArRoute::class) },
    ProfTab(R.string.nav_profile, ProfProfileRoute, Icons.Filled.AccountCircle, Icons.Outlined.AccountCircle) { it.hasRoute(ProfProfileRoute::class) },
)

@Composable
fun ProfessorApp(user: UserAccount) {
    // Activity-scoped so Home, Classes and the publishing screens share one data set.
    val vm = appViewModel { ProfessorViewModel(it) }
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val destination = entry?.destination
    val showBar = destination != null && profTabs.any { tab -> destination.hierarchy.any(tab.matches) }
    val reducedMotion = LocalReducedMotion.current
    WorkspaceScaffold(
        destinations = profTabs.map { tab ->
            val selected = destination?.hierarchy?.any(tab.matches) == true
            val label = stringResource(tab.label)
            WorkspaceDestination(
                label, if (selected) tab.selected else tab.unselected, selected,
                compactLabel = if (tab.route == SimulateRoute) stringResource(R.string.nav_lab) else label,
                prominent = tab.prominent,
                // Each tab's colour suits its icon: home blue, classes green, AR violet, profile amber.
                accent = when (tab.route) {
                    ProfHomeRoute -> com.forensim.app.core.designsystem.Accent.SKY
                    ProfClassesRoute -> com.forensim.app.core.designsystem.Accent.EMERALD
                    ArRoute -> com.forensim.app.core.designsystem.Accent.VIOLET
                    ProfProfileRoute -> com.forensim.app.core.designsystem.Accent.AMBER
                    else -> null
                },
            ) { nav.navigateTopLevel(tab.route) }
        },
        showNavigation = showBar,
    ) {
      androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
        NavHost(
            nav,
            startDestination = ProfHomeRoute,
            // Shared-axis slide for push/pop, fade-through between tabs (see NavMotion).
            enterTransition = { if (reducedMotion || initialState.destination.hasSurfaceView() || targetState.destination.hasSurfaceView()) EnterTransition.None else NavMotion.enter(profTabs.any { t -> initialState.destination.hierarchy.any(t.matches) } && profTabs.any { t -> targetState.destination.hierarchy.any(t.matches) }) },
            exitTransition = { if (reducedMotion || initialState.destination.hasSurfaceView() || targetState.destination.hasSurfaceView()) ExitTransition.None else NavMotion.exit(profTabs.any { t -> initialState.destination.hierarchy.any(t.matches) } && profTabs.any { t -> targetState.destination.hierarchy.any(t.matches) }) },
            popEnterTransition = { if (reducedMotion || initialState.destination.hasSurfaceView() || targetState.destination.hasSurfaceView()) EnterTransition.None else NavMotion.popEnter(profTabs.any { t -> initialState.destination.hierarchy.any(t.matches) } && profTabs.any { t -> targetState.destination.hierarchy.any(t.matches) }) },
            popExitTransition = { if (reducedMotion || initialState.destination.hasSurfaceView() || targetState.destination.hasSurfaceView()) ExitTransition.None else NavMotion.popExit(profTabs.any { t -> initialState.destination.hierarchy.any(t.matches) } && profTabs.any { t -> targetState.destination.hierarchy.any(t.matches) }) },
        ) {
            composable<ProfHomeRoute> {
                ProfessorHome(
                    user, vm,
                    openTutor = { nav.navigate(TutorRoute()) },
                    openUpload = { vm.publishError = null; nav.navigate(UploadPdfRoute()) },
                    openQuizBuilder = { vm.publishError = null; nav.navigate(CreateQuizRoute()) },
                    openClasses = { nav.navigateTopLevel(ProfClassesRoute) },
                    openProfile = { nav.navigateTopLevel(ProfProfileRoute) },
                    openCaseBuilder = { nav.navigate(CaseBuilderRoute) },
                    openQuiz = { nav.navigate(ProfQuizRoute(it)) },
                    openClassRequests = { nav.navigate(ProfClassRoute(it, showStudents = true)) },
                )
            }
            composable<ProfClassesRoute> { ProfessorClasses(vm, openClass = { nav.navigate(ProfClassRoute(it)) }) }
            composable<ProfClassRoute> { back ->
                val route = back.toRoute<ProfClassRoute>()
                ProfessorClassDetail(
                    vm, route.classId, startOnStudents = route.showStudents,
                    onBack = { nav.popBackStack() },
                    openLesson = { nav.navigate(LessonRoute(it)) },
                    openQuizBuilder = { id -> vm.publishError = null; nav.navigate(CreateQuizRoute(id)) },
                    openQuiz = { nav.navigate(ProfQuizRoute(it)) },
                    openUpload = { id -> vm.publishError = null; nav.navigate(UploadPdfRoute(id)) },
                    openChat = { id, title -> nav.navigate(com.forensim.app.feature.student.ClassChatRoute(id, title)) },
                    openStudent = { classId, studentId -> nav.navigate(ProfStudentRoute(classId, studentId)) },
                )
            }
            composable<ProfStudentRoute> { back ->
                val r = back.toRoute<ProfStudentRoute>()
                StudentPerformanceScreen(vm, r.classId, r.studentId, onBack = { nav.popBackStack() }, openQuiz = { nav.navigate(ProfQuizRoute(it)) })
            }
            composable<ProfQuizRoute> { back ->
                ProfessorQuizDetail(vm, back.toRoute<ProfQuizRoute>().quizId, onBack = { nav.popBackStack() })
            }
            composable<com.forensim.app.feature.student.ClassChatRoute> { back ->
                val r = back.toRoute<com.forensim.app.feature.student.ClassChatRoute>()
                com.forensim.app.core.designsystem.RequiresConnection(r.title, androidx.compose.ui.res.stringResource(com.forensim.app.R.string.offline_chat), onBack = { nav.popBackStack() }) {
                    com.forensim.app.feature.classes.ClassChatScreen(r.classId, r.title, canModerate = true, onBack = { nav.popBackStack() })
                }
            }
            composable<ProfProfileRoute> {
                ProfessorProfileHub(
                    user = user,
                    vm = vm,
                    openClasses = { nav.navigateTopLevel(ProfClassesRoute) },
                    openAssistant = { nav.navigate(TutorRoute()) },
                    openSettings = { nav.navigate(SettingsRoute) },
                    openControls = { nav.navigate(ControlsRoute) },
                    openReports = { nav.navigate(ProfReportsRoute) },
                )
            }
            composable<SettingsRoute> {
                SettingsScreen(user, onBack = { nav.popBackStack() }, openAccount = { nav.navigate(AccountRoute) },
                    openControls = { nav.navigate(ControlsRoute) })
            }
            composable<AccountRoute> { com.forensim.app.feature.settings.AccountScreen(user, onBack = { nav.popBackStack() }) }

            composable<UploadPdfRoute> { back -> UploadPdfScreen(vm, back.toRoute<UploadPdfRoute>().classId, onBack = { nav.popBackStack() }) }
            composable<CreateQuizRoute> { back ->
                CreateQuizScreen(vm, back.toRoute<CreateQuizRoute>().classId, onBack = { nav.popBackStack() },
                    openAiGenerator = { id -> vm.generateError = null; nav.navigate(AiQuizRoute(id)) })
            }
            composable<AiQuizRoute> { back -> AiQuizScreen(vm, back.toRoute<AiQuizRoute>().classId, onBack = { nav.popBackStack() }) }
            composable<TutorRoute> { back ->
                com.forensim.app.core.designsystem.RequiresConnection(androidx.compose.ui.res.stringResource(com.forensim.app.R.string.ai_tutor),
                    androidx.compose.ui.res.stringResource(com.forensim.app.R.string.offline_tutor), onBack = { nav.popBackStack() }) {
                    TutorScreen(back.toRoute<TutorRoute>().moduleTitle, openLesson = { nav.navigate(LessonRoute(it)) }, onBack = { nav.popBackStack() })
                }
            }
            composable<LessonRoute> { back ->
                LessonScreen(back.toRoute<LessonRoute>().lessonId, onBack = { nav.popBackStack() },
                    openTutor = { title -> nav.navigate(TutorRoute(title)) })
            }
            composable<SimulateRoute> {
                ScenarioListScreen(openScenario = { nav.navigate(SimSessionRoute(it)) }, openControls = { nav.navigate(ControlsRoute) },
                    professor = true, openCaseBuilder = { nav.navigate(CaseBuilderRoute) }, openCaseDetail = { nav.navigate(CaseDetailRoute(it)) })
            }
            composable<SimSessionRoute> { back ->
                SimulationSessionScreen(back.toRoute<SimSessionRoute>().scenarioId, user, onExit = { nav.popBackStack() },
                    onOpen = { next -> nav.navigate(SimSessionRoute(next)) { popUpTo<SimSessionRoute> { inclusive = true } } })
            }
            composable<CaseBuilderRoute> {
                CaseBuilderScreen(vm, onBack = { nav.popBackStack() },
                    onCreated = { id -> nav.navigate(CaseDetailRoute(id)) { popUpTo<CaseBuilderRoute> { inclusive = true } } })
            }
            composable<CaseDetailRoute> { back -> CaseDetailScreen(vm, back.toRoute<CaseDetailRoute>().caseId, onBack = { nav.popBackStack() }) }
            composable<ArRoute> {
                ArHubScreen(openViewer = { nav.navigate(EvidenceViewerRoute(it)) }, openCamera = { nav.navigate(ArCameraRoute(it)) },
                    openScan = { nav.navigate(ScanEvidenceRoute) })
            }
            composable<ScanEvidenceRoute> {
                com.forensim.app.feature.ar.ScanEvidenceScreen(onBack = { nav.popBackStack() })
            }
            composable<EvidenceViewerRoute> { back ->
                val type = back.toRoute<EvidenceViewerRoute>().type
                EvidenceViewerScreen(type, onBack = { nav.popBackStack() }, openAr = { nav.navigate(ArCameraRoute(type)) })
            }
            composable<ArCameraRoute> { back ->
                com.forensim.app.feature.ar.ArCameraScreen(back.toRoute<ArCameraRoute>().type, onBack = { nav.popBackStack() })
            }
            composable<ControlsRoute> { ControlSettingsScreen(onBack = { nav.popBackStack() }) }
            composable<ProfReportsRoute> { com.forensim.app.feature.report.ReportReviewScreen(onBack = { nav.popBackStack() }) }
        }
        // "Quiz published" / "PDF uploaded" confirmation, on top of whichever screen comes back.
        SuccessToastHost(vm.toast, onDismiss = { vm.toast = null },
            onAction = { vm.toastQuizId?.let { nav.navigate(ProfQuizRoute(it)) } })
      }
    }
}

private fun NavDestination.hasSurfaceView() = hasRoute(SimSessionRoute::class) || hasRoute(EvidenceViewerRoute::class) || hasRoute(ArCameraRoute::class) ||
    hasRoute(ScanEvidenceRoute::class)

// ----------------------------------------------------------------------------- Home

@Composable
private fun ProfessorHome(
    user: UserAccount,
    vm: ProfessorViewModel,
    openTutor: () -> Unit,
    openUpload: () -> Unit,
    openQuizBuilder: () -> Unit,
    openClasses: () -> Unit,
    openProfile: () -> Unit,
    openCaseBuilder: () -> Unit,
    openQuiz: (String) -> Unit,
    openClassRequests: (String) -> Unit,
) {
    var showNotifications by rememberSaveable { mutableStateOf(false) }
    if (showNotifications) ProfessorNotificationsSheet(vm, onDismiss = { showNotifications = false },
        openQuiz = { showNotifications = false; openQuiz(it) },
        openClassRequests = { showNotifications = false; openClassRequests(it) })
    ScreenScaffold(title = "ForenSim", header = {
        val photo by com.forensim.app.ui.LocalAppContainer.current.profile.avatar.collectAsStateWithLifecycle()
        com.forensim.app.core.designsystem.HomeHeader(
            greeting = com.forensim.app.core.designsystem.headerGreeting(user.fullName),
            title = stringResource(R.string.welcome_back),
            profileName = user.fullName.ifBlank { user.email },
            onProfile = openProfile,
            photo = photo,
            actions = {
                com.forensim.app.feature.student.NotificationBell(vm.unreadNotifications) { showNotifications = true }
            },
        )
    }) { inner ->
        LoadContent(vm.state, vm::load, Modifier.padding(inner)) { d, _ ->
            WorkspaceList(Modifier.padding(inner)) {
                vm.notice?.let { n -> item("notice") { Banner(n, Tone.NEUTRAL, com.forensim.app.core.designsystem.PhIcons.Megaphone) } }
                vm.message?.let { m -> item("feedback") { Banner(m, Tone.PRIMARY) } }
                // A new professor: the first step is a class, so it leads the page.
                if (d.classes.isEmpty()) item("first-class") {
                    com.forensim.app.core.designsystem.FeaturePanel(
                        title = stringResource(R.string.create_first_class),
                        description = stringResource(R.string.create_first_class_body),
                        icon = com.forensim.app.core.designsystem.PhIcons.Exam,
                        actionLabel = stringResource(R.string.create_first_class),
                        onClick = openClasses,
                        compact = true,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                }
                // Join requests waiting in any class: one row per class, tap to review.
                val waiting = d.classes.map { it to d.pendingOf(it) }.filter { it.second.isNotEmpty() }
                if (waiting.isNotEmpty()) item("join-requests") {
                    JoinRequestsCard(waiting.map { (k, p) -> Triple(k.id, d.classLabel(k), p.map { d.name(it.studentId) }) }, openClassRequests)
                    Spacer(Modifier.height(Spacing.sm))
                }
                // Then the newest quiz submissions, grouped by class.
                val recent = recentSubmissions(d)
                if (recent.isNotEmpty()) {
                    item("recent-header") {
                        SectionHeader(stringResource(R.string.recent_submissions))
                        Text(stringResource(R.string.recent_submissions_note), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = Spacing.sm))
                    }
                    recent.forEach { (k, rows) ->
                        item("recent-" + k.id) {
                            RecentSubmissionsCard(d.classLabel(k), rows, d, openQuiz)
                            Spacer(Modifier.height(Spacing.sm))
                        }
                    }
                }
                item("publish") {
                    SectionHeader(stringResource(R.string.publish))
                    // Two tiles side by side when they fit; full width each on a narrow screen or with large text.
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                        if (com.forensim.app.core.designsystem.tight(maxWidth)) {
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                PublishTile(stringResource(R.string.upload_pdf), com.forensim.app.core.designsystem.PhIcons.FilePdf, openUpload, Modifier.fillMaxWidth())
                                PublishTile(stringResource(R.string.new_quiz), com.forensim.app.core.designsystem.PhIcons.Exam, openQuizBuilder, Modifier.fillMaxWidth())
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                PublishTile(stringResource(R.string.upload_pdf), com.forensim.app.core.designsystem.PhIcons.FilePdf, openUpload, Modifier.weight(1f))
                                PublishTile(stringResource(R.string.new_quiz), com.forensim.app.core.designsystem.PhIcons.Exam, openQuizBuilder, Modifier.weight(1f))
                            }
                        }
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    // Full width: a third tile in the row above would squeeze every label.
                    PublishTile("Generate a case", com.forensim.app.core.designsystem.PhIcons.QrCode, openCaseBuilder, Modifier.fillMaxWidth(),
                        subtitle = "A crime scene students open with a code or QR")
                }
                // The Assistant helps with teaching, so it comes after the teaching actions.
                item("assistant") {
                    Spacer(Modifier.height(Spacing.sm))
                    AssistantCard(onClick = openTutor, subtitle = stringResource(R.string.assistant_prof_sub))
                }
                item("stats") {
                    val submitted = d.quizAttempts.filter { it.status == "submitted" }
                    val scored = d.simAttempts.filter { it.status == "scored" }
                    SectionHeader(stringResource(R.string.at_a_glance))
                    DashboardStats(
                        stringResource(R.string.students) to d.students.size.toString(),
                        stringResource(R.string.quizzes) to avgPct(submitted.map { it.score to it.maxScore }),
                        stringResource(R.string.cases) to avgPct(scored.map { it.score to it.maxScore }),
                    )
                }
                // Subject classes live in the Classes tab only, not on the home page.
                insights(d)
            }
        }
    }
}

/**
 * Submitted quiz attempts of the last two weeks, newest first, grouped by the class the student
 * took them in (at most [perClass] each). Classes are ordered by their newest submission.
 */
internal fun recentSubmissions(d: TeachingData, perClass: Int = 4, now: java.time.Instant = java.time.Instant.now()):
    List<Pair<com.forensim.app.core.model.CourseClass, List<QuizAttempt>>> {
    val since = now.minus(java.time.Duration.ofDays(14))
    val quizzes = d.quizzes.associateBy { it.id }
    fun classOf(a: QuizAttempt): com.forensim.app.core.model.CourseClass? {
        val q = quizzes[a.quizId] ?: return null
        val mine = d.classes.filter { k -> d.activeRoster(k).any { it.studentId == a.studentId } }
        return if (q.classId != null) mine.firstOrNull { q.isInClass(it.id) } else mine.firstOrNull { it.moduleId == q.moduleId }
    }
    return d.quizAttempts.asSequence()
        .filter { it.status == "submitted" && it.submittedAt != null }
        .filter { com.forensim.app.core.model.parseTimestamp(it.submittedAt)?.isAfter(since) == true }
        .sortedByDescending { com.forensim.app.core.model.parseTimestamp(it.submittedAt) }
        .mapNotNull { a -> classOf(a)?.let { it to a } }
        .groupBy({ it.first.id }, { it })
        .values.map { rows -> rows.first().first to rows.map { it.second }.take(perClass) }
}

/** One class's newest submissions: student, quiz, score, when. Tap a row to open the quiz's results. */
@Composable
private fun RecentSubmissionsCard(classLabel: String, rows: List<QuizAttempt>, d: TeachingData, openQuiz: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    ForensimCard(contentPadding = PaddingValues(vertical = Spacing.sm)) {
        Text(classLabel, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = Spacing.md, vertical = 4.dp)
            .semantics { heading() })
        rows.forEach { a ->
            val quiz = d.quizzes.firstOrNull { it.id == a.quizId }
            Row(
                Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { openQuiz(a.quizId) }
                    .padding(horizontal = Spacing.md, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(d.name(a.studentId), style = MaterialTheme.typography.bodyLarge)
                    Text(listOfNotNull(quiz?.title, a.submittedAt?.let { com.forensim.app.feature.student.timeAgo(it) }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                if (a.score != null && a.maxScore != null && a.maxScore > 0) {
                    val passed = a.score / a.maxScore >= PASS_MARK
                    val c = (if (passed) com.forensim.app.core.designsystem.Accent.EMERALD else com.forensim.app.core.designsystem.Accent.ROSE).colors()
                    androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.CircleShape, color = c.container, contentColor = c.content) {
                        Text(a.score.outOf(a.maxScore), style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PublishTile(title: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier, subtitle: String? = null) {
    ForensimCard(modifier = modifier, onClick = onClick, contentPadding = PaddingValues(horizontal = Spacing.md, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            IconTile(icon, size = 36.dp)
            Column(Modifier.weight(1f, fill = false)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                subtitle?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}


private fun LazyListScope.insights(d: TeachingData) {
    val scored = d.simAttempts.filter { it.status == "scored" }
    if (d.students.isEmpty()) return
    item("completion-header") { SectionHeader("Lesson completion") }
    items(d.ownModules, key = { "completion-" + it.id }) { m ->
        val ls = d.lessons.filter { it.moduleId == m.id }.map { it.id }.toSet()
        val possible = ls.size * d.students.size
        val done = d.progress.count { it.lessonId in ls }
        ProgressRow("${m.position}. ${m.title}", if (possible == 0) 0f else done / possible.toFloat(),
            if (possible == 0) "-" else "${done * 100 / possible}%")
    }
    val issues = scored.flatMap { a -> a.feedback?.let { it.globalIssues + it.evidence.flatMap { e -> e.issues } }.orEmpty() }
        .map { it.replace(Regex("\\(.*?\\)"), "").trim() }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(5)
    if (issues.isNotEmpty()) {
        item("issues-header") { SectionHeader("Most common procedure mistakes") }
        items(issues, key = { "issue-" + it.key }) { (text, count) ->
            ForensimCard { Row { Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text("$count×", style = MaterialTheme.typography.titleSmall) } }
        }
    }
}

// ----------------------------------------------------------------------------- Classes

@Composable
internal fun SimFeedbackCard(a: SimulationAttempt, d: TeachingData, vm: ProfessorViewModel) {
    ForensimCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(d.name(a.studentId ?: ""), style = MaterialTheme.typography.titleSmall)
                Text("${a.scenarioId.replace('_', ' ')} · ${a.score?.pct(a.maxScore) ?: "-"}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatusChip(if (a.feedbackReleased) "Released" else "Held", if (a.feedbackReleased) Tone.SUCCESS else Tone.NEUTRAL,
                Modifier.padding(end = Spacing.sm))
            Switch(checked = a.feedbackReleased, onCheckedChange = { vm.release(a, it) },
                modifier = Modifier.semantics { contentDescription = "Release case feedback" })
        }
        a.feedback?.let { fb ->
            (fb.globalIssues + fb.evidence.flatMap { e -> e.issues.map { "${e.type}: $it" } }).take(4).forEach {
                Text("• $it", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// ----------------------------------------------------------------------------- Lab

// ----------------------------------------------------------------------------- shared

internal fun avgPct(list: List<Pair<Double?, Double?>>): String {
    val valid = list.filter { it.first != null && (it.second ?: 0.0) > 0 }
    if (valid.isEmpty()) return "-"
    return valid.sumOf { it.first!! }.pct(valid.sumOf { it.second!! })
}

/** Every student's totals across this professor's classes, as an Excel workbook. */
internal fun classReportWorkbook(data: TeachingData, now: java.time.ZonedDateTime = java.time.ZonedDateTime.now()) =
    com.forensim.app.core.export.XlsxWorkbook("ForenSim class report").apply {
        fun pct(score: Double, max: Double) = if (max > 0) com.forensim.app.core.export.XlsxPercent(score / max) else null
        sheet("Class report") {
            title("Class report")
            note("All students in your classes · exported ${now.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a"))}")
            blank()
            table(
                listOf("No.", "Student", "Lessons completed", "Graded quiz score", "Graded quiz max", "Graded quiz %",
                    "3D case score", "3D case max", "3D case %"),
                data.students.sortedBy { data.name(it).lowercase() }.mapIndexed { i, s ->
                    val q = data.quizAttempts.filter { it.studentId == s && it.status == "submitted" }
                    val sim = data.simAttempts.filter { it.studentId == s && it.status == "scored" }
                    val qs = q.sumOf { it.score ?: 0.0 }; val qm = q.sumOf { it.maxScore ?: 0.0 }
                    val ss = sim.sumOf { it.score ?: 0.0 }; val sm = sim.sumOf { it.maxScore ?: 0.0 }
                    listOf(i + 1, data.name(s), data.progress.count { it.studentId == s }, qs, qm, pct(qs, qm), ss, sm, pct(ss, sm))
                },
            )
        }
    }

/** Bottom sheet of student submissions (name, quiz, score), newest first. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ProfessorNotificationsSheet(vm: ProfessorViewModel, onDismiss: () -> Unit, openQuiz: (String) -> Unit, openClassRequests: (String) -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refreshNotifications() }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.md).padding(bottom = Spacing.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Notifications", style = MaterialTheme.typography.titleLarge)
                    Text("Join requests and quiz submissions", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (vm.unreadNotifications > 0) TextButton(onClick = { vm.markNotificationsRead() }) { Text("Mark all read") }
            }
            Spacer(Modifier.height(Spacing.sm))
            if (vm.notifications.isEmpty()) {
                Text("Nothing yet. Join requests and quiz submissions from your students show up here.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = Spacing.lg))
            }
            androidx.compose.foundation.lazy.LazyColumn(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                items(vm.notifications, key = { it.id }) { n ->
                    SubmissionRow(n) {
                        vm.markNotificationsRead(listOf(n.id))
                        if (n.kind == "join_request") n.classId?.let(openClassRequests) else n.quizId?.let(openQuiz)
                    }
                }
            }
        }
    }
}

@Composable
private fun SubmissionRow(n: com.forensim.app.core.model.AppNotification, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    // Unread: green, the same as in the student's list.
    val fresh = com.forensim.app.core.designsystem.Accent.EMERALD.colors()
    ForensimCard(onClick = onClick, containerColor = if (n.unread) fresh.card else cs.surfaceContainer,
        borderColor = if (n.unread) fresh.border else cs.outlineVariant,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Spacing.md, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            // Unread dot, then the text; only the score carries colour.
            androidx.compose.foundation.layout.Box(Modifier.size(8.dp).background(if (n.unread) fresh.content else androidx.compose.ui.graphics.Color.Transparent,
                androidx.compose.foundation.shape.CircleShape))
            Column(Modifier.weight(1f)) {
                Text(n.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(n.body.substringAfter(" · ", n.body).let { rest -> if (n.body.startsWith("Score")) rest else n.body },
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(com.forensim.app.feature.student.timeAgo(n.createdAt), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
            if (n.kind == "join_request") {
                androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.CircleShape, color = cs.primary, contentColor = cs.onPrimary) {
                    Text("Review", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                }
            } else if (n.score != null && n.maxScore != null && n.maxScore > 0) {
                val passed = n.score / n.maxScore >= PASS_MARK
                val c = (if (passed) com.forensim.app.core.designsystem.Accent.EMERALD else com.forensim.app.core.designsystem.Accent.ROSE).colors()
                androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.CircleShape, color = c.container, contentColor = c.content) {
                    Text(n.score.outOf(n.maxScore), style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                }
            }
        }
    }
}

/** Home: classes with students waiting for approval; tap a class to approve or decline. */
@Composable
private fun JoinRequestsCard(classes: List<Triple<String, String, List<String>>>, onOpen: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val total = classes.sumOf { it.third.size }
    ForensimCard(borderColor = cs.primary) {
        Text(if (total == 1) "1 student wants to join" else "$total students want to join", style = MaterialTheme.typography.titleMedium)
        Text("These classes need your approval. Review each request to let the student in or decline.",
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        classes.forEach { (id, name, students) ->
            Spacer(Modifier.height(Spacing.sm))
            HorizontalDivider(color = cs.outlineVariant)
            Spacer(Modifier.height(Spacing.sm))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(students.take(3).joinToString(", ") + if (students.size > 3) " +${students.size - 3} more" else "",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                com.forensim.app.core.designsystem.PrimaryButton("Review (${students.size})", onClick = { onOpen(id) })
            }
        }
    }
}
