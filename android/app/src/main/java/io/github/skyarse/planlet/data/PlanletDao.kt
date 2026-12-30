package io.github.skyarse.planlet.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface PlanletDao {
    // Accounts
    @Query("SELECT * FROM accounts ORDER BY id ASC")
    fun observeAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY id ASC")
    suspend fun getAccounts(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id LIMIT 1")
    suspend fun getAccount(id: String): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAccount(account: AccountEntity)

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun deleteAccount(id: String)

    // Projects
    @Query("SELECT * FROM projects ORDER BY isLocal DESC, sortOrder ASC, name COLLATE NOCASE ASC")
    fun observeProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects ORDER BY isLocal DESC, sortOrder ASC, name COLLATE NOCASE ASC")
    suspend fun getProjects(): List<ProjectEntity>

    @Query("SELECT * FROM projects WHERE accountId = :accountId")
    suspend fun getProjectsByAccount(accountId: String): List<ProjectEntity>

    @Query("SELECT * FROM projects WHERE id = :id LIMIT 1")
    suspend fun getProject(id: String): ProjectEntity?

    @Query("SELECT * FROM projects WHERE calendarUrl = :calendarUrl LIMIT 1")
    suspend fun getProjectByUrl(calendarUrl: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProject(project: ProjectEntity)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteProjectById(id: String)

    // Sections
    @Query("SELECT * FROM sections ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    fun observeAllSections(): Flow<List<SectionEntity>>

    @Query("SELECT * FROM sections WHERE projectId = :projectId ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    suspend fun getSectionsByProject(projectId: String): List<SectionEntity>

    @Query("SELECT * FROM sections WHERE id = :id LIMIT 1")
    suspend fun getSection(id: String): SectionEntity?

    @Query("SELECT * FROM sections WHERE icalUrl = :icalUrl LIMIT 1")
    suspend fun getSectionByIcalUrl(icalUrl: String): SectionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSection(section: SectionEntity)

    @Query("DELETE FROM sections WHERE id = :id")
    suspend fun deleteSectionById(id: String)

    @Query("DELETE FROM sections WHERE projectId = :projectId")
    suspend fun deleteSectionsByProject(projectId: String)

    // Tasks
    @Query("SELECT * FROM tasks ORDER BY checked ASC, pinned DESC, priority DESC, sortOrder ASC, createdAtEpochMs ASC")
    fun observeAllTasks(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE projectId = :projectId")
    suspend fun getTasksByProject(projectId: String): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :id LIMIT 1")
    suspend fun getTask(id: String): TaskEntity?

    @Query("SELECT * FROM tasks WHERE icalUrl = :icalUrl LIMIT 1")
    suspend fun getTaskByIcalUrl(icalUrl: String): TaskEntity?

    @Query("SELECT * FROM tasks WHERE parentId = :parentId")
    suspend fun getSubtasks(parentId: String): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE sectionId = :sectionId")
    suspend fun getTasksBySection(sectionId: String): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE checked = 0 AND dueDateIso IS NOT NULL AND dueDateIso != ''")
    suspend fun getActiveTasksWithDue(): List<TaskEntity>

    @Query("SELECT id FROM tasks")
    suspend fun getAllTaskIds(): List<String>

    @Query("SELECT * FROM tasks WHERE checked = 0 AND NOT EXISTS (SELECT 1 FROM tasks AS parent WHERE parent.id = tasks.parentId AND parent.checked = 0) ORDER BY dueDateIso IS NULL ASC, dueDateIso ASC, pinned DESC, priority DESC, sortOrder ASC")
    fun getActiveTopLevelTasksSync(): List<TaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: TaskEntity)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteTaskById(id: String)

    @Query("DELETE FROM tasks WHERE projectId = :projectId")
    suspend fun deleteTasksByProject(projectId: String)

    @Query("UPDATE tasks SET sectionId = :sectionId, parentId = NULL WHERE id = :taskId")
    suspend fun attachTaskToSection(taskId: String, sectionId: String)

    @Query("UPDATE tasks SET sectionId = NULL WHERE sectionId = :sectionId")
    suspend fun clearSectionForTasks(sectionId: String)

    @Query("UPDATE tasks SET pendingSync = 0 WHERE id = :taskId")
    suspend fun clearTaskPendingSync(taskId: String)

    @Query("SELECT COUNT(*) FROM pending_ops WHERE entityId = :entityId AND opType IN ('UPSERT_TASK', 'MOVE_TASK')")
    suspend fun countPendingTaskMutations(entityId: String): Int

    @Query("SELECT * FROM pending_ops WHERE entityId = :id ORDER BY id")
    suspend fun getPendingOpsForEntity(id: String): List<PendingOpEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM pending_ops WHERE id = :id)")
    suspend fun hasPendingOp(id: Long): Boolean

    // Keep the entire tree and its outbox in one transaction. Never call Android services in it.
    @Transaction
    suspend fun saveTaskTree(
        root: TaskEntity, previousProjectId: String?, placeAtTop: Boolean, restoring: Boolean,
        cascadeCompletion: Boolean = false
    ): List<TaskEntity> {
        val project = checkNotNull(getProject(root.projectId))
        val account = project.accountId?.takeUnless { project.isLocal }
        val priorCompletion = if (cascadeCompletion) getTask(root.id)?.completedAtEpochMs else null
        val saved = mutableListOf<TaskEntity>()
        val todo = ArrayDeque<TaskEntity>()
        val visited = mutableSetOf<String>()
        todo.add(root)
        while (todo.isNotEmpty()) {
            val task = todo.removeFirst()
            if (!visited.add(task.id)) continue
            val existing = getTask(task.id)
            val previous = existing?.projectId ?: if (task.id == root.id) previousProjectId else null
            val moving = previous != null && previous != project.id
            if (moving) {
                for (child in getSubtasks(task.id)) {
                    if (child.projectId == previous) todo.add(child.copy(projectId = project.id, sectionId = null))
                }
            } else if (cascadeCompletion) {
                for (child in getSubtasks(task.id)) {
                    if (child.projectId != project.id || child.checked == root.checked) continue
                    // Reopening the parent must not undo an earlier, independent completion.
                    if (!root.checked && child.completedAtEpochMs != priorCompletion) continue
                    todo.add(child.copy(checked = root.checked, completedAtEpochMs = root.completedAtEpochMs))
                }
            }
            val old = if (moving) getProject(previous) else null
            val undo = if (restoring) getPendingOpsForEntity(task.id).firstOrNull {
                it.opType == PendingOpType.DELETE_TASK && it.targetProjectId.isBlank() && it.accountId == account
            } else null
            if (undo != null) deletePendingOp(undo.id)
            val url = if (restoring) undo?.icalUrl.orEmpty() else (existing ?: task).icalUrl
            val etag = if (restoring) undo?.etag.orEmpty() else (existing ?: task).etag
            val transfer = old?.accountId != null && old.accountId != account && url.isNotBlank()
            val sameAccountMove = account != null && old?.accountId == account && url.isNotBlank()
            val order = if (!restoring && existing == null && task.sortOrder == 0) {
                val siblings = getTasksByProject(project.id).filter { !it.checked && it.parentId == task.parentId }
                if (siblings.isEmpty()) 0
                else if (placeAtTop) siblings.minOf { it.sortOrder } - 1
                else siblings.maxOf { it.sortOrder } + 1
            } else task.sortOrder
            val updated = task.copy(
                icalUrl = if (transfer || account == null) "" else url,
                etag = if (transfer || account == null) "" else etag,
                rawVtodo = (existing ?: task).rawVtodo,
                sortOrder = order,
                updatedAtEpochMs = maxOf(System.currentTimeMillis(), (existing?.updatedAtEpochMs ?: 0L) + 1),
                pendingSync = account != null
            )
            upsertTask(updated)
            deletePendingOpsForEntity(task.id, PendingOpType.UPSERT_TASK)
            if (moving) deletePendingOpsForEntity(task.id, PendingOpType.MOVE_TASK)
            if (transfer) {
                insertPendingOp(PendingOpEntity(
                    accountId = old.accountId, opType = PendingOpType.DELETE_TASK,
                    entityId = task.id, icalUrl = url, etag = etag, targetProjectId = project.id
                ))
            }
            if (account != null) {
                insertPendingOp(PendingOpEntity(
                    accountId = account,
                    opType = if (sameAccountMove) PendingOpType.MOVE_TASK else PendingOpType.UPSERT_TASK,
                    entityId = task.id, targetProjectId = project.id,
                    icalUrl = if (sameAccountMove) url else "", etag = if (sameAccountMove) etag else ""
                ))
            }
            saved.add(updated)
        }
        return saved
    }

    @Transaction
    suspend fun restoreTaskTree(tasks: List<TaskEntity>): List<TaskEntity> {
        val restored = mutableListOf<TaskEntity>()
        for (task in tasks) {
            if (getTask(task.id) == null && getProject(task.projectId) != null) {
                restored.addAll(saveTaskTree(task, null, false, restoring = true))
            }
        }
        return restored
    }

    @Transaction
    suspend fun deleteTaskTree(id: String): List<String> {
        val removed = mutableSetOf<String>()
        val todo = ArrayDeque<String>()
        todo.add(id)
        while (todo.isNotEmpty()) {
            val task = getTask(todo.removeFirst()) ?: continue
            if (!removed.add(task.id)) continue
            getSubtasks(task.id).forEach { todo.add(it.id) }
            val account = getProject(task.projectId)?.accountId
            deletePendingOpsForEntity(task.id, PendingOpType.UPSERT_TASK)
            deletePendingOpsForEntity(task.id, PendingOpType.MOVE_TASK)
            if (account != null && task.icalUrl.isNotBlank()) {
                insertPendingOp(PendingOpEntity(
                    accountId = account, opType = PendingOpType.DELETE_TASK,
                    entityId = task.id, icalUrl = task.icalUrl, etag = task.etag
                ))
            }
            deleteTaskById(task.id)
        }
        return removed.toList()
    }

    @Transaction
    suspend fun applyRemoteTask(expected: TaskEntity?, incoming: TaskEntity?): Boolean {
        val id = (expected ?: incoming ?: return false).id
        if (expected?.pendingSync == true || getTask(id) != expected) return false
        if (getPendingOpsForEntity(id).any {
                it.opType != PendingOpType.DELETE_TASK || it.icalUrl == (incoming ?: expected)?.icalUrl
            }) return false
        if (incoming == null) deleteTaskById(id) else {
            if (getProject(incoming.projectId) == null) return false
            upsertTask(incoming)
        }
        return true
    }

    @Transaction
    suspend fun applyRemoteProject(expected: ProjectEntity?, incoming: ProjectEntity): Boolean {
        if (getAccount(incoming.accountId ?: return false) == null || getProject(incoming.id) != expected) return false
        upsertProject(incoming)
        return true
    }

    @Transaction
    suspend fun updateExistingAccount(account: AccountEntity) {
        if (getAccount(account.id) != null) upsertAccount(account)
    }

    @Transaction
    suspend fun deleteMissingProject(project: ProjectEntity): List<String>? {
        if (getProject(project.id) != project) return null
        val tasks = getTasksByProject(project.id)
        if (tasks.any { it.pendingSync }) return null
        if (project.accountId != null && getPendingOpsByAccount(project.accountId).any {
                it.targetProjectId == project.id || it.entityId == project.id
            }) return null
        deleteProjectCascade(project.id)
        return tasks.map { it.id }
    }

    @Transaction
    suspend fun saveSyncToken(projectId: String, token: String) {
        val current = getProject(projectId) ?: return
        upsertProject(current.copy(syncToken = token))
    }

    @Transaction
    suspend fun finalizeTaskSync(
        taskId: String,
        expectedUpdatedAtEpochMs: Long,
        icalUrl: String,
        etag: String,
        rawVtodo: String,
        mergedTask: TaskEntity? = null,
        expectedProjectId: String? = null
    ): Boolean {
        val current = getTask(taskId) ?: return false
        if (expectedProjectId != null && current.projectId != expectedProjectId) return false
        return if (current.updatedAtEpochMs == expectedUpdatedAtEpochMs) {
            upsertTask(
                (mergedTask ?: current).copy(
                    icalUrl = icalUrl,
                    etag = etag,
                    rawVtodo = rawVtodo,
                    pendingSync = false
                )
            )
            true
        } else {
            // Keep the old merge baseline for a concurrent edit until it too has been reconciled.
            if (mergedTask != null) return false
            // A newer local edit occurred while the network request was in flight:
            // preserve the newer local fields and keep pendingSync = true, while recording
            // the latest server metadata so the follow-up sync pushes cleanly.
            upsertTask(
                current.copy(
                    icalUrl = icalUrl,
                    etag = etag,
                    rawVtodo = rawVtodo,
                    pendingSync = true
                )
            )
            false
        }
    }

    @Transaction
    suspend fun finalizeSectionSync(
        sectionId: String,
        expectedName: String,
        icalUrl: String,
        etag: String,
        rawVtodo: String
    ): Boolean {
        val current = getSection(sectionId) ?: return false
        upsertSection(
            current.copy(
                icalUrl = icalUrl,
                etag = etag,
                rawVtodo = rawVtodo
            )
        )
        return current.name == expectedName
    }

    @Transaction
    suspend fun importBackupTransaction(
        projects: List<ProjectEntity>,
        sections: List<SectionEntity>,
        tasks: List<TaskEntity>
    ) {
        for (p in projects) upsertProject(p)
        for (s in sections) upsertSection(s)
        for (t in tasks) upsertTask(t)
    }

    // Pending offline operations
    @Query("SELECT * FROM pending_ops ORDER BY id ASC")
    fun observePendingOps(): Flow<List<PendingOpEntity>>

    @Query("SELECT * FROM pending_ops WHERE accountId = :accountId ORDER BY id ASC")
    suspend fun getPendingOpsByAccount(accountId: String): List<PendingOpEntity>

    @Query("SELECT COUNT(*) FROM pending_ops")
    fun observePendingCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPendingOp(op: PendingOpEntity): Long

    @Query("DELETE FROM pending_ops WHERE id = :id")
    suspend fun deletePendingOp(id: Long)

    @Query("DELETE FROM pending_ops WHERE accountId = :accountId")
    suspend fun deletePendingOpsByAccount(accountId: String)

    @Query("DELETE FROM pending_ops WHERE entityId = :entityId AND opType = :opType")
    suspend fun deletePendingOpsForEntity(entityId: String, opType: String)

    @Query("UPDATE pending_ops SET retryCount = retryCount + 1, lastError = :error WHERE id = :id")
    suspend fun markPendingOpFailed(id: Long, error: String)

    @Transaction
    suspend fun confirmProjectCreation(projectId: String, calendarUrl: String, opId: Long) {
        getProject(projectId)?.let { upsertProject(it.copy(calendarUrl = calendarUrl)) }
        deletePendingOp(opId)
    }

    @Query("UPDATE tasks SET icalUrl = :url, etag = :etag WHERE id = :taskId")
    suspend fun recordTaskMove(taskId: String, url: String, etag: String)

    @Query("UPDATE projects SET syncToken = '' WHERE accountId = :accountId AND calendarUrl != '' AND instr(:url, calendarUrl) = 1")
    suspend fun invalidateProjectToken(accountId: String, url: String)

    @Transaction
    suspend fun deleteProjectCascade(projectId: String) {
        deleteTasksByProject(projectId)
        deleteSectionsByProject(projectId)
        deleteProjectById(projectId)
    }

    @Query("DELETE FROM tasks")
    suspend fun deleteAllTasks()

    @Query("DELETE FROM sections")
    suspend fun deleteAllSections()

    @Query("DELETE FROM projects")
    suspend fun deleteAllProjects()

    @Query("DELETE FROM accounts")
    suspend fun deleteAllAccounts()

    @Query("DELETE FROM pending_ops")
    suspend fun deleteAllPendingOps()

    @Transaction
    suspend fun clearAllData() {
        deleteAllTasks()
        deleteAllSections()
        deleteAllProjects()
        deleteAllPendingOps()
        deleteAllAccounts()
    }

    @Transaction
    suspend fun deleteAccountCascade(accountId: String) {
        val projects = getProjectsByAccount(accountId)
        for (p in projects) {
            deleteProjectCascade(p.id)
        }
        deletePendingOpsByAccount(accountId)
        deleteAccount(accountId)
    }
}
