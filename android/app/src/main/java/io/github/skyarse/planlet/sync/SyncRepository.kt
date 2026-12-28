package io.github.skyarse.planlet.sync

import android.content.Context
import io.github.skyarse.planlet.R
import io.github.skyarse.planlet.util.LocaleHelper
import java.io.IOException
import io.github.skyarse.planlet.caldav.CalDavClient
import io.github.skyarse.planlet.caldav.CalDavHttpException
import io.github.skyarse.planlet.caldav.DavXml
import io.github.skyarse.planlet.caldav.VtodoCodec
import io.github.skyarse.planlet.caldav.VtodoTaskInput
import io.github.skyarse.planlet.data.AccountEntity
import io.github.skyarse.planlet.data.AppPreferences
import io.github.skyarse.planlet.data.CredentialStore
import io.github.skyarse.planlet.data.HomeViewKeys
import io.github.skyarse.planlet.data.LocalIds
import io.github.skyarse.planlet.data.PendingOpEntity
import io.github.skyarse.planlet.data.PendingOpType
import io.github.skyarse.planlet.data.PlanletDao
import io.github.skyarse.planlet.data.ProjectEntity
import io.github.skyarse.planlet.data.SectionEntity
import io.github.skyarse.planlet.data.TaskEntity
import io.github.skyarse.planlet.data.UserSettings
import io.github.skyarse.planlet.notifications.ReminderScheduler
import io.github.skyarse.planlet.util.BackupManager
import io.github.skyarse.planlet.util.RecurrenceEngine
import io.github.skyarse.planlet.widget.PlanletWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

data class SyncState(
    val isSyncing: Boolean = false,
    val lastError: String? = null
)

data class TaskToggleResult(
    val task: TaskEntity,
    val rolledToDateIso: String? = null
)

