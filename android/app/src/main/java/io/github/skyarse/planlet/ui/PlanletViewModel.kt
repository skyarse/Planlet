package io.github.skyarse.planlet.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.skyarse.planlet.PlanletApp
import io.github.skyarse.planlet.R
import io.github.skyarse.planlet.data.AccountEntity
import io.github.skyarse.planlet.data.AppLanguage
import io.github.skyarse.planlet.data.LocalIds
import io.github.skyarse.planlet.data.ProjectEntity
import io.github.skyarse.planlet.data.SectionEntity
import io.github.skyarse.planlet.data.TaskEntity
import io.github.skyarse.planlet.data.ThemeMode
import io.github.skyarse.planlet.data.UserSettings
import io.github.skyarse.planlet.sync.SyncState
import io.github.skyarse.planlet.sync.SyncWorker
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
    val accounts: List<AccountEntity> = emptyList(),
    val projects: List<ProjectEntity> = emptyList(),
    val sections: List<SectionEntity> = emptyList(),
    val allTasks: List<TaskEntity> = emptyList(),
    val counts: QuickFilterCounts = QuickFilterCounts(),
    val projectCounts: Map<String, Int> = emptyMap(),
    val labelCounts: Map<String, Int> = emptyMap(),
    val syncState: SyncState = SyncState(),
    val pendingOpsCount: Int = 0,
    val settings: UserSettings = UserSettings()
) {
    fun allKnownLabels(): List<String> = labelCounts.keys.sortedBy { it.lowercase() }

    fun subtasksOf(parentId: String): List<TaskEntity> =
        allTasks.filter { it.parentId == parentId }

    fun visibleTopLevelTasks(todayIso: String = LocalDate.now().toString()): List<TaskEntity> {
        val q = searchQuery.trim().lowercase()
        val base = allTasks.filter { it.parentId.isNullOrBlank() }
        val filtered = when (val dest = destination) {
            NavDestination.Inbox -> base.filter { !it.checked && it.projectId == LocalIds.INBOX_PROJECT_ID }
            NavDestination.Today -> base.filter { !it.checked && !it.dueDateIso.isNullOrBlank() && it.dueDateIso <= todayIso }
            NavDestination.Upcoming -> base.filter { !it.checked && !it.dueDateIso.isNullOrBlank() && it.dueDateIso >= todayIso }
                .sortedWith(compareBy<TaskEntity> { it.dueDateIso }.thenBy { it.dueEpochMs ?: Long.MAX_VALUE })
            NavDestination.Completed -> base.filter { it.checked }
                .sortedByDescending { it.completedAtEpochMs ?: it.updatedAtEpochMs }
            NavDestination.AllTasks -> base.filter { !it.checked }
            is NavDestination.Project -> base.filter { !it.checked && it.projectId == dest.projectId }
            is NavDestination.Label -> base.filter { !it.checked && dest.name in it.labelsList() }
            NavDestination.Labels -> emptyList()
        }
        if (q.isEmpty()) return filtered
        return filtered.filter { task ->
            task.title.lowercase().contains(q) ||
                task.description.lowercase().contains(q) ||
                task.labelsCsv.lowercase().contains(q)
        }
    }
}

class PlanletViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as PlanletApp
    private val repo = app.repository
    private val prefs = app.preferences

    private val _destination = MutableStateFlow<NavDestination>(NavDestination.Today)
    private val _searchQuery = MutableStateFlow("")

    val uiState: StateFlow<PlanletUiState> = combine(
        _destination,
        _searchQuery,
        repo.accounts,
        repo.projects,
        repo.sections,
        repo.tasks,
        repo.syncState,
        repo.pendingOpsCount,
        prefs.settings
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val dest = arr[0] as NavDestination
        val query = arr[1] as String
        @Suppress("UNCHECKED_CAST")
        val accounts = arr[2] as List<AccountEntity>
        @Suppress("UNCHECKED_CAST")
        val projects = arr[3] as List<ProjectEntity>
        @Suppress("UNCHECKED_CAST")
        val sections = arr[4] as List<SectionEntity>
        @Suppress("UNCHECKED_CAST")
        val tasks = arr[5] as List<TaskEntity>
        val syncState = arr[6] as SyncState
        val pendingCount = arr[7] as Int
        val settings = arr[8] as UserSettings

        val todayIso = LocalDate.now().toString()
        val topLevel = tasks.filter { it.parentId.isNullOrBlank() }
        val activeTopLevel = topLevel.filter { !it.checked }
        val projectCounts = activeTopLevel.groupingBy { it.projectId }.eachCount()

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
            completed = topLevel.count { it.checked },
            allTasks = activeTopLevel.size
        )

        PlanletUiState(
            destination = dest,
            searchQuery = query,
            accounts = accounts,
            projects = projects,
            sections = sections,
            allTasks = tasks,
            counts = counts,
            projectCounts = projectCounts,
            labelCounts = labelCounts,
            syncState = syncState,
            pendingOpsCount = pendingCount,
            settings = settings
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PlanletUiState())

    init {
        viewModelScope.launch {
            repo.ensureLocalInbox(app.getString(R.string.nav_inbox))
        }
    }

    fun selectDestination(dest: NavDestination) {
        _destination.value = dest
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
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
            val current = _destination.value
            if (current is NavDestination.Project) {
                _destination.value = NavDestination.Today
            }
        }
    }

    fun saveTask(task: TaskEntity, previousProjectId: String? = null) {
        viewModelScope.launch {
            repo.saveTask(task, previousProjectId)
        }
    }

    fun toggleTaskChecked(taskId: String, checked: Boolean) {
        viewModelScope.launch {
            repo.toggleTaskChecked(taskId, checked)
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            repo.deleteTask(taskId)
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
            repo.saveTask(subtask, null)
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
            _destination.value = NavDestination.Project(created.id)
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            repo.deleteProject(projectId)
            if (_destination.value == NavDestination.Project(projectId)) {
                _destination.value = NavDestination.Today
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.setThemeMode(mode)
    }

    fun setLanguage(language: AppLanguage) {
        prefs.setLanguage(language)
    }

    fun setSyncInterval(minutes: Int) {
        prefs.setSyncIntervalMinutes(minutes)
        SyncWorker.schedulePeriodicSync(app, minutes)
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        prefs.setNotificationsEnabled(enabled)
        viewModelScope.launch {
            if (enabled) {
                app.reminderScheduler.rescheduleAll(app.database.dao())
            }
        }
    }
}
