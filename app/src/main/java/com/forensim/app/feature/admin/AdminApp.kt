package com.forensim.app.feature.admin

import androidx.compose.material3.Icon
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.foundation.layout.width
import com.forensim.app.core.designsystem.DashboardStats
import com.forensim.app.core.designsystem.PageIntro
import com.forensim.app.core.designsystem.WorkspaceDestination
import com.forensim.app.core.designsystem.WorkspaceList
import com.forensim.app.core.designsystem.WorkspaceScaffold
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.CoPresent
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import com.forensim.app.core.designsystem.OutlinedTextField
import androidx.compose.material3.Text
import com.forensim.app.core.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.forensim.app.AppContainer
import com.forensim.app.core.designsystem.Accent
import com.forensim.app.core.designsystem.AccentChip
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.colors
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.Load
import com.forensim.app.core.designsystem.LoadContent
import com.forensim.app.core.designsystem.PrimaryButton
import com.forensim.app.core.designsystem.ScreenScaffold
import com.forensim.app.core.designsystem.SectionHeader
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.StatusChip
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.core.model.AdminUser
import com.forensim.app.core.model.AuditEntry
import com.forensim.app.core.model.Course
import com.forensim.app.core.model.CourseClass
import com.forensim.app.core.model.Role
import com.forensim.app.core.model.SystemSetting
import com.forensim.app.core.model.UserAccount
import com.forensim.app.core.network.ApiException
import com.forensim.app.feature.settings.ProfileScreen
import com.forensim.app.ui.appViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class AdminData(
    val users: List<AdminUser>,
    val courses: List<Course>,
    val classes: List<CourseClass>,
    val stats: Map<String, Long>,
    val audit: List<AuditEntry>,
    val settings: List<SystemSetting>,
    val modules: List<com.forensim.app.core.model.LearningModule> = emptyList(),
    val enrollments: List<com.forensim.app.core.model.Enrollment> = emptyList(),
    val lessonSubjects: List<com.forensim.app.core.model.LessonModuleRef> = emptyList(),
    val quizLinks: List<com.forensim.app.core.model.QuizClassRef> = emptyList(),
    val weekly: List<com.forensim.app.core.model.WeeklyActivity> = emptyList(),
    /** Status changes in the last 24 hours per account (user id → lock), for the 5-a-day limit. */
    val locks: Map<String, com.forensim.app.core.model.StatusLock> = emptyMap(),
)

class AdminViewModel(private val c: AppContainer) : ViewModel() {
    var state by mutableStateOf<Load<AdminData>>(Load.Loading); private set
    var message by mutableStateOf<String?>(null)

    init { load() }

    private var loadJob: kotlinx.coroutines.Job? = null

    /** The full audit log since [since] (all of it when null), for the Excel download. */
    suspend fun auditSince(since: java.time.Instant?) = c.staff.auditLogSince(since)