class SyncRepository(
    private val context: Context,
    private val dao: PlanletDao,
    private val credentials: CredentialStore,
    private val reminderScheduler: ReminderScheduler,
    private val preferences: AppPreferences
) {
    private val syncMutex = Mutex()
    private val _syncState = MutableStateFlow(SyncState())
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    val accounts: Flow<List<AccountEntity>> = dao.observeAccounts()
    val projects: Flow<List<ProjectEntity>> = dao.observeProjects()
    val sections: Flow<List<SectionEntity>> = dao.observeAllSections()
    val tasks: Flow<List<TaskEntity>> = dao.observeAllTasks()
    val pendingOpsCount: Flow<Int> = dao.observePendingCount()

    suspend fun ensureLocalInbox(inboxName: String) = withContext(Dispatchers.IO) {
        if (dao.getProject(LocalIds.INBOX_PROJECT_ID) == null) {
            dao.upsertProject(
                ProjectEntity(
                    id = LocalIds.INBOX_PROJECT_ID,
                    accountId = null,
                    name = inboxName,
                    isLocal = true,
                    sortOrder = -1000
                )
            )
        }
    }

    suspend fun connectCalDavAccount(
        serverUrl: String,
        username: String,
        password: String
    ): Result<AccountEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUsername = username.trim()
            val client = CalDavClient(serverUrl, cleanUsername, password)
            val discovered = client.discover()
            val discoveredHomeCanon = DavXml.canonicalizeUrl(discovered.calendarHomeUrl, trailingSlash = true)
            syncMutex.withLock {
                val existing = dao.getAccounts().firstOrNull { acc ->
                    DavXml.canonicalizeUrl(acc.calendarHomeUrl, trailingSlash = true) == discoveredHomeCanon &&
                        acc.username.equals(cleanUsername, ignoreCase = true)
                }
                val isNew = existing == null
                val accountId = existing?.id ?: "caldav_${UUID.randomUUID()}"
                val account = AccountEntity(
                    id = accountId,
                    serverUrl = discovered.resolvedServerUrl,
                    calendarHomeUrl = discovered.calendarHomeUrl,
                    username = cleanUsername,
                    displayName = discovered.displayName.ifBlank { cleanUsername }
                )
                credentials.savePassword(accountId, password)
                dao.upsertAccount(account)
                try {
                    syncAccountInternal(account)
                } catch (e: Exception) {
                    if (isNew) {
                        dao.deleteAccountCascade(accountId)
                        credentials.removePassword(accountId)
                    }
                    throw e
                }
                reminderScheduler.rescheduleAll(dao)
                PlanletWidgetProvider.notifyDataChanged(context)
                dao.getAccount(accountId) ?: account
            }
        }
    }

    suspend fun disconnectAccount(accountId: String) = withContext(Dispatchers.IO) {
        val projects = dao.getProjectsByAccount(accountId)
        for (project in projects) {
            for (task in dao.getTasksByProject(project.id)) {
                reminderScheduler.cancelForTask(task.id)
            }
            cleanupDeletedProjectPreferences(project.id)
        }
        dao.deleteAccountCascade(accountId)
        credentials.removePassword(accountId)
    }

    suspend fun clearAllLocalData(inboxName: String) = withContext(Dispatchers.IO) {
        val accounts = dao.getAccounts()
        val tasks = dao.getActiveTasksWithDue()
        for (task in tasks) {
            reminderScheduler.cancelForTask(task.id)
        }
        dao.clearAllData()
        for (acc in accounts) {
            credentials.removePassword(acc.id)
        }
        preferences.update { s ->
            s.copy(
                homeViewKey = if (s.homeViewKey.startsWith(HomeViewKeys.PROJECT_PREFIX)) HomeViewKeys.TODAY else s.homeViewKey,
                datedPagesProjectId = "",
                widgetFilter = if (s.widgetFilter != UserSettings.WIDGET_FILTER_TODAY && s.widgetFilter != UserSettings.WIDGET_FILTER_ALL) {
                    UserSettings.WIDGET_FILTER_TODAY
                } else {
                    s.widgetFilter
                }
            )
        }
        ensureLocalInbox(inboxName)
        PlanletWidgetProvider.notifyDataChanged(context)
    }

    private fun cleanupDeletedProjectPreferences(projectId: String) {
        preferences.update { s ->
            s.copy(
                homeViewKey = if (s.homeViewKey == HomeViewKeys.forProject(projectId)) HomeViewKeys.TODAY else s.homeViewKey,
                datedPagesProjectId = if (s.datedPagesProjectId == projectId) "" else s.datedPagesProjectId,
                widgetFilter = if (s.widgetFilter == projectId) UserSettings.WIDGET_FILTER_TODAY else s.widgetFilter
            )
        }
    }

    suspend fun syncAll(): Result<Unit> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            _syncState.value = SyncState(isSyncing = true, lastError = null)
            try {
                val allAccounts = dao.getAccounts()
                var firstError: String? = null
                for (account in allAccounts) {
                    try {
                        val issue = syncAccountInternal(account)
                        if (firstError == null) firstError = issue
                    } catch (e: Exception) {
                        val msg = e.message ?: e.javaClass.simpleName
                        if (firstError == null) firstError = msg
                        dao.upsertAccount(account.copy(lastError = msg))
                    }
                }
                reminderScheduler.rescheduleAll(dao)
                PlanletWidgetProvider.notifyDataChanged(context)
                _syncState.value = SyncState(isSyncing = false, lastError = firstError)
                if (firstError != null) Result.failure(RuntimeException(firstError)) else Result.success(Unit)
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                _syncState.value = SyncState(isSyncing = false, lastError = msg)
                Result.failure(e)
            }
        }
    }

    // ---- Task mutations (offline-first) ----

    suspend fun saveTask(task: TaskEntity, previousProjectId: String? = null, placeAtTop: Boolean = false): TaskEntity = withContext(Dispatchers.IO) {
        val existing = dao.getTask(task.id)
        val now = maxOf(System.currentTimeMillis(), (existing?.updatedAtEpochMs ?: 0L) + 1L)
        val isNew = existing == null
        val effectiveSortOrder = if (isNew && task.sortOrder == 0) {
            val siblings = dao.getTasksByProject(task.projectId).filter { !it.checked && it.parentId == task.parentId }
            if (siblings.isEmpty()) 0
            else if (placeAtTop) (siblings.minOf { it.sortOrder }) - 1
            else (siblings.maxOf { it.sortOrder }) + 1
        } else {
            task.sortOrder
        }
        val project = dao.getProject(task.projectId)
        val oldProject = previousProjectId?.let { dao.getProject(it) }
        val isRemote = project != null && !project.isLocal && project.accountId != null
        val sameProjectEdit = existing != null && existing.projectId == task.projectId
        val preservedIcalUrl = if (sameProjectEdit && existing.icalUrl.isNotBlank()) existing.icalUrl else task.icalUrl
        val preservedEtag = if (sameProjectEdit && existing.etag.isNotBlank()) existing.etag else task.etag
        val preservedRawVtodo = if (sameProjectEdit && existing.rawVtodo.isNotBlank()) existing.rawVtodo else task.rawVtodo
        val movedAcrossRemoteProjects =
            oldProject != null && project != null &&
                oldProject.id != project.id &&
                !oldProject.isLocal && !project.isLocal &&
                oldProject.accountId == project.accountId &&
                preservedIcalUrl.isNotBlank()

        val updatedTask = task.copy(
            icalUrl = preservedIcalUrl,
            etag = preservedEtag,
            rawVtodo = preservedRawVtodo,
            sortOrder = effectiveSortOrder,
            updatedAtEpochMs = now,
            pendingSync = isRemote
        )
        dao.upsertTask(updatedTask)
        reminderScheduler.scheduleForTask(updatedTask, now)

        if (isRemote && project != null && project.accountId != null) {
            if (movedAcrossRemoteProjects) {
                dao.insertPendingOp(
                    PendingOpEntity(
                        accountId = project.accountId,
                        opType = PendingOpType.MOVE_TASK,
                        entityId = updatedTask.id,
                        targetProjectId = project.id,
                        icalUrl = updatedTask.icalUrl,
                        etag = updatedTask.etag
                    )
                )
            } else {
                // If moved from remote to a different account or local->remote, handle cleanly
                if (oldProject != null && oldProject.id != project.id && !oldProject.isLocal && oldProject.accountId != null && task.icalUrl.isNotBlank()) {
                    dao.insertPendingOp(
                        PendingOpEntity(
                            accountId = oldProject.accountId,
                            opType = PendingOpType.DELETE_TASK,
                            entityId = updatedTask.id,
                            icalUrl = task.icalUrl,
                            etag = task.etag
                        )
                    )
                    dao.upsertTask(updatedTask.copy(icalUrl = "", etag = ""))
                }
                dao.deletePendingOpsForEntity(updatedTask.id, PendingOpType.UPSERT_TASK)
                dao.insertPendingOp(
                    PendingOpEntity(
                        accountId = project.accountId,
                        opType = PendingOpType.UPSERT_TASK,
                        entityId = updatedTask.id,
                        targetProjectId = project.id
                    )
                )
            }
            SyncWorker.enqueueImmediateSync(context)
        } else if (oldProject != null && !oldProject.isLocal && oldProject.accountId != null && task.icalUrl.isNotBlank()) {
            // Moved from remote to local inbox: delete from remote
            dao.insertPendingOp(
                PendingOpEntity(
                    accountId = oldProject.accountId,
                    opType = PendingOpType.DELETE_TASK,
                    entityId = updatedTask.id,
                    icalUrl = task.icalUrl,
                    etag = task.etag
                )
            )
            dao.upsertTask(updatedTask.copy(icalUrl = "", etag = "", pendingSync = false))
            SyncWorker.enqueueImmediateSync(context)
        }
        if (previousProjectId != null && previousProjectId != updatedTask.projectId) {
            val subtasks = dao.getSubtasks(updatedTask.id)
            for (sub in subtasks) {
                if (sub.projectId != updatedTask.projectId) {
                    saveTask(
                        task = sub.copy(projectId = updatedTask.projectId, sectionId = null),
                        previousProjectId = sub.projectId
                    )
                }
            }
        }
        PlanletWidgetProvider.notifyDataChanged(context)
        updatedTask
    }

    suspend fun toggleTaskChecked(taskId: String, checked: Boolean): TaskToggleResult? = withContext(Dispatchers.IO) {
        val existing = dao.getTask(taskId) ?: return@withContext null
        val now = System.currentTimeMillis()
        if (checked && existing.rrule.isNotBlank()) {
            val advance = RecurrenceEngine.computeNextOccurrence(
                rrule = existing.rrule,
                currentDueDateIso = existing.dueDateIso,
                currentDueEpochMs = existing.dueEpochMs,
                dueHasTime = existing.dueHasTime
            )
            if (advance != null) {
                val rolled = existing.copy(
                    checked = false,
                    completedAtEpochMs = null,
                    dueDateIso = advance.nextDueDateIso,
                    dueEpochMs = advance.nextDueEpochMs,
                    dueHasTime = existing.dueHasTime || advance.requiresTime,
                    rrule = advance.updatedRrule
                )
                val saved = saveTask(rolled, existing.projectId)
                return@withContext TaskToggleResult(task = saved, rolledToDateIso = advance.nextDueDateIso)
            }
        }
        val updated = existing.copy(
            checked = checked,
            completedAtEpochMs = if (checked) now else null
        )
        TaskToggleResult(task = saveTask(updated, existing.projectId), rolledToDateIso = null)
    }

    suspend fun moveTaskToSection(taskId: String, sectionId: String?) = withContext(Dispatchers.IO) {
        val existing = dao.getTask(taskId) ?: return@withContext
        if (existing.sectionId == sectionId) return@withContext
        saveTask(existing.copy(sectionId = sectionId), existing.projectId)
    }

    suspend fun reorderTask(orderedTaskIds: List<String>, taskId: String, moveUp: Boolean) = withContext(Dispatchers.IO) {
        val index = orderedTaskIds.indexOf(taskId)
        if (index < 0) return@withContext
        val targetIndex = if (moveUp) index - 1 else index + 1
        if (targetIndex !in orderedTaskIds.indices) return@withContext

        val reordered = orderedTaskIds.toMutableList()
        val item = reordered.removeAt(index)
        reordered.add(targetIndex, item)

        // Reassign clean monotonic sort orders (synced to X-APPLE-SORT-ORDER)
        for ((pos, id) in reordered.withIndex()) {
            val existing = dao.getTask(id) ?: continue
            val newOrder = (pos + 1) * 10
            if (existing.sortOrder != newOrder) {
                saveTask(existing.copy(sortOrder = newOrder), existing.projectId)
            }
        }
    }

    suspend fun restoreDeletedTask(task: TaskEntity) = restoreDeletedTasks(listOf(task))

    suspend fun restoreDeletedTasks(tasks: List<TaskEntity>) = withContext(Dispatchers.IO) {
        for (task in tasks) {
            dao.deletePendingOpsForEntity(task.id, PendingOpType.DELETE_TASK)
            saveTask(task.copy(icalUrl = "", etag = ""), null)
        }
    }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val projects = dao.getProjects()
        val sections = projects.flatMap { dao.getSectionsByProject(it.id) }
        val tasks = projects.flatMap { dao.getTasksByProject(it.id) }
        BackupManager.exportToJson(projects, sections, tasks)
    }

    suspend fun importBackupJson(json: String): Int = withContext(Dispatchers.IO) {
        val payload = BackupManager.parseBackupForLocalImport(json)
        dao.importBackupTransaction(payload.projects, payload.sections, payload.tasks)
        for (t in payload.tasks) {
            reminderScheduler.scheduleForTask(t)
        }
        PlanletWidgetProvider.notifyDataChanged(context)
        payload.tasks.size
    }

    suspend fun deleteTask(taskId: String): Unit = withContext(Dispatchers.IO) {
        val task = dao.getTask(taskId) ?: return@withContext
        val subtasks = dao.getSubtasks(taskId)
        for (sub in subtasks) {
            deleteTask(sub.id)
        }
        val project = dao.getProject(task.projectId)
        reminderScheduler.cancelForTask(taskId)
        dao.deleteTaskById(taskId)
        dao.deletePendingOpsForEntity(taskId, PendingOpType.UPSERT_TASK)
        if (project != null && !project.isLocal && project.accountId != null && task.icalUrl.isNotBlank()) {
            dao.insertPendingOp(
                PendingOpEntity(
                    accountId = project.accountId,
                    opType = PendingOpType.DELETE_TASK,
                    entityId = task.id,
                    icalUrl = task.icalUrl,
                    etag = task.etag
                )
            )
            SyncWorker.enqueueImmediateSync(context)
        }
        PlanletWidgetProvider.notifyDataChanged(context)
    }

    // ---- Section mutations ----

    suspend fun createOrUpdateSection(projectId: String, name: String, existingId: String? = null): SectionEntity =
        withContext(Dispatchers.IO) {
            val project = dao.getProject(projectId)
            val existing = existingId?.let { dao.getSection(it) }
            val section = existing?.copy(name = name.trim()) ?: SectionEntity(
                id = UUID.randomUUID().toString(),
                projectId = projectId,
                name = name.trim()
            )
            dao.upsertSection(section)
            if (project != null && !project.isLocal && project.accountId != null) {
                dao.deletePendingOpsForEntity(section.id, PendingOpType.UPSERT_SECTION)
                dao.insertPendingOp(
                    PendingOpEntity(
                        accountId = project.accountId,
                        opType = PendingOpType.UPSERT_SECTION,
                        entityId = section.id,
                        targetProjectId = project.id
                    )
                )
                SyncWorker.enqueueImmediateSync(context)
            }
            section
        }

    suspend fun deleteSection(sectionId: String) = withContext(Dispatchers.IO) {
        val section = dao.getSection(sectionId) ?: return@withContext
        val project = dao.getProject(section.projectId)
        // Detach tasks in this section so they remain in the project
        for (task in dao.getTasksBySection(sectionId)) {
            saveTask(task.copy(sectionId = null), task.projectId)
        }
        dao.deleteSectionById(sectionId)
        dao.deletePendingOpsForEntity(sectionId, PendingOpType.UPSERT_SECTION)
        if (project != null && !project.isLocal && project.accountId != null && section.icalUrl.isNotBlank()) {
            dao.insertPendingOp(
                PendingOpEntity(
                    accountId = project.accountId,
                    opType = PendingOpType.DELETE_SECTION,
                    entityId = section.id,
                    icalUrl = section.icalUrl,
                    etag = section.etag
                )
            )
            SyncWorker.enqueueImmediateSync(context)
        }
    }

    // ---- Project mutations ----

    suspend fun createProject(
        accountId: String?,
        name: String,
        emoji: String,
        colorHex: String,
        description: String = ""
    ): ProjectEntity = withContext(Dispatchers.IO) {
        val slug = UUID.randomUUID().toString()
        val isLocal = accountId == null
        val project = ProjectEntity(
            id = if (isLocal) "local_$slug" else "pending_$slug",
            accountId = accountId,
            name = name.trim(),
            emoji = emoji.trim(),
            colorHex = colorHex.trim(),
            description = description.trim(),
            isLocal = isLocal
        )
        dao.upsertProject(project)
        if (!isLocal && accountId != null) {
            dao.insertPendingOp(
                PendingOpEntity(
                    accountId = accountId,
                    opType = PendingOpType.CREATE_PROJECT,
                    entityId = project.id,
                    payload = slug
                )
            )
            SyncWorker.enqueueImmediateSync(context)
        }
        project
    }

    suspend fun updateProject(project: ProjectEntity) = withContext(Dispatchers.IO) {
        dao.upsertProject(project)
        if (!project.isLocal && project.accountId != null && project.calendarUrl.isNotBlank()) {
            dao.deletePendingOpsForEntity(project.id, PendingOpType.UPDATE_PROJECT)
            dao.insertPendingOp(
                PendingOpEntity(
                    accountId = project.accountId,
                    opType = PendingOpType.UPDATE_PROJECT,
                    entityId = project.id
                )
            )
            SyncWorker.enqueueImmediateSync(context)
        }
    }

    suspend fun deleteProject(projectId: String) = withContext(Dispatchers.IO) {
        if (projectId == LocalIds.INBOX_PROJECT_ID) return@withContext
        val project = dao.getProject(projectId) ?: return@withContext
        for (task in dao.getTasksByProject(projectId)) {
            reminderScheduler.cancelForTask(task.id)
        }
        dao.deleteProjectCascade(projectId)
        cleanupDeletedProjectPreferences(projectId)
        if (!project.isLocal && project.accountId != null && project.calendarUrl.isNotBlank()) {
            dao.insertPendingOp(
                PendingOpEntity(
                    accountId = project.accountId,
                    opType = PendingOpType.DELETE_PROJECT,
                    entityId = project.id,
                    icalUrl = project.calendarUrl
                )
            )
            SyncWorker.enqueueImmediateSync(context)
        }
    }

    // ---- Internal CalDAV sync engine ----

    private suspend fun syncAccountInternal(account: AccountEntity): String? {
        val password = credentials.getPassword(account.id)
            ?: throw IllegalStateException("Missing credentials in Android Keystore for ${account.username}")
        val client = CalDavClient(account.serverUrl, account.username, password)

        val localized = LocaleHelper.localizeContext(context, preferences.settings.value.language)
        return AccountSync(
            dao = dao,
            cancelReminder = reminderScheduler::cancelForTask,
            cleanupDeletedProjectPreferences = ::cleanupDeletedProjectPreferences,
            enqueueSync = { SyncWorker.enqueueImmediateSync(context) },
            message = { localized.getString(it) }
        ).run(account, client)
    }
}

