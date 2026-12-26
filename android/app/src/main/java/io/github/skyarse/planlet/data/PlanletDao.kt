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

    @Query("SELECT * FROM tasks WHERE checked = 0 AND (parentId IS NULL OR parentId = '') ORDER BY dueDateIso IS NULL ASC, dueDateIso ASC, pinned DESC, priority DESC, sortOrder ASC")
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

    @Query("UPDATE pending_ops SET targetProjectId = :newProjectId WHERE targetProjectId = :oldProjectId")
    suspend fun retargetPendingOps(oldProjectId: String, newProjectId: String)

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