    fun load() {
        // A newer load replaces one still running, so quick actions don't stack up full reloads.
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (state is Load.Error) state = Load.Loading
            state = try { kotlinx.coroutines.coroutineScope {
                val users = async { c.staff.adminUsers() }
                val courses = async { c.staff.courses() }
                val classes = async { c.staff.classes() }
                val stats = async { c.staff.platformStats() }
                val audit = async { c.staff.auditLog() }
                val settings = async { c.staff.settings() }
                // Extra detail for Courses: a failure here only thins that tab out.
                val modules = async { runCatching { c.staff.allModules() }.getOrDefault(emptyList()) }
                val enrollments = async { runCatching { c.staff.activeEnrollments() }.getOrDefault(emptyList()) }
                val lessons = async { runCatching { c.staff.lessonSubjects() }.getOrDefault(emptyList()) }
                val quizLinks = async { runCatching { c.staff.quizClassLinks() }.getOrDefault(emptyList()) }
                val weekly = async { runCatching { c.staff.weeklyActivity() }.getOrDefault(emptyList()) }
                val locks = async { runCatching { c.staff.adminStatusLocks() }.getOrDefault(emptyList()) }
                Load.Ready(AdminData(users.await(), courses.await(), classes.await(), stats.await(), audit.await(), settings.await(),
                    modules.await(), enrollments.await(), lessons.await(), quizLinks.await(), weekly.await(),
                    locks.await().associateBy { it.userId })) }
            } catch (e: ApiException) {
                Load.Error(e.message)
            }
        }
    }

    /** Accounts whose status is being changed right now (their buttons wait). */
    val statusBusy = androidx.compose.runtime.mutableStateListOf<String>()

    /**
     * Makes an account active or inactive. Roles never change here: see admin_set_role. The account
     * moves to its new list the moment the admin confirms; a failure moves it back. The server
     * allows 5 status changes per account in 24 hours, and so does this check, which runs first.
     */
    fun setActive(u: AdminUser, active: Boolean) {
        val role = Role.from(u.role) ?: return
        if (u.userId in statusBusy) return
        val name = u.fullName.ifBlank { u.email ?: "This account" }
        val ready = state as? Load.Ready
        AccountStatus.lockedUntil(ready?.data?.locks?.get(u.userId))?.let { message = AccountStatus.lockedMessage(name, it); return }
        val status = if (active) AccountStatus.ACTIVE else AccountStatus.INACTIVE
        fun put(st: String, changes: Int? = null) = (state as? Load.Ready)?.let { r ->
            val locks = if (changes == null) r.data.locks else r.data.locks + (u.userId to
                (r.data.locks[u.userId] ?: com.forensim.app.core.model.StatusLock(u.userId)).copy(changes = changes))
            state = r.copy(data = r.data.copy(users = r.data.users.map { if (it.userId == u.userId) it.copy(status = st) else it }, locks = locks))
        }
        val before = ready?.data?.locks?.get(u.userId)?.changes ?: 0
        statusBusy.add(u.userId)
        put(status, before + 1)
        viewModelScope.launch {
            message = try {
                c.staff.adminSetRole(u.userId, role, status); load()
                val left = AccountStatus.MAX_CHANGES - (before + 1)
                (if (active) "$name is active again and can sign in." else "$name is now inactive and can't sign in.") +
                    when {
                        left <= 0 -> " Status changes for this account are now locked for 24 hours."
                        left == 1 -> " 1 status change left for this account today."
                        else -> ""
                    }
            } catch (e: ApiException) {
                put(u.status, before)
                load() // picks up the server's lock if the limit was reached elsewhere
                e.message
            } finally {
                statusBusy.remove(u.userId)
            }
        }
    }

    var accountBusy by mutableStateOf(false); private set
    var accountError by mutableStateOf<String?>(null)

    fun createAccount(email: String, password: String, name: String, role: Role, onDone: () -> Unit) {
        if (accountBusy) return
        accountBusy = true; accountError = null
        viewModelScope.launch {
            try {
                c.staff.adminCreateUser(email, password, name, role)
                message = "Created ${role.label.lowercase()} account for ${email.trim()}"
                load(); onDone()
            } catch (e: ApiException) {
                accountError = e.message
            } finally {
                accountBusy = false
            }
        }
    }

    /** Add several professors: one result per row as it finishes; null before a run starts. */
    var bulkResults by mutableStateOf<List<BulkResult>?>(null); private set
    var bulkRunning by mutableStateOf(false); private set
    var bulkTotal by mutableStateOf(0); private set

    fun createProfessors(rows: List<NewStaffRow>) {
        if (bulkRunning || rows.isEmpty()) return
        bulkRunning = true; bulkTotal = rows.size; bulkResults = emptyList()
        viewModelScope.launch {
            try {
                rows.forEach { r ->
                    val password = temporaryPassword()
                    val error = try { c.staff.adminCreateUser(r.email, password, r.name, Role.PROFESSOR); null }
                        catch (e: ApiException) { e.message }
                    bulkResults = bulkResults.orEmpty() + BulkResult(r.name, r.email, password, error)
                }
                val ok = bulkResults.orEmpty().count { it.error == null }
                message = "Created $ok professor account(s)"
                load()
            } finally {
                bulkRunning = false
            }
        }
    }

    fun clearBulk() { if (!bulkRunning) { bulkResults = null; bulkTotal = 0 } }

    /** The setting being saved right now; its button shows progress and can't be tapped again. */
    var savingSetting by mutableStateOf<String?>(null); private set

    fun saveSetting(key: String, value: kotlinx.serialization.json.JsonElement) {
        if (savingSetting != null) return
        savingSetting = key
        viewModelScope.launch {
            message = try { c.staff.updateSetting(key, value); load(); "Setting saved" } catch (e: ApiException) { e.message }
            finally { savingSetting = null }
        }
    }
}

