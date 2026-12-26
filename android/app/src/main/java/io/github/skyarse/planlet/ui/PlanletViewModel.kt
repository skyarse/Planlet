package io.github.skyarse.planlet.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.skyarse.planlet.PlanletApp
import io.github.skyarse.planlet.R
import io.github.skyarse.planlet.data.AccountEntity
import io.github.skyarse.planlet.data.AppLanguage
import io.github.skyarse.planlet.data.HomeViewKeys
import io.github.skyarse.planlet.data.LocalIds
import io.github.skyarse.planlet.data.ProjectEntity
import io.github.skyarse.planlet.data.SectionEntity
import io.github.skyarse.planlet.data.TaskEntity
import io.github.skyarse.planlet.data.ThemeMode
import io.github.skyarse.planlet.data.UserSettings
import io.github.skyarse.planlet.sync.SyncState
import io.github.skyarse.planlet.sync.SyncWorker
import io.github.skyarse.planlet.sync.TaskToggleResult
import io.github.skyarse.planlet.widget.PlanletWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

sealed interface NavDestination {
    data object Inbox : NavDestination
    data object Today : NavDestination
    data object Upcoming : NavDestination
    data object Labels : NavDestination
    data object Completed : NavDestination
    data object AllTasks : NavDestination
    data class Project(val projectId: String) : NavDestination
    data class Label(val name: String) : NavDestination
}

enum class SortOrder {
    DEFAULT,
    DUE_DATE,
    PRIORITY,
    TITLE
}

data class QuickFilterCounts(
    val inbox: Int = 0,
    val today: Int = 0,
    val todayHasOverdue: Boolean = false,
    val upcoming: Int = 0,
    val labels: Int = 0,
    val completed: Int = 0,
    val allTasks: Int = 0
)

data class PlanletUiState(
    val destination: NavDestination = NavDestination.Today,
    val searchQuery: String = "",
    val sortOrder: SortOrder = SortOrder.DEFAULT,
    val selectedLabelFilter: String? = null,
    val isKanbanMode: Boolean = false,
    val isReorderMode: Boolean = false,
    val accounts: List<AccountEntity> = emptyList(),
    val projects: List<ProjectEntity> = emptyList(),
    val sections: List<SectionEntity> = emptyList(),
    val allTasks: List<TaskEntity> = emptyList(),
    val counts: QuickFilterCounts = QuickFilterCounts(),
    val projectCounts: Map<String, Int> = emptyMap(),
    val labelCounts: Map<String, Int> = emptyMap(),
    val syncState: SyncState = SyncState(),
    val pendingOpsCount: Int = 0,
    val settings: UserSettings = UserSettings(),
    val todayIso: String = LocalDate.now().toString()
) {
    fun allKnownLabels(): List<String> = labelCounts.keys.sortedBy { it.lowercase() }

    fun subtasksOf(parentId: String): List<TaskEntity> =
        allTasks.filter { it.parentId == parentId }

    fun labelsInProject(projectId: String): List<String> {
        val allTaskIds = allTasks.map { it.id }.toSet()
        return allTasks
            .filter { !it.checked && it.projectId == projectId && (it.parentId.isNullOrBlank() || it.parentId !in allTaskIds) }
            .flatMap { it.labelsList() }
            .distinct()
            .sortedBy { it.lowercase() }
    }

    fun visibleTopLevelTasks(todayIso: String = this.todayIso): List<TaskEntity> {
        val q = searchQuery.trim().lowercase()
        val allTaskIds = allTasks.map { it.id }.toSet()
        val base = allTasks.filter { it.parentId.isNullOrBlank() || it.parentId !in allTaskIds }
        val filtered = when (val dest = destination) {
            NavDestination.Inbox -> base.filter { !it.checked && it.projectId == LocalIds.INBOX_PROJECT_ID }
            NavDestination.Today -> base.filter { !it.checked && !it.dueDateIso.isNullOrBlank() && it.dueDateIso <= todayIso }
            NavDestination.Upcoming -> base.filter { !it.checked && !it.dueDateIso.isNullOrBlank() && it.dueDateIso >= todayIso }
            NavDestination.Completed -> allTasks.filter { it.checked }
            NavDestination.AllTasks -> base.filter { !it.checked }
            is NavDestination.Project -> base.filter { !it.checked && it.projectId == dest.projectId }
            is NavDestination.Label -> base.filter { !it.checked && dest.name in it.labelsList() }
            NavDestination.Labels -> emptyList()
        }

        val labelFiltered = if (!selectedLabelFilter.isNullOrBlank() && destination is NavDestination.Project) {
            filtered.filter { selectedLabelFilter in it.labelsList() }
        } else {
            filtered
        }

        val searched = if (q.isEmpty()) labelFiltered else labelFiltered.filter { task ->
            task.title.lowercase().contains(q) ||
                task.description.lowercase().contains(q) ||
                task.labelsCsv.lowercase().contains(q)
        }

        return applySort(searched)
    }

    private fun applySort(items: List<TaskEntity>): List<TaskEntity> = when (sortOrder) {
        SortOrder.DEFAULT -> when (destination) {
            NavDestination.Upcoming -> items.sortedWith(
                compareBy<TaskEntity> { it.dueDateIso ?: "9999-99-99" }
                    .thenBy { it.dueEpochMs ?: Long.MAX_VALUE }
            )
            NavDestination.Completed -> items.sortedByDescending { it.completedAtEpochMs ?: it.updatedAtEpochMs }
            else -> items.sortedWith(
                compareByDescending<TaskEntity> { it.pinned }
                    .thenBy { it.sortOrder }
                    .thenBy { it.createdAtEpochMs }
            )
        }
        SortOrder.DUE_DATE -> items.sortedWith(
            compareByDescending<TaskEntity> { it.pinned }
                .thenBy { it.dueDateIso == null }
                .thenBy { it.dueDateIso ?: "9999-99-99" }
                .thenBy { it.dueEpochMs ?: Long.MAX_VALUE }
        )
        SortOrder.PRIORITY -> items.sortedWith(
            compareByDescending<TaskEntity> { it.pinned }
                .thenByDescending { it.priority }
                .thenBy { it.dueDateIso ?: "9999-99-99" }
        )
        SortOrder.TITLE -> items.sortedWith(
            compareByDescending<TaskEntity> { it.pinned }
                .thenBy { it.title.lowercase() }
        )
    }
}

