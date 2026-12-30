package io.github.skyarse.planlet.sync

import io.github.skyarse.planlet.data.AccountEntity
import io.github.skyarse.planlet.data.PendingOpEntity
import io.github.skyarse.planlet.data.PlanletDao
import io.github.skyarse.planlet.data.ProjectEntity
import io.github.skyarse.planlet.data.SectionEntity
import io.github.skyarse.planlet.data.TaskEntity
import io.github.skyarse.planlet.util.BackupManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SyncRaceAndBackupTest {

    @Test
    fun calendarIdsIsolateIdenticalUidsAndRetainLegacyKeys() {
        val a = CalendarIds("a", emptyList(), emptyList())
        val b = CalendarIds("b", emptyList(), emptyList())
        assertFalse(a.localId("shared") == b.localId("shared"))
        val task = TaskEntity(id = "legacy", projectId = "a", title = "Task",
            rawVtodo = "BEGIN:VTODO\nUID:shared\nSUMMARY:Task\nEND:VTODO")
        val existing = CalendarIds("a", listOf(task), listOf(SectionEntity("section", "a", "Section")))
        assertEquals("legacy", existing.localId("shared"))
        assertEquals("section", existing.localId("section"))
        assertEquals(a.localId("parent"), existing.localId("parent"))
    }

    @Test
    fun importsOnlyCompleteAndroidBackupsWithValidRelationships() {
        val project = ProjectEntity("p", null, "Tasks")
        val task = TaskEntity(id = "t", projectId = "p", title = "Task")
        fun export(vararg tasks: TaskEntity) = BackupManager.exportToJson(listOf(project), emptyList(), tasks.toList())
        val result = BackupManager.parseBackupForLocalImport(export(task, task.copy(id = "c", parentId = "t")))
        assertEquals(result.tasks.first().id, result.tasks.last().parentId)
        for (invalid in listOf(
            """{"version":"2.0","projects":[],"sections":[],"items":[]}""",
            """{"formatVersion":1}""",
            """{"formatVersion":2,"projects":[],"sections":[],"tasks":[]}""",
            export(task, task), export(task.copy(parentId = "t")), export(task.copy(projectId = "missing"))
        )) {
            assertTrue(runCatching { BackupManager.parseBackupForLocalImport(invalid) }.isFailure)
        }
    }


    @Test
    fun finalizeTaskSyncPreservesNewerLocalEditMadeDuringInFlightPut() = runTest {
        val dao = InMemoryPlanletDao()
        val firstEdit = TaskEntity(
            id = "task-1",
            projectId = "proj-1",
            title = "First edit",
            updatedAtEpochMs = 1_000L,
            pendingSync = true
        )
        dao.upsertTask(firstEdit)

        // User makes a second edit while PUT for firstEdit is still waiting on Baikal
        val secondEdit = firstEdit.copy(
            title = "Second edit",
            description = "Keep this change",
            updatedAtEpochMs = 1_001L,
            pendingSync = true
        )
        dao.upsertTask(secondEdit)

        // Response for the first PUT arrives late
        val finalizedFirst = dao.finalizeTaskSync(
            taskId = "task-1",
            expectedUpdatedAtEpochMs = firstEdit.updatedAtEpochMs,
            icalUrl = "https://dav.example/cal/task-1.ics",
            etag = "\"etag-1\"",
            rawVtodo = "BEGIN:VTODO\r\nSUMMARY:First edit\r\nEND:VTODO"
        )

        assertFalse(finalizedFirst)
        val afterFirst = dao.getTask("task-1")!!
        assertEquals("Second edit", afterFirst.title)
        assertEquals("Keep this change", afterFirst.description)
        assertEquals(1_001L, afterFirst.updatedAtEpochMs)
        assertTrue(afterFirst.pendingSync)
        assertEquals("https://dav.example/cal/task-1.ics", afterFirst.icalUrl)
        assertEquals("\"etag-1\"", afterFirst.etag)

        // Follow-up PUT for the second edit succeeds and clears pendingSync
        val finalizedSecond = dao.finalizeTaskSync(
            taskId = "task-1",
            expectedUpdatedAtEpochMs = secondEdit.updatedAtEpochMs,
            icalUrl = "https://dav.example/cal/task-1.ics",
            etag = "\"etag-2\"",
            rawVtodo = "BEGIN:VTODO\r\nSUMMARY:Second edit\r\nEND:VTODO"
        )

        assertTrue(finalizedSecond)
        val afterSecond = dao.getTask("task-1")!!
        assertEquals("Second edit", afterSecond.title)
        assertEquals("\"etag-2\"", afterSecond.etag)
        assertFalse(afterSecond.pendingSync)
    }

    @Test
    fun finalizeTaskSyncDoesNotResurrectTaskDeletedDuringInFlightPut() = runTest {
        val dao = InMemoryPlanletDao()
        val task = TaskEntity(
            id = "task-del",
            projectId = "proj-1",
            title = "To be deleted",
            updatedAtEpochMs = 2_000L,
            pendingSync = true
        )
        dao.upsertTask(task)
        dao.deleteTaskById(task.id)

        val finalized = dao.finalizeTaskSync(
            taskId = task.id,
            expectedUpdatedAtEpochMs = task.updatedAtEpochMs,
            icalUrl = "https://dav.example/cal/task-del.ics",
            etag = "\"etag-1\"",
            rawVtodo = "BEGIN:VTODO\r\nEND:VTODO"
        )

        assertFalse(finalized)
        assertNull(dao.getTask(task.id))
    }

    @Test
    fun finalizeSectionSyncPreservesConcurrentRenameAndRespectsDelete() = runTest {
        val dao = InMemoryPlanletDao()
        dao.upsertSection(SectionEntity(id = "sec-1", projectId = "proj-1", name = "Old name"))
        // Concurrent rename before PUT returns
        dao.upsertSection(SectionEntity(id = "sec-1", projectId = "proj-1", name = "New name"))

        val finalized = dao.finalizeSectionSync(
            sectionId = "sec-1",
            expectedName = "Old name",
            icalUrl = "https://dav.example/cal/sec-1.ics",
            etag = "\"etag-sec\"",
            rawVtodo = "BEGIN:VTODO\r\nSUMMARY:List : Old name\r\nEND:VTODO"
        )
        assertFalse(finalized)
        val sec = dao.getSection("sec-1")
        assertNotNull(sec)
        assertEquals("New name", sec!!.name)
        assertEquals("\"etag-sec\"", sec.etag)

        dao.deleteSectionById("sec-1")
        assertFalse(
            dao.finalizeSectionSync(
                sectionId = "sec-1",
                expectedName = "New name",
                icalUrl = "https://dav.example/cal/sec-1.ics",
                etag = "\"etag-sec-2\"",
                rawVtodo = ""
            )
        )
        assertNull(dao.getSection("sec-1"))
    }

    @Test
    fun importBackupTransactionRollsBackAtomicallyOnInterruptionAndRetriesCleanly() = runTest {
        val dao = InMemoryPlanletDao()
        val projects = listOf(ProjectEntity(id = "p1", accountId = null, name = "Work", isLocal = true))
        val sections = listOf(SectionEntity(id = "s1", projectId = "p1", name = "Active"))
        val tasks = listOf(
            TaskEntity(id = "t1", projectId = "p1", sectionId = "s1", title = "Task 1"),
            TaskEntity(id = "t2", projectId = "p1", sectionId = "s1", title = "Task 2")
        )

        // Simulate crash/interruption on the 2nd task write
        dao.failOnTaskUpsertCount = 2
        var failed = false
        try {
            dao.importBackupTransaction(projects, sections, tasks)
        } catch (_: IOException) {
            failed = true
        }

        assertTrue(failed)
        assertTrue(dao.getProjects().isEmpty())
        assertTrue(dao.sectionsMap.isEmpty())
        assertTrue(dao.tasksMap.isEmpty())

        // Retry after interruption succeeds cleanly with no duplicates
        dao.failOnTaskUpsertCount = null
        dao.importBackupTransaction(projects, sections, tasks)

        assertEquals(1, dao.getProjects().size)
        assertEquals(1, dao.sectionsMap.size)
        assertEquals(2, dao.tasksMap.size)
    }

    /**
     * In-memory fake PlanletDao that models Room's @Transaction rollback semantics on failure.
     */
    class InMemoryPlanletDao : PlanletDao {
        val accountsMap = LinkedHashMap<String, AccountEntity>()
        val projectsMap = LinkedHashMap<String, ProjectEntity>()
        val sectionsMap = LinkedHashMap<String, SectionEntity>()
        val tasksMap = LinkedHashMap<String, TaskEntity>()
        val pendingOpsList = mutableListOf<PendingOpEntity>()

        var failOnTaskUpsertCount: Int? = null
        private var taskUpsertCounter = 0

        override suspend fun importBackupTransaction(
            projects: List<ProjectEntity>,
            sections: List<SectionEntity>,
            tasks: List<TaskEntity>
        ) {
            val prevProjects = LinkedHashMap(projectsMap)
            val prevSections = LinkedHashMap(sectionsMap)
            val prevTasks = LinkedHashMap(tasksMap)
            taskUpsertCounter = 0
            try {
                super.importBackupTransaction(projects, sections, tasks)
            } catch (t: Throwable) {
                projectsMap.clear(); projectsMap.putAll(prevProjects)
                sectionsMap.clear(); sectionsMap.putAll(prevSections)
                tasksMap.clear(); tasksMap.putAll(prevTasks)
                throw t
            }
        }

        override fun observeAccounts(): Flow<List<AccountEntity>> = MutableStateFlow(accountsMap.values.toList())
        override suspend fun getAccounts(): List<AccountEntity> = accountsMap.values.toList()
        override suspend fun getAccount(id: String): AccountEntity? = accountsMap[id]
        override suspend fun upsertAccount(account: AccountEntity) { accountsMap[account.id] = account }
        override suspend fun deleteAccount(id: String) { accountsMap.remove(id) }

        override fun observeProjects(): Flow<List<ProjectEntity>> = MutableStateFlow(projectsMap.values.toList())
        override suspend fun getProjects(): List<ProjectEntity> = projectsMap.values.toList()
        override suspend fun getProjectsByAccount(accountId: String): List<ProjectEntity> = projectsMap.values.filter { it.accountId == accountId }
        override suspend fun getProject(id: String): ProjectEntity? = projectsMap[id]
        override suspend fun getProjectByUrl(calendarUrl: String): ProjectEntity? = projectsMap.values.firstOrNull { it.calendarUrl == calendarUrl }
        override suspend fun upsertProject(project: ProjectEntity) { projectsMap[project.id] = project }
        override suspend fun deleteProjectById(id: String) { projectsMap.remove(id) }

        override fun observeAllSections(): Flow<List<SectionEntity>> = MutableStateFlow(sectionsMap.values.toList())
        override suspend fun getSectionsByProject(projectId: String): List<SectionEntity> = sectionsMap.values.filter { it.projectId == projectId }
        override suspend fun getSection(id: String): SectionEntity? = sectionsMap[id]
        override suspend fun getSectionByIcalUrl(icalUrl: String): SectionEntity? = sectionsMap.values.firstOrNull { it.icalUrl == icalUrl }
        override suspend fun upsertSection(section: SectionEntity) { sectionsMap[section.id] = section }
        override suspend fun deleteSectionById(id: String) { sectionsMap.remove(id) }
        override suspend fun deleteSectionsByProject(projectId: String) { sectionsMap.values.removeAll { it.projectId == projectId } }

        override fun observeAllTasks(): Flow<List<TaskEntity>> = MutableStateFlow(tasksMap.values.toList())
        override suspend fun getTasksByProject(projectId: String): List<TaskEntity> = tasksMap.values.filter { it.projectId == projectId }
        override suspend fun getTask(id: String): TaskEntity? = tasksMap[id]
        override suspend fun getTaskByIcalUrl(icalUrl: String): TaskEntity? = tasksMap.values.firstOrNull { it.icalUrl == icalUrl }
        override suspend fun getSubtasks(parentId: String): List<TaskEntity> = tasksMap.values.filter { it.parentId == parentId }
        override suspend fun getTasksBySection(sectionId: String): List<TaskEntity> = tasksMap.values.filter { it.sectionId == sectionId }
        override suspend fun getActiveTasksWithDue(): List<TaskEntity> = tasksMap.values.filter { !it.checked && !it.dueDateIso.isNullOrBlank() }
        override suspend fun getAllTaskIds(): List<String> = tasksMap.keys.toList()
        override fun getActiveTopLevelTasksSync(): List<TaskEntity> = tasksMap.values.filter { !it.checked && it.parentId.isNullOrBlank() }
        override suspend fun upsertTask(task: TaskEntity) {
            taskUpsertCounter++
            if (failOnTaskUpsertCount != null && taskUpsertCounter >= failOnTaskUpsertCount!!) {
                throw IOException("Simulated interrupted backup import")
            }
            tasksMap[task.id] = task
        }
        override suspend fun deleteTaskById(id: String) { tasksMap.remove(id) }
        override suspend fun deleteTasksByProject(projectId: String) { tasksMap.values.removeAll { it.projectId == projectId } }
        override suspend fun attachTaskToSection(taskId: String, sectionId: String) {
            tasksMap[taskId]?.let { tasksMap[taskId] = it.copy(sectionId = sectionId, parentId = null) }
        }
        override suspend fun clearSectionForTasks(sectionId: String) {
            tasksMap.replaceAll { _, t -> if (t.sectionId == sectionId) t.copy(sectionId = null) else t }
        }
        override suspend fun clearTaskPendingSync(taskId: String) {
            tasksMap[taskId]?.let { tasksMap[taskId] = it.copy(pendingSync = false) }
        }
        override suspend fun countPendingTaskMutations(entityId: String): Int =
            pendingOpsList.count { it.entityId == entityId && (it.opType == "UPSERT_TASK" || it.opType == "MOVE_TASK") }

        override fun observePendingOps(): Flow<List<PendingOpEntity>> = MutableStateFlow(pendingOpsList.toList())
        override suspend fun getPendingOpsForEntity(id: String) = pendingOpsList.filter { it.entityId == id }
        override suspend fun hasPendingOp(id: Long) = pendingOpsList.any { it.id == id }
        override suspend fun getPendingOpsByAccount(accountId: String): List<PendingOpEntity> = pendingOpsList.filter { it.accountId == accountId }
        override fun observePendingCount(): Flow<Int> = MutableStateFlow(pendingOpsList.size)
        override suspend fun insertPendingOp(op: PendingOpEntity): Long {
            val id = (pendingOpsList.maxOfOrNull { it.id } ?: 0L) + 1L
            pendingOpsList.add(op.copy(id = id))
            return id
        }
        override suspend fun deletePendingOp(id: Long) { pendingOpsList.removeAll { it.id == id } }
        override suspend fun deletePendingOpsByAccount(accountId: String) { pendingOpsList.removeAll { it.accountId == accountId } }
        override suspend fun deletePendingOpsForEntity(entityId: String, opType: String) {
            pendingOpsList.removeAll { it.entityId == entityId && it.opType == opType }
        }
        override suspend fun markPendingOpFailed(id: Long, error: String) {
            val idx = pendingOpsList.indexOfFirst { it.id == id }
            if (idx >= 0) pendingOpsList[idx] = pendingOpsList[idx].copy(retryCount = pendingOpsList[idx].retryCount + 1, lastError = error)
        }
        override suspend fun recordTaskMove(taskId: String, url: String, etag: String) {
            tasksMap[taskId]?.let { tasksMap[taskId] = it.copy(icalUrl = url, etag = etag) }
        }
        override suspend fun invalidateProjectToken(accountId: String, url: String) {
            projectsMap.replaceAll { _, p ->
                if (p.accountId == accountId && p.calendarUrl.isNotBlank() && url.startsWith(p.calendarUrl)) {
                    p.copy(syncToken = "")
                } else p
            }
        }
        override suspend fun deleteAllTasks() { tasksMap.clear() }
        override suspend fun deleteAllSections() { sectionsMap.clear() }
        override suspend fun deleteAllProjects() { projectsMap.clear() }
        override suspend fun deleteAllAccounts() { accountsMap.clear() }
        override suspend fun deleteAllPendingOps() { pendingOpsList.clear() }
    }
}