/** Admin tabs; each has a colour that suits its icon, shown while the tab is open. */
private enum class AdminTab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val accent: Accent) {
    USERS("Users", com.forensim.app.core.designsystem.PhIcons.UserGear, Accent.SKY),
    COURSES("Courses", com.forensim.app.core.designsystem.PhIcons.BookBookmark, Accent.EMERALD),
    REPORTS("Reports", com.forensim.app.core.designsystem.PhIcons.ChartBar, Accent.VIOLET),
    AUDIT("Audit", com.forensim.app.core.designsystem.PhIcons.ClockCounterClockwise, Accent.AMBER),
    SETTINGS("Settings", com.forensim.app.core.designsystem.PhIcons.Gear, Accent.INDIGO),
}

@Composable
fun AdminApp(user: UserAccount) {
    val vm = appViewModel { AdminViewModel(it) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var deactivating by remember { mutableStateOf<AdminUser?>(null) }
    var activating by remember { mutableStateOf<AdminUser?>(null) }
    var viewingStudent by rememberSaveable { mutableStateOf<String?>(null) }
    var category by rememberSaveable { mutableStateOf(UserCategory.STUDENTS) }
    var showProfile by rememberSaveable { mutableStateOf(false) }
    var showReports by rememberSaveable { mutableStateOf(false) }
    var userQuery by rememberSaveable { mutableStateOf("") }
    var creating by rememberSaveable { mutableStateOf<Role?>(null) }
    var bulkAdding by rememberSaveable { mutableStateOf(false) }
    var auditFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val current = AdminTab.entries[tab]
    val tabStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    androidx.activity.compose.BackHandler(showProfile) { showProfile = false }
    androidx.activity.compose.BackHandler(showReports) { showReports = false }
    androidx.activity.compose.BackHandler(viewingStudent != null) { viewingStudent = null }
    val student = viewingStudent?.let { id -> (vm.state as? Load.Ready)?.data?.let { d -> d.users.firstOrNull { it.userId == id }?.let { it to d } } }
    WorkspaceScaffold(
        destinations = AdminTab.entries.mapIndexed { index, destination ->
            val compactLabel = when (destination) {
                AdminTab.REPORTS -> "Stats"
                AdminTab.SETTINGS -> "Setup"
                else -> destination.label
            }
            WorkspaceDestination(destination.label, destination.icon, selected = index == tab, compactLabel = compactLabel,
                accent = destination.accent) {
                tab = index
                showProfile = false
                showReports = false
                viewingStudent = null
            }
        },
        showNavigation = !showProfile && !showReports && student == null,
    ) {
        if (student != null) {
            AdminStudentScreen(student.first, student.second,
                onDeactivate = { deactivating = student.first }, onActivate = { activating = student.first },
                busy = student.first.userId in vm.statusBusy,
                onBack = { viewingStudent = null })
        } else if (showProfile) {
            ProfileScreen(user, onBack = { showProfile = false })
        } else if (showReports) {
            com.forensim.app.feature.report.ReportReviewScreen(onBack = { showReports = false })
        } else tabStates.SaveableStateProvider(current.name) {
            ScreenScaffold(title = "Administration") { inner ->
                LoadContent(vm.state, vm::load, Modifier.padding(inner)) { d, _ ->
                    WorkspaceList(Modifier.padding(inner)) {
                        item("overview") {
                            val description = when (current) {
                                AdminTab.USERS -> "Students sign up themselves. Add professor and administrator accounts here, and deactivate accounts that are no longer used. An account's status can change 5 times in 24 hours."
                                AdminTab.COURSES -> "See how the program is organised: each subject, the classes professors opened for it, their join codes and how many students are in them."
                                AdminTab.REPORTS -> "Track activity across classes, assessments and the AI tutor."
                                AdminTab.AUDIT -> "A plain-language history of the important changes made by administrators and professors."
                                AdminTab.SETTINGS -> "Manage the AI tutor, system notice and your account."
                            }
                            PageIntro(current.label, description = description)
                        }
                        vm.message?.let { m -> item("feedback") { Banner(m, Tone.PRIMARY) } }
                        when (current) {
                            AdminTab.USERS -> {
                                item("user-add") {
                                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                        PrimaryButton("Add professor", onClick = { vm.accountError = null; creating = Role.PROFESSOR },
                                            modifier = Modifier.weight(1f))
                                        androidx.compose.material3.OutlinedButton(onClick = { vm.accountError = null; creating = Role.ADMIN },
                                            modifier = Modifier.weight(1f).heightIn(min = Spacing.touchTarget)) { Text("Add admin") }
                                    }
                                    TextButton(onClick = { bulkAdding = true }) { Text("Add several professors from a list") }
                                }
                                item("user-categories") {
                                    UserCategoryTabs(category, counts = UserCategory.entries.associateWith { c -> d.users.count(c::matches) }) { category = it }
                                }
                                item("user-search") {
                                    OutlinedTextField(
                                        value = userQuery, onValueChange = { userQuery = it },
                                        label = { Text("Search ${category.label.lowercase()} by name or email") }, singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                val query = userQuery.trim()
                                val users = d.users.filter(category::matches).filter { it.fullName.contains(query, ignoreCase = true) ||
                                    it.email.orEmpty().contains(query, ignoreCase = true) }
                                if (users.isEmpty()) item("empty-users") {
                                    Banner(if (query.isNotEmpty()) "No matching accounts." else category.empty, Tone.NEUTRAL)
                                }
                                items(users, key = { it.userId }) { u ->
                                    UserCard(u, isMe = u.userId == user.id,
                                        onOpen = if (u.role.equals("student", true)) ({ viewingStudent = u.userId }) else null,
                                        lock = d.locks[u.userId], busy = u.userId in vm.statusBusy,
                                        onDeactivate = { deactivating = u },
                                        onActivate = { activating = u })
                                }
                            }
                            AdminTab.COURSES -> courseItems(d, onOpenStudent = { viewingStudent = it })
                            AdminTab.REPORTS -> {
                                val stats = d.stats
                                item("flagged") {
                                    SectionHeader("Moderation")
                                    com.forensim.app.core.designsystem.ListGroup {
                                        com.forensim.app.core.designsystem.ListRow("Reported content",
                                            subtitle = "Chat messages, people and AI answers users reported",
                                            icon = Icons.Outlined.Flag, onClick = { showReports = true })
                                    }
                                }
                                item("people") {
                                    SectionHeader("Accounts")
                                    DashboardStats("Students" to "${stats["students"] ?: 0}",
                                        "Professors" to "${stats["professors"] ?: 0}", "Admins" to "${stats["admins"] ?: 0}", colored = false)
                                }
                                item("course-activity") {
                                    SectionHeader("Course activity")
                                    DashboardStats("Classes" to "${stats["classes"] ?: 0}",
                                        "Published modules" to "${stats["published_modules"] ?: 0}",
                                        "Quiz attempts" to "${stats["quiz_attempts"] ?: 0}",
                                        "Simulation runs" to "${stats["simulation_attempts"] ?: 0}", colored = false)
                                }
                                item("tutor-activity") {
                                    SectionHeader("AI tutor · last 7 days")
                                    DashboardStats("Requests" to "${stats["ai_requests_7d"] ?: 0}",
                                        "Blocked" to "${stats["ai_blocked_7d"] ?: 0}", colored = false)
                                }
                                if (d.weekly.isNotEmpty()) item("weekly-activity") { WeeklyActivitySection(d.weekly) }
                                item("report-download") {
                                    Spacer(Modifier.height(Spacing.md))
                                    DownloadReportButton(d, onResult = { vm.message = it })
                                    Text("Accounts, activity, the weekly numbers above and every class with its student count. Opens in Excel or Google Sheets.",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = Spacing.xs))
                                }
                            }
                            AdminTab.AUDIT -> auditItems(d, auditFilter?.let { f -> AuditGroup.entries.firstOrNull { it.name == f } },
                                onFilter = { auditFilter = it?.name },
                                exportedBy = user.fullName.ifBlank { user.email },
                                onExportResult = { vm.message = it },
                                loadSince = vm::auditSince)
                            AdminTab.SETTINGS -> item { SettingsPanel(d, vm, onProfile = { showProfile = true }) }
                        }
                    }
                }
            }
        }
    }
    creating?.let { r -> CreateAccountDialog(vm, initialRole = r, onDismiss = { creating = null }) }
    if (bulkAdding) BulkProfessorsDialog(vm, onDismiss = { bulkAdding = false })
    val locks = (vm.state as? Load.Ready)?.data?.locks.orEmpty()
    activating?.let { u ->
        StatusChangeDialog(u, activate = true, lock = locks[u.userId],
            onConfirm = { vm.setActive(u, active = true); activating = null }, onDismiss = { activating = null })
    }
    deactivating?.let { u ->
        StatusChangeDialog(u, activate = false, lock = locks[u.userId],
            onConfirm = { vm.setActive(u, active = false); deactivating = null }, onDismiss = { deactivating = null })
    }
}

/** The account lists: one tab per role, plus inactive accounts of any role. */
internal enum class UserCategory(val label: String, val accent: Accent, val icon: androidx.compose.ui.graphics.vector.ImageVector, val empty: String) {
    STUDENTS("Students", Accent.SKY, com.forensim.app.core.designsystem.PhIcons.Student, "No student accounts yet. Students create their own account in the app."),
    PROFESSORS("Professors", Accent.VIOLET, com.forensim.app.core.designsystem.PhIcons.ChalkboardTeacher, "No professor accounts yet. Add one with \"Add professor\"."),
    ADMINS("Admins", Accent.AMBER, com.forensim.app.core.designsystem.PhIcons.ShieldCheck, "No other administrators."),
    INACTIVE("Inactive", Accent.ROSE, Icons.Outlined.PersonOff, "No inactive accounts. Deactivated accounts appear here, and you can activate them again.");

    fun matches(u: AdminUser): Boolean = when (this) {
        INACTIVE -> u.status != "active"
        STUDENTS -> u.status == "active" && u.role.equals("student", true)
        PROFESSORS -> u.status == "active" && u.role.equals("professor", true)
        ADMINS -> u.status == "active" && u.role.equals("admin", true)
    }
}

private fun roleAccent(role: String) = when (role.lowercase()) {
    "professor" -> Accent.VIOLET
    "admin" -> Accent.AMBER
    else -> Accent.SKY
}

/** The four account lists as a 2x2 grid of tappable tiles: label, count, selected outline. */
@Composable
private fun UserCategoryTabs(selected: UserCategory, counts: Map<UserCategory, Int>, onSelect: (UserCategory) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        UserCategory.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                pair.forEach { c -> CategoryTile(c, counts[c] ?: 0, c == selected, Modifier.weight(1f)) { onSelect(c) } }
            }
        }
    }
}