private data class ViewControls(
    val destination: NavDestination = NavDestination.Today,
    val searchQuery: String = "",
    val sortOrder: SortOrder = SortOrder.DEFAULT,
    val selectedLabelFilter: String? = null,
    val isKanbanMode: Boolean = false,
    val isReorderMode: Boolean = false
)

class PlanletViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as PlanletApp
    private val repo = app.repository
    private val prefs = app.preferences

    private val _controls = MutableStateFlow(
        ViewControls(destination = destinationFromHomeKey(prefs.settings.value.homeViewKey))
    )
    private val _todayIso = MutableStateFlow(LocalDate.now().toString())

    fun refreshCurrentDate() {
        val nowIso = LocalDate.now().toString()
        if (_todayIso.value != nowIso) {
            _todayIso.value = nowIso
        }
    }

    private fun destinationFromHomeKey(key: String): NavDestination = when {
        key == HomeViewKeys.INBOX -> NavDestination.Inbox
        key == HomeViewKeys.TODAY -> NavDestination.Today
        key == HomeViewKeys.UPCOMING -> NavDestination.Upcoming
        key == HomeViewKeys.LABELS -> NavDestination.Labels
        key == HomeViewKeys.COMPLETED -> NavDestination.Completed
        key == HomeViewKeys.ALL_TASKS -> NavDestination.AllTasks
        key.startsWith(HomeViewKeys.PROJECT_PREFIX) -> {
            val pid = key.removePrefix(HomeViewKeys.PROJECT_PREFIX)
            if (pid.isNotBlank()) NavDestination.Project(pid) else NavDestination.Today
        }
        else -> NavDestination.Today
    }

    val uiState: StateFlow<PlanletUiState> = combine(
        _controls,
        repo.accounts,
        repo.projects,
        repo.sections,
        repo.tasks,
        repo.syncState,
        repo.pendingOpsCount,
        prefs.settings,
        _todayIso
    ) { arr ->
        val controls = arr[0] as ViewControls
        @Suppress("UNCHECKED_CAST")
        val accounts = arr[1] as List<AccountEntity>
        @Suppress("UNCHECKED_CAST")
        val rawProjects = arr[2] as List<ProjectEntity>
        @Suppress("UNCHECKED_CAST")
        val sections = arr[3] as List<SectionEntity>
        @Suppress("UNCHECKED_CAST")
        val tasks = arr[4] as List<TaskEntity>
        val syncState = arr[5] as SyncState
        val pendingCount = arr[6] as Int
        val settings = arr[7] as UserSettings
        val todayIso = arr[8] as String

        val projects = if (settings.projectsSortAlpha) {
            val comparator = if (settings.projectsSortAscending) {
                compareByDescending<ProjectEntity> { it.isLocal }.thenBy { it.name.lowercase() }
            } else {
                compareByDescending<ProjectEntity> { it.isLocal }.thenByDescending { it.name.lowercase() }
            }
            rawProjects.sortedWith(comparator)
        } else {
            rawProjects
        }

        val allTaskIds = tasks.map { it.id }.toSet()
        val topLevel = tasks.filter { it.parentId.isNullOrBlank() || it.parentId !in allTaskIds }
        val activeTopLevel = topLevel.filter { !it.checked }
        // Match desktop Planlet: project sidebar counts and Completed include subtasks
        val projectCounts = tasks.filter { !it.checked }.groupingBy { it.projectId }.eachCount()

        val labelCounts = LinkedHashMap<String, Int>()
        for (t in activeTopLevel) {
            for (lbl in t.labelsList()) {
                labelCounts[lbl] = (labelCounts[lbl] ?: 0) + 1
            }
        }

        val todayTasks = activeTopLevel.filter { !it.dueDateIso.isNullOrBlank() && it.dueDateIso <= todayIso }
        val counts = QuickFilterCounts(
            inbox = projectCounts[LocalIds.INBOX_PROJECT_ID] ?: 0,
            today = todayTasks.size,
            todayHasOverdue = todayTasks.any { (it.dueDateIso ?: "") < todayIso },
            upcoming = activeTopLevel.count { !it.dueDateIso.isNullOrBlank() && it.dueDateIso >= todayIso },
            labels = activeTopLevel.count { it.labelsList().isNotEmpty() },
            completed = tasks.count { it.checked },
            allTasks = activeTopLevel.size
        )

        val effectiveDestination = if (
            controls.destination is NavDestination.Project &&
            projects.isNotEmpty() &&
            projects.none { it.id == controls.destination.projectId }
        ) {
            NavDestination.Today
        } else {
            controls.destination
        }

        PlanletUiState(
            destination = effectiveDestination,
            searchQuery = controls.searchQuery,
            sortOrder = controls.sortOrder,
            selectedLabelFilter = controls.selectedLabelFilter,
            isKanbanMode = controls.isKanbanMode,
            isReorderMode = controls.isReorderMode,
            accounts = accounts,
            projects = projects,
            sections = sections,
            allTasks = tasks,
            counts = counts,
            projectCounts = projectCounts,
            labelCounts = labelCounts,
            syncState = syncState,
            pendingOpsCount = pendingCount,
            settings = settings,
            todayIso = todayIso
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PlanletUiState())

    init {
        viewModelScope.launch {
            repo.ensureLocalInbox(app.getString(R.string.nav_inbox))
        }
        viewModelScope.launch {
            repo.projectIdMigrations.collect { (oldId, newId) ->
                val current = _controls.value.destination
                if (current is NavDestination.Project && current.projectId == oldId) {
                    _controls.value = _controls.value.copy(destination = NavDestination.Project(newId))
                }
            }
        }
    }

    fun selectDestination(dest: NavDestination) {
        _controls.value = _controls.value.copy(
            destination = dest,
            selectedLabelFilter = null,
            isReorderMode = false,
            isKanbanMode = if (dest is NavDestination.Project) _controls.value.isKanbanMode else false
        )
    }

    fun setSearchQuery(query: String) {
        _controls.value = _controls.value.copy(searchQuery = query)
    }

    fun setSortOrder(order: SortOrder) {
        _controls.value = _controls.value.copy(
            sortOrder = order,
            isReorderMode = if (order != SortOrder.DEFAULT) false else _controls.value.isReorderMode
        )
    }

    fun setLabelFilter(label: String?) {
        val current = _controls.value.selectedLabelFilter
        _controls.value = _controls.value.copy(
            selectedLabelFilter = if (current == label) null else label
        )
    }

    fun toggleKanbanMode() {
        _controls.value = _controls.value.copy(
            isKanbanMode = !_controls.value.isKanbanMode,
            isReorderMode = false
        )
    }

    fun toggleReorderMode() {
        val next = !_controls.value.isReorderMode
        _controls.value = _controls.value.copy(
            isReorderMode = next,
            sortOrder = if (next) SortOrder.DEFAULT else _controls.value.sortOrder,
            isKanbanMode = if (next) false else _controls.value.isKanbanMode
        )
    }

    fun triggerSync() {
        viewModelScope.launch {
            repo.syncAll()
        }
    }

    suspend fun connectCalDav(serverUrl: String, username: String, password: String): Result<AccountEntity> =
        repo.connectCalDavAccount(serverUrl, username, password)

    fun disconnectAccount(accountId: String) {
        viewModelScope.launch {
            repo.disconnectAccount(accountId)
            val current = _controls.value.destination
            if (current is NavDestination.Project) {
                _controls.value = _controls.value.copy(destination = NavDestination.Today)
            }
        }
    }

    fun saveTask(task: TaskEntity, previousProjectId: String? = null) {
        viewModelScope.launch {
            repo.saveTask(task, previousProjectId, placeAtTop = prefs.settings.value.newTasksAtTop)
        }
    }

    suspend fun toggleTaskCheckedResult(taskId: String, checked: Boolean): TaskToggleResult? =
        repo.toggleTaskChecked(taskId, checked)

    fun toggleTaskChecked(taskId: String, checked: Boolean) {
        viewModelScope.launch {
            repo.toggleTaskChecked(taskId, checked)
        }
    }

    fun moveTaskToSection(taskId: String, sectionId: String?) {
        viewModelScope.launch {
            repo.moveTaskToSection(taskId, sectionId)
        }
    }

    fun reorderTask(orderedTaskIds: List<String>, taskId: String, moveUp: Boolean) {
        viewModelScope.launch {
            repo.reorderTask(orderedTaskIds, taskId, moveUp)
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            repo.deleteTask(taskId)
        }
    }

    fun restoreDeletedTask(task: TaskEntity) {
        viewModelScope.launch {
            repo.restoreDeletedTask(task)
        }
    }

    fun restoreDeletedTasks(tasks: List<TaskEntity>) {
        viewModelScope.launch {
            repo.restoreDeletedTasks(tasks)
        }
    }

    fun addSubtask(parent: TaskEntity, title: String) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val subtask = TaskEntity(
                id = UUID.randomUUID().toString(),
                projectId = parent.projectId,
                parentId = parent.id,
                title = clean
            )
            repo.saveTask(subtask, null, placeAtTop = false)
        }
    }

    fun createOrRenameSection(projectId: String, name: String, existingId: String? = null) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repo.createOrUpdateSection(projectId, name, existingId)
        }
    }

    fun deleteSection(sectionId: String) {
        viewModelScope.launch {
            repo.deleteSection(sectionId)
        }
    }

    fun createProject(accountId: String?, name: String, emoji: String, colorHex: String, description: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val created = repo.createProject(accountId, name, emoji, colorHex, description)
            _controls.value = _controls.value.copy(destination = NavDestination.Project(created.id))
        }
    }

    fun updateProject(project: ProjectEntity) {
        if (project.name.isBlank()) return
        viewModelScope.launch {
            repo.updateProject(project)
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            repo.deleteProject(projectId)
            if (_controls.value.destination == NavDestination.Project(projectId)) {
                _controls.value = _controls.value.copy(destination = NavDestination.Today)
            }
        }
    }

    suspend fun exportBackupJson(): String = repo.exportBackupJson()

    suspend fun importBackupJson(json: String): Int = repo.importBackupJson(json)

    fun playCompleteSound() {
        if (prefs.settings.value.taskCompleteTone) {
            app.soundPlayer.playCompleteSound()
        }
    }

    fun clearAllData() {
        viewModelScope.launch {
            repo.clearAllLocalData(app.getString(R.string.nav_inbox))
            _controls.value = _controls.value.copy(
                destination = NavDestination.Today,
                selectedLabelFilter = null,
                isKanbanMode = false,
                isReorderMode = false
            )
        }
    }

    // ---- Settings setters ----
    fun setThemeMode(mode: ThemeMode) = prefs.setThemeMode(mode)
    fun setUseSystemAccent(enabled: Boolean) = prefs.setUseSystemAccent(enabled)
    fun setFontScale(scale: Float) = prefs.setFontScale(scale)
    fun setSlimMode(enabled: Boolean) = prefs.setSlimMode(enabled)
    fun setShowDescriptionPreview(enabled: Boolean) = prefs.setShowDescriptionPreview(enabled)
    fun setStrikeCompletedTasks(enabled: Boolean) = prefs.setStrikeCompletedTasks(enabled)
    fun setAlwaysShowCompletedSubtasks(enabled: Boolean) = prefs.setAlwaysShowCompletedSubtasks(enabled)
    fun setCompleteWithUndo(enabled: Boolean) = prefs.setCompleteWithUndo(enabled)
    fun setTaskCompleteTone(enabled: Boolean) = prefs.setTaskCompleteTone(enabled)
    fun setShowTaskCounts(enabled: Boolean) = prefs.setShowTaskCounts(enabled)
    fun setShowOverdueIndicator(enabled: Boolean) = prefs.setShowOverdueIndicator(enabled)
    fun setFiltersListView(enabled: Boolean) = prefs.setFiltersListView(enabled)
    fun setVisibleFilters(filters: List<String>) = prefs.setVisibleFilters(filters)
    fun setLanguage(language: AppLanguage) {
        prefs.setLanguage(language)
        PlanletWidgetProvider.notifyDataChanged(app)
    }

    fun setHomeViewKey(key: String) = prefs.setHomeViewKey(key)
    fun setUse24HourClock(use24h: Boolean) {
        prefs.setUse24HourClock(use24h)
        PlanletWidgetProvider.notifyDataChanged(app)
    }
    fun setStartOfWeek(isoDay: Int) = prefs.setStartOfWeek(isoDay)
    fun setDatedPagesProjectId(projectId: String) = prefs.setDatedPagesProjectId(projectId)
    fun setDefaultPriority(priority: Int) = prefs.setDefaultPriority(priority)
    fun setNewTasksAtTop(atTop: Boolean) = prefs.setNewTasksAtTop(atTop)
    fun setProjectsSortAlpha(alpha: Boolean) = prefs.setProjectsSortAlpha(alpha)
    fun setProjectsSortAscending(ascending: Boolean) = prefs.setProjectsSortAscending(ascending)
    fun setSmartDateRecognition(enabled: Boolean) = prefs.setSmartDateRecognition(enabled)
    fun setEnableMarkdown(enabled: Boolean) = prefs.setEnableMarkdown(enabled)
    fun setKeyboardAutoCorrect(enabled: Boolean) = prefs.setKeyboardAutoCorrect(enabled)
    fun setHapticFeedbackEnabled(enabled: Boolean) = prefs.setHapticFeedbackEnabled(enabled)

    fun setSyncInterval(minutes: Int) {
        prefs.setSyncIntervalMinutes(minutes)
        SyncWorker.schedulePeriodicSync(app, minutes)
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        prefs.setNotificationsEnabled(enabled)
        viewModelScope.launch {
            if (enabled) app.reminderScheduler.rescheduleAll(app.database.dao())
            else app.reminderScheduler.cancelAll(app.database.dao())
        }
    }

    fun setDefaultReminderMinutes(minutes: Int?) = prefs.setDefaultReminderMinutes(minutes)

    fun setMorningReminderForDateOnly(enabled: Boolean) {
        prefs.setMorningReminderForDateOnly(enabled)
        viewModelScope.launch {
            app.reminderScheduler.rescheduleAll(app.database.dao())
        }
    }

    fun setWidgetFilter(filter: String) {
        prefs.setWidgetFilter(filter)
        PlanletWidgetProvider.notifyDataChanged(app)
    }
}