internal class AccountSync(
    private val dao: PlanletDao,
    private val cancelReminder: (String) -> Unit,
    private val cleanupDeletedProjectPreferences: (String) -> Unit,
    private val enqueueSync: () -> Unit,
    private val message: (Int) -> String
) {
    suspend fun run(account: AccountEntity, client: CalDavClient): String? {
        // 1. Flush offline queue first so local edits are preserved before pulling server state
        val nonFatalFlushError = flushPendingOps(account, client)

        // 2. Sync remote project list
        val remoteProjects = client.fetchProjects(account.calendarHomeUrl)
        val remoteByCanonUrl = remoteProjects.associateBy { DavXml.canonicalizeUrl(it.calendarUrl, trailingSlash = true) }
        val localProjects = dao.getProjectsByAccount(account.id)
        val pending = dao.getPendingOpsByAccount(account.id)
        val pendingProjects = pending.mapTo(mutableSetOf()) {
            if (it.opType == PendingOpType.CREATE_PROJECT) it.entityId else it.targetProjectId
        }
        val movingUrls = pending.filter { it.opType == PendingOpType.MOVE_TASK }.mapTo(mutableSetOf()) { it.icalUrl }

        for (local in localProjects) {
            // Only confirmed calendars can be deleted by a server listing.
            if (local.calendarUrl.isBlank() || local.id in pendingProjects) continue
            val canon = DavXml.canonicalizeUrl(local.calendarUrl, trailingSlash = true)
            if (canon !in remoteByCanonUrl) {
                for (t in dao.getTasksByProject(local.id)) {
                    cancelReminder(t.id)
                }
                dao.deleteProjectCascade(local.id)
                cleanupDeletedProjectPreferences(local.id)
            }
        }

        val activeProjects = mutableListOf<ProjectEntity>()
        for ((index, remote) in remoteProjects.withIndex()) {
            val canon = DavXml.canonicalizeUrl(remote.calendarUrl, trailingSlash = true)
            val existing = localProjects.firstOrNull { DavXml.canonicalizeUrl(it.calendarUrl, trailingSlash = true) == canon }
            val project = if (existing != null) {
                existing.copy(
                    name = remote.name,
                    description = remote.description,
                    emoji = remote.emoji,
                    colorHex = remote.colorHex,
                    calendarUrl = canon,
                    sortOrder = index
                )
            } else {
                ProjectEntity(
                    id = if (dao.getProject(canon) == null) canon else UUID.randomUUID().toString(),
                    accountId = account.id,
                    name = remote.name,
                    description = remote.description,
                    emoji = remote.emoji,
                    colorHex = remote.colorHex,
                    calendarUrl = canon,
                    syncToken = "",
                    sortOrder = index,
                    isLocal = false
                )
            }
            dao.upsertProject(project)
            activeProjects.add(project)
        }

        // 3. Sync tasks & sections for each project
        for (project in activeProjects) {
            syncProjectResources(client, project, movingUrls)
        }

        val refreshedName = if (account.displayName == account.username || !account.displayName.contains("@")) {
            client.fetchAccountLabel()?.takeIf { it.isNotBlank() } ?: account.displayName
        } else {
            account.displayName
        }

        dao.upsertAccount(
            account.copy(
                displayName = refreshedName,
                lastSyncEpochMs = System.currentTimeMillis(),
                lastError = nonFatalFlushError ?: ""
            )
        )
        return nonFatalFlushError
    }

    private suspend fun flushPendingOps(account: AccountEntity, client: CalDavClient): String? {
        var firstError: String? = null
        val ops = dao.getPendingOpsByAccount(account.id)
        val movingTasks = ops.filter { it.opType == PendingOpType.MOVE_TASK }.mapTo(mutableSetOf()) { it.entityId }
        for (op in ops) {
            try {
                when (op.opType) {
                    PendingOpType.CREATE_PROJECT -> {
                        val project = dao.getProject(op.entityId)
                        if (project != null) {
                            val calUrl = client.createProject(
                                calendarHomeUrl = account.calendarHomeUrl,
                                slug = op.payload.ifBlank { UUID.randomUUID().toString() },
                                name = project.name,
                                emoji = project.emoji,
                                description = project.description,
                                colorHex = project.colorHex.ifBlank { "#2563EB" }
                            )
                            val canon = DavXml.canonicalizeUrl(calUrl, trailingSlash = true)
                            // The local key is also used by queued moves, open editors and widgets.
                            dao.confirmProjectCreation(project.id, canon, op.id)
                            continue
                        }
                    }
                    PendingOpType.UPDATE_PROJECT -> {
                        val project = dao.getProject(op.entityId)
                        if (project != null && project.calendarUrl.isNotBlank()) {
                            client.updateProject(
                                calendarUrl = project.calendarUrl,
                                name = project.name,
                                emoji = project.emoji,
                                description = project.description,
                                colorHex = project.colorHex.ifBlank { "#2563EB" }
                            )
                        }
                    }
                    PendingOpType.DELETE_PROJECT -> {
                        if (op.icalUrl.isNotBlank()) {
                            client.deleteResource(op.icalUrl)
                        }
                    }
                    PendingOpType.UPSERT_SECTION -> {
                        val section = dao.getSection(op.entityId)
                        val project = section?.let { dao.getProject(it.projectId) }
                        if (section != null && project != null && project.accountId == account.id) {
                            if (project.calendarUrl.isBlank()) continue
                            pushSection(client, project, section)
                        }
                    }
                    PendingOpType.DELETE_SECTION -> {
                        if (op.icalUrl.isNotBlank()) {
                            client.deleteResource(op.icalUrl)
                        }
                    }
                    PendingOpType.UPSERT_TASK -> {
                        val task = dao.getTask(op.entityId)
                        val project = task?.let { dao.getProject(it.projectId) }
                        if (task != null && project != null && project.accountId == account.id) {
                            if (task.id in movingTasks || project.calendarUrl.isBlank()) continue
                            pushTaskWithConflictRetry(client, project, task)
                        }
                    }
                    PendingOpType.MOVE_TASK -> {
                        val task = dao.getTask(op.entityId)
                        val target = task?.let { dao.getProject(it.projectId) }
                        if (task != null && target == null) {
                            val error = message(R.string.caldav_move_pending)
                            dao.markPendingOpFailed(op.id, error)
                            if (firstError == null) firstError = error
                            continue
                        }
                        if (task != null && target != null && target.accountId == account.id) {
                            if (target.calendarUrl.isBlank()) continue
                            val destUrl = "${target.calendarUrl}${task.id}.ics"
                            if (task.icalUrl.isNotBlank() && task.icalUrl != destUrl) {
                                val body = VtodoCodec.serializeTask(taskInput(task))
                                val etag = client.moveVtodo(task.icalUrl, destUrl, body, task.etag)
                                // A failed follow-up PUT must retry at the destination, never repeat MOVE.
                                dao.recordTaskMove(task.id, destUrl, etag)
                            }
                            val moved = dao.getTask(task.id)
                            if (moved != null && moved.projectId == target.id) {
                                pushTaskWithConflictRetry(client, target, moved)
                            }
                            movingTasks.remove(task.id)
                        }
                    }
                    PendingOpType.DELETE_TASK -> {
                        if (op.icalUrl.isNotBlank() && !client.deleteTask(op.icalUrl, op.etag)) {
                            // Even an unchanged remote task may have no ETag and no delta to pull.
                            dao.invalidateProjectToken(account.id, op.icalUrl)
                            if (firstError == null) firstError = message(R.string.caldav_delete_conflict)
                        }
                    }
                }
                dao.deletePendingOp(op.id)
            } catch (e: CalDavHttpException) {
                val isPermanentHttp = e.statusCode in listOf(400, 403, 404, 405, 410)
                if (op.opType == PendingOpType.CREATE_PROJECT || op.opType == PendingOpType.MOVE_TASK) {
                    dao.markPendingOpFailed(op.id, e.message ?: "HTTP ${e.statusCode}")
                    if (!isPermanentHttp && e.statusCode != 412) throw e
                    if (firstError == null) {
                        val reason = if (op.opType == PendingOpType.CREATE_PROJECT) {
                            R.string.caldav_project_pending
                        } else {
                            R.string.caldav_move_pending
                        }
                        firstError = "${message(reason)} (HTTP ${e.statusCode})"
                    }
                } else if (isPermanentHttp) {
                    // Non-retryable rejection: drop op, clear pendingSync only if no newer local mutation is queued
                    dao.deletePendingOp(op.id)
                    if (op.opType == PendingOpType.UPSERT_TASK &&
                        dao.countPendingTaskMutations(op.entityId) == 0
                    ) {
                        dao.clearTaskPendingSync(op.entityId)
                    }
                    if (firstError == null) {
                        firstError = e.message ?: "HTTP ${e.statusCode}"
                    }
                } else {
                    dao.markPendingOpFailed(op.id, e.message ?: "HTTP ${e.statusCode}")
                    throw e
                }
            } catch (e: Exception) {
                dao.markPendingOpFailed(op.id, e.message ?: e.javaClass.simpleName)
                throw e
            }
        }
        return firstError
    }

    private suspend fun pushSection(
        client: CalDavClient,
        project: ProjectEntity,
        section: SectionEntity
    ) {
        val url = section.icalUrl.ifBlank { "${project.calendarUrl}${section.id}.ics" }
        val body = VtodoCodec.serializeSection(VtodoCodec.parseFirst(section.rawVtodo)?.uid ?: section.id, section.name)
        val newEtag = try {
            client.putVtodo(url, body, section.etag.ifBlank { null })
        } catch (e: CalDavHttpException) {
            if (e.statusCode != 412) throw e
            throw syncConflict()
        }
        val finalized = dao.finalizeSectionSync(
            sectionId = section.id,
            expectedName = section.name,
            icalUrl = url,
            etag = newEtag,
            rawVtodo = body
        )
        if (!finalized && dao.getSection(section.id) == null && section.icalUrl.isBlank()) {
            // Section was deleted locally while its initial PUT was in flight; clean up remote copy
            runCatching { client.deleteTask(url, newEtag) }
        }
    }

    private suspend fun pushTaskWithConflictRetry(
        client: CalDavClient,
        project: ProjectEntity,
        task: TaskEntity
    ) {
        val url = task.icalUrl.ifBlank { "${project.calendarUrl}${task.id}.ics" }
        val upload = client.putTask(url, taskInput(task), task.etag) ?: throw syncConflict()
        val mergedTask = upload.merged?.let { merged ->
            val ids = calendarIds(project.id)
            val related = merged.parentOrSectionId?.let { ids.localId(it) }
            val section = related?.takeIf { dao.getSection(it)?.projectId == project.id }
            task.copy(
                title = merged.title, description = merged.description, priority = merged.priority,
                dueDateIso = merged.dueDateIso, dueEpochMs = merged.dueEpochMs, dueHasTime = merged.dueHasTime,
                checked = merged.checked, completedAtEpochMs = merged.completedAtEpochMs,
                pinned = merged.pinned, labelsCsv = merged.labels.joinToString(","),
                sectionId = section, parentId = if (section == null) related else null,
                rrule = merged.rrule, sortOrder = merged.sortOrder, reminderMinutesBefore = merged.reminderMinutesBefore
            )
        }
        val finalized = dao.finalizeTaskSync(
            taskId = task.id,
            expectedUpdatedAtEpochMs = task.updatedAtEpochMs,
            icalUrl = url,
            etag = upload.etag,
            rawVtodo = upload.body,
            mergedTask = mergedTask
        )
        if (!finalized) {
            if (dao.getTask(task.id) == null) {
                // Task was deleted locally while its initial PUT was in flight; remove the newly created remote VTODO
                if (task.icalUrl.isBlank()) {
                    runCatching { client.deleteTask(url, upload.etag) }
                }
            } else {
                // A newer local edit landed while this PUT was in flight; ensure a follow-up sync runs
                enqueueSync()
            }
        }
    }

    private suspend fun syncProjectResources(client: CalDavClient, project: ProjectEntity, movingUrls: Set<String>) {
        val existingTasks = dao.getTasksByProject(project.id)
        val existingSections = dao.getSectionsByProject(project.id)

        val ids = CalendarIds(project.id, existingTasks, existingSections)
        val tasksByUrl = existingTasks.associateBy { it.icalUrl }
        val sectionsByUrl = existingSections.associateBy { it.icalUrl }

        // Initial load: single REPORT fetches all VTODOs at once
        if (existingTasks.isEmpty() && existingSections.isEmpty() && project.syncToken.isBlank()) {
            val resources = client.fetchAllVtodos(project.calendarUrl)
            for (res in resources) {
                if (res.icalUrl in movingUrls) continue
                upsertRemoteResource(project.id, ids, res.icalUrl, res.etag, res.vtodoContent)
            }
            resolveOutOfOrderSectionLinks(project.id)
            val token = client.fetchProjectSyncToken(project.calendarUrl)
            if (token.isNotBlank()) {
                dao.upsertProject(project.copy(syncToken = token))
            }
            return
        }

        // Try incremental sync-collection when we have a sync token
        if (project.syncToken.isNotBlank()) {
            try {
                val delta = client.syncCollection(project.calendarUrl, project.syncToken)
                for (deletedUrl in delta.deletedUrls) {
                    deleteLocalResource(tasksByUrl[deletedUrl], sectionsByUrl[deletedUrl])
                }
                for (entry in delta.updatedUrls) {
                    if (entry.icalUrl in movingUrls) continue
                    val localTask = tasksByUrl[entry.icalUrl]
                    if (localTask != null && localTask.pendingSync) continue
                    if (localTask != null && entry.etag.isNotBlank() && localTask.etag == entry.etag) continue
                    val localSection = sectionsByUrl[entry.icalUrl]
                    if (localSection != null && entry.etag.isNotBlank() && localSection.etag == entry.etag) continue

                    val fetched = client.getVtodo(entry.icalUrl)
                    upsertRemoteResource(project.id, ids, fetched.icalUrl, fetched.etag.ifBlank { entry.etag }, fetched.vtodoContent)
                }
                resolveOutOfOrderSectionLinks(project.id)
                val newToken = delta.newSyncToken ?: ""
                if (newToken != project.syncToken) {
                    dao.upsertProject(project.copy(syncToken = newToken))
                }
                return
            } catch (_: Exception) {
                // Fall back to ETag diff sync (e.g. token expired or server doesn't support sync-collection)
            }
        }

        // ETag diff sync fallback
        val remoteEtags = client.fetchEtagMap(project.calendarUrl)
        val remoteByCanon = remoteEtags.associateBy { DavXml.canonicalizeUrl(it.icalUrl) }

        for (localTask in existingTasks) {
            if (localTask.pendingSync || localTask.icalUrl.isBlank()) continue
            if (DavXml.canonicalizeUrl(localTask.icalUrl) !in remoteByCanon) {
                cancelReminder(localTask.id)
                dao.deleteTaskById(localTask.id)
            }
        }
        for (localSection in existingSections) {
            if (localSection.icalUrl.isBlank()) continue
            if (DavXml.canonicalizeUrl(localSection.icalUrl) !in remoteByCanon) {
                dao.clearSectionForTasks(localSection.id)
                dao.deleteSectionById(localSection.id)
            }
        }

        for (entry in remoteEtags) {
            if (entry.icalUrl in movingUrls) continue
            val localTask = tasksByUrl[entry.icalUrl]
            if (localTask != null && localTask.pendingSync) continue
            if (localTask != null && entry.etag.isNotBlank() && localTask.etag == entry.etag) continue
            val localSection = sectionsByUrl[entry.icalUrl]
            if (localSection != null && entry.etag.isNotBlank() && localSection.etag == entry.etag) continue

            val fetched = client.getVtodo(entry.icalUrl)
            upsertRemoteResource(project.id, ids, fetched.icalUrl, fetched.etag.ifBlank { entry.etag }, fetched.vtodoContent)
        }
        resolveOutOfOrderSectionLinks(project.id)
        val token = client.fetchProjectSyncToken(project.calendarUrl)
        if (token != project.syncToken) {
            dao.upsertProject(project.copy(syncToken = token))
        }
    }

    private fun syncConflict() = IOException(
        message(R.string.caldav_conflict)
    )

    private suspend fun calendarIds(projectId: String) =
        CalendarIds(projectId, dao.getTasksByProject(projectId), dao.getSectionsByProject(projectId))

    private suspend fun upsertRemoteResource(
        projectId: String,
        ids: CalendarIds,
        icalUrl: String,
        etag: String,
        vtodoContent: String
    ) {
        val parsedList = VtodoCodec.parseAll(vtodoContent)
        for (parsed in parsedList) {
            val localId = ids.localId(parsed.uid)
            if (parsed.isSection) {
                val existing = dao.getSection(localId)
                dao.upsertSection(
                    SectionEntity(
                        id = localId,
                        projectId = projectId,
                        name = parsed.title,
                        icalUrl = icalUrl,
                        etag = etag,
                        rawVtodo = parsed.rawVtodo,
                        sortOrder = existing?.sortOrder ?: parsed.sortOrder
                    )
                )
            } else {
                val existing = dao.getTask(localId)
                if (existing != null && existing.pendingSync) continue
                val related = parsed.relatedParentId?.let { ids.localId(it) }
                val relatedIsSection = related != null && dao.getSection(related) != null
                dao.upsertTask(
                    TaskEntity(
                        id = localId,
                        projectId = projectId,
                        sectionId = if (relatedIsSection) related else null,
                        parentId = if (!relatedIsSection) related else null,
                        title = parsed.title,
                        description = parsed.description,
                        dueDateIso = parsed.dueDateIso,
                        dueEpochMs = parsed.dueEpochMs,
                        dueHasTime = parsed.dueHasTime,
                        priority = parsed.priority,
                        checked = parsed.checked,
                        completedAtEpochMs = parsed.completedAtEpochMs,
                        pinned = parsed.pinned,
                        labelsCsv = parsed.labels.joinToString(","),
                        rrule = parsed.rrule,
                        reminderMinutesBefore = parsed.reminderMinutesBefore,
                        icalUrl = icalUrl,
                        etag = etag,
                        rawVtodo = parsed.rawVtodo,
                        sortOrder = parsed.sortOrder,
                        createdAtEpochMs = parsed.createdAtEpochMs ?: existing?.createdAtEpochMs ?: System.currentTimeMillis(),
                        updatedAtEpochMs = System.currentTimeMillis(),
                        pendingSync = false
                    )
                )
            }
        }
    }

    private suspend fun deleteLocalResource(previous: TaskEntity?, section: SectionEntity?) {
        val task = previous?.let { dao.getTask(it.id) }
        if (task != null && !task.pendingSync) {
            cancelReminder(task.id)
            dao.deleteTaskById(task.id)
            return
        }
        if (section != null) {
            dao.clearSectionForTasks(section.id)
            dao.deleteSectionById(section.id)
        }
    }

    private suspend fun resolveOutOfOrderSectionLinks(projectId: String) {
        val sectionIds = dao.getSectionsByProject(projectId).map { it.id }.toSet()
        if (sectionIds.isEmpty()) return
        for (task in dao.getTasksByProject(projectId)) {
            val parent = task.parentId
            if (!parent.isNullOrBlank() && parent in sectionIds) {
                dao.attachTaskToSection(task.id, parent)
            }
        }
    }

    private suspend fun taskInput(task: TaskEntity): VtodoTaskInput {
        val parentUid = task.parentId?.takeIf { it.isNotBlank() }?.let {
            dao.getTask(it)?.let { parent -> VtodoCodec.parseFirst(parent.rawVtodo)?.uid ?: parent.id }
        } ?: task.sectionId?.takeIf { it.isNotBlank() }?.let {
            dao.getSection(it)?.let { section -> VtodoCodec.parseFirst(section.rawVtodo)?.uid ?: section.id }
        }
        return VtodoTaskInput(
            uid = VtodoCodec.parseFirst(task.rawVtodo)?.uid ?: task.id,
            title = task.title,
            description = task.description,
            dueDateIso = task.dueDateIso,
            dueEpochMs = task.dueEpochMs,
            dueHasTime = task.dueHasTime,
            priority = task.priority,
            checked = task.checked,
            completedAtEpochMs = task.completedAtEpochMs,
            pinned = task.pinned,
            labels = task.labelsList(),
            parentOrSectionId = parentUid,
            rrule = task.rrule,
            sortOrder = task.sortOrder,
            createdAtEpochMs = task.createdAtEpochMs,
            reminderMinutesBefore = task.reminderMinutesBefore,
            existingRawVtodo = task.rawVtodo
        )
    }
}

// Existing rows keep their primary keys, including queued operations and widget links.
// New resources and out-of-order RELATED-TO references share a calendar-scoped key.
internal class CalendarIds(
    private val projectId: String,
    tasks: List<TaskEntity>,
    sections: List<SectionEntity>
) {
    private val known = buildMap {
        for (task in tasks) put(VtodoCodec.parseFirst(task.rawVtodo)?.uid ?: task.id, task.id)
        for (section in sections) put(VtodoCodec.parseFirst(section.rawVtodo)?.uid ?: section.id, section.id)
    }

    fun localId(uid: String): String = known[uid] ?: UUID.nameUUIDFromBytes(
        "$projectId\u0000$uid".toByteArray(Charsets.UTF_8)
    ).toString()
}