@Composable
private fun CategoryTile(c: UserCategory, count: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(
        onClick = onClick, modifier = modifier.semantics { this.selected = selected },
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        color = if (selected) cs.surfaceContainerHigh else cs.surfaceContainer,
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp, if (selected) roleColor(c) else cs.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = Spacing.md, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(Modifier.size(8.dp).background(roleColor(c), androidx.compose.foundation.shape.CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(c.label, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            Text(count.toString(), style = MaterialTheme.typography.headlineSmall)
        }
    }
}

/** Role colours on the admin side: students green, professors blue, admins maroon, inactive grey. */
@Composable
internal fun roleColor(c: UserCategory): androidx.compose.ui.graphics.Color = when (c) {
    UserCategory.STUDENTS -> Accent.EMERALD.colors().content
    UserCategory.PROFESSORS -> Accent.SKY.colors().content
    UserCategory.ADMINS -> Accent.MAROON.colors().content
    UserCategory.INACTIVE -> MaterialTheme.colorScheme.outline
}

@Composable
internal fun RoleLabel(c: UserCategory, text: String) {
    val colors = when (c) {
        UserCategory.STUDENTS -> Accent.EMERALD.colors().let { it.container to it.content }
        UserCategory.PROFESSORS -> Accent.SKY.colors().let { it.container to it.content }
        UserCategory.ADMINS -> Accent.MAROON.colors().let { it.container to it.content }
        UserCategory.INACTIVE -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    }
    androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.CircleShape, color = colors.first, contentColor = colors.second) {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

@Composable
private fun UserCard(
    u: AdminUser, isMe: Boolean, onOpen: (() -> Unit)?, lock: com.forensim.app.core.model.StatusLock?, busy: Boolean,
    onDeactivate: () -> Unit, onActivate: () -> Unit,
) {
    val inactive = !AccountStatus.isActive(u)
    val role = Role.from(u.role)?.label ?: u.role
    ForensimCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            androidx.compose.foundation.layout.Box(
                Modifier.size(42.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                val initials = u.fullName.ifBlank { u.email.orEmpty() }.split(' ', '.', '@').filter { it.isNotBlank() && it.first().isLetter() }
                    .take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
                Text(initials, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            }
            Column(Modifier.weight(1f)) {
                Text(u.fullName.ifBlank { "(no name)" } + if (isMe) " (you)" else "", style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(u.email ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            RoleLabel(UserCategory.entries.first { it.matches(u) }, if (inactive) "Inactive" else role)
            if (onOpen != null) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "Open student page",
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!isMe) {
            Spacer(Modifier.height(Spacing.xs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Joined ${fmtDay(u.createdAt)}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                StatusActionButton(u, lock, busy, long = false, onDeactivate = onDeactivate, onActivate = onActivate)
            }
            AccountStatus.lockedUntil(lock)?.let { until ->
                Text("Status changed ${AccountStatus.MAX_CHANGES} times in 24 hours. Can change again ${AccountStatus.whenText(until)}.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** Tinted pill button (icon + label) used for Activate and Deactivate. */
@Composable
internal fun AccentActionButton(
    label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, accent: Accent, onClick: () -> Unit, enabled: Boolean = true,
) {
    val c = accent.colors()
    androidx.compose.material3.Surface(
        onClick = onClick,
        enabled = enabled,
        shape = androidx.compose.foundation.shape.CircleShape,
        color = c.container, contentColor = c.content,
        border = androidx.compose.foundation.BorderStroke(1.dp, c.border),
        modifier = Modifier.heightIn(min = 40.dp),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            androidx.compose.material3.Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

internal fun fmtDay(iso: String) = runCatching {
    OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy"))
}.getOrDefault("")

@Composable
private fun SettingsPanel(d: AdminData, vm: AdminViewModel, onProfile: () -> Unit) {
    fun value(key: String) = (d.settings.firstOrNull { it.key == key }?.value as? JsonPrimitive)?.contentOrNull ?: ""
    var limit by rememberSaveable(d) { mutableStateOf(value("ai_daily_limit")) }
    var notice by rememberSaveable(d) { mutableStateOf(value("system_notice")) }
    Column {
        SectionHeader("AI tutor")
        OutlinedTextField(value = limit, onValueChange = { limit = it.filter(Char::isDigit).take(4) }, label = { Text("Daily questions per user") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
        Text("Provider keys are configured as server secrets in Supabase, never in the app.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = Spacing.xs))
        PrimaryButton(if (vm.savingSetting == "ai_daily_limit") "Saving" else "Save limit", onClick = { limit.toIntOrNull()?.let { vm.saveSetting("ai_daily_limit", JsonPrimitive(it)) } },
            enabled = limit.toIntOrNull() != null, loading = vm.savingSetting == "ai_daily_limit")
        SectionHeader("System notice")
        val live = value("system_notice")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            AccentChip(if (live.isBlank()) "No notice showing" else "Live now", if (live.isBlank()) Accent.MAROON else Accent.EMERALD,
                icon = if (live.isBlank()) null else com.forensim.app.core.designsystem.PhIcons.Megaphone)
        }
        Text("An announcement shown at the top of every student's and professor's home screen, for example a class suspension or maintenance.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = Spacing.xs))
        OutlinedTextField(value = notice, onValueChange = { notice = it.take(280) }, label = { Text("Notice text") },
            supportingText = { Text("${notice.length}/280") },
            modifier = Modifier.fillMaxWidth(), minLines = 2)
        if (notice.isNotBlank()) {
            Text("Preview", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.xs, bottom = 4.dp))
            com.forensim.app.core.designsystem.Banner(notice.trim(), Tone.NEUTRAL, com.forensim.app.core.designsystem.PhIcons.Megaphone)
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            val savingNotice = vm.savingSetting == "system_notice"
            PrimaryButton(if (savingNotice) "Saving" else if (live.isBlank()) "Publish notice" else "Update notice", onClick = { vm.saveSetting("system_notice", JsonPrimitive(notice.trim())) },
                enabled = notice.isNotBlank() && notice.trim() != live, loading = savingNotice, modifier = Modifier.weight(1f))
            if (live.isNotBlank()) com.forensim.app.core.designsystem.OutlinedButton(onClick = { notice = ""; vm.saveSetting("system_notice", JsonPrimitive("")) },
                enabled = !savingNotice,
                modifier = Modifier.weight(1f).heightIn(min = Spacing.touchTarget)) { Text("Remove notice") }
        }
        SectionHeader("Account")
        TextButton(onClick = onProfile) { Text("Profile, appearance and sign out") }
    }
}

private fun fmt(iso: String) = runCatching {
    OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy HH:mm"))
}.getOrDefault(iso)

@Composable
private fun CreateAccountDialog(vm: AdminViewModel, initialRole: Role, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    // Students sign up themselves; administrators create staff accounts only.
    var role by rememberSaveable { mutableStateOf(initialRole) }
    val emailOk = Regex("""^[^@\s]+@[^@\s]+\.[^@\s]+$""").matches(email.trim())
    val passwordOk = com.forensim.app.core.auth.PasswordPolicy.isValid(password)
    AlertDialog(
        onDismissRequest = { if (!vm.accountBusy) onDismiss() },
        title = { Text(if (role == Role.ADMIN) "Add administrator account" else "Add professor account") },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text("Full name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(email, { email = it.trim() }, label = { Text("Email") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text("Temporary password") }, singleLine = true,
                    isError = password.isNotEmpty() && !passwordOk,
                    supportingText = { Text("10+ characters with upper and lower case, a number and a symbol. Share it privately; they can change it after signing in.") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(Spacing.xs))
                Text("Account type", style = MaterialTheme.typography.labelLarge)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    listOf(Role.PROFESSOR, Role.ADMIN).forEach { r -> FilterChip(selected = role == r, onClick = { role = r }, label = { Text(r.label) }) }
                }
                Text("Students create their own accounts in the app and can't be given a staff role.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                vm.accountError?.let { Spacer(Modifier.height(Spacing.xs)); Banner(it, Tone.ERROR) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { vm.createAccount(email, password, name, role, onDone = onDismiss) },
                enabled = !vm.accountBusy && name.trim().length >= 2 && emailOk && passwordOk,
            ) { Text(if (vm.accountBusy) "Creating…" else "Create account") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !vm.accountBusy) { Text("Cancel") } },
    )
}
