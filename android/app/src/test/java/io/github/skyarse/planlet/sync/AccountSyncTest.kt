package io.github.skyarse.planlet.sync

import io.github.skyarse.planlet.caldav.CalDavClient
import io.github.skyarse.planlet.caldav.CalDavHttpException
import io.github.skyarse.planlet.data.AccountEntity
import io.github.skyarse.planlet.data.PendingOpEntity
import io.github.skyarse.planlet.data.PendingOpType
import io.github.skyarse.planlet.data.ProjectEntity
import io.github.skyarse.planlet.data.SectionEntity
import io.github.skyarse.planlet.data.TaskEntity
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountSyncTest {
    private val dao = SyncRaceAndBackupTest.InMemoryPlanletDao()
    private val home = "https://dav.example/home/"
    private val account = AccountEntity("account", home, home, "user", "user@example.org")
    private val project = ProjectEntity("pending_new", account.id, "Offline")
    private val source = home + "old/task.ics"
    private val sync = AccountSync(dao, {}, {}, {}, { "conflict" })

    init {
        dao.accountsMap[account.id] = account
    }


    private fun client(handler: (Request) -> Pair<Int, String>) = CalDavClient(home, "", "",
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val (code, body) = handler(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("Mock")
                .code(code).header("ETag", "\"saved\"").body(body.toResponseBody()).build()
        }.build()
    )

    private fun multi(body: String = "") = 207 to
        """<d:multistatus xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav">$body</d:multistatus>"""

    private fun resource(path: String, fields: String) = """
        <d:response><d:href>/home/$path</d:href><d:propstat><d:prop>$fields</d:prop>
        <d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
    """.trimIndent()

    private fun calendar(name: String) = resource("$name/", """
        <d:resourcetype><c:calendar/></d:resourcetype>
        <c:supported-calendar-component-set><c:comp name="VTODO"/></c:supported-calendar-component-set>
    """)

    private val old = ProjectEntity("old", account.id, "Old", calendarUrl = home + "old/")
    private val original = TaskEntity("task", old.id, title = "Original", icalUrl = source, etag = "v1",
        rawVtodo = "BEGIN:VCALENDAR\nBEGIN:VTODO\nUID:task\nSUMMARY:Original\nEND:VTODO\nEND:VCALENDAR")

    @Test
    fun rejectedEditSurvivesPullAndRetriesWithoutBlockingOthers() = runTest {
        dao.upsertProject(old)
        dao.upsertTask(original)
        dao.saveTaskTree(original.copy(title = "Edited"), old.id, false, false)
        dao.saveTaskTree(TaskEntity("second", old.id, title = "Second"), null, false, false)
        var code = 403
        val puts = mutableListOf<String>()
        val dav = client { req ->
            when (req.method) {
                "PROPFIND" -> if (req.url.toString() == home) multi(calendar("old")) else multi()
                "REPORT" -> multi(resource("old/task.ics", "<d:getetag>v2</d:getetag>") +
                    resource("old/second.ics", """<d:getetag>"saved"</d:getetag>"""))
                "GET" -> 200 to original.rawVtodo.replace("Original", "Desktop")
                "PUT" -> {
                    puts.add(req.url.encodedPath)
                    (if (req.url.toString() == source) code else 201) to ""
                }
                else -> error("Unexpected $req")
            }
        }
        assertNotNull(sync.run(account, dav))
        assertEquals(2, puts.size)
        assertTrue(dao.getTask("task")!!.pendingSync)
        assertEquals("Edited", dao.getTask("task")!!.title)
        assertTrue(dao.pendingOpsList.single().lastError.isNotBlank())
        code = 412
        dao.saveTaskTree(TaskEntity("third", old.id, title = "Third"), null, false, false)
        assertNotNull(sync.run(account, dav))
        assertTrue(puts.last().endsWith("third.ics"))
        assertEquals("Edited", dao.getTask("task")!!.title)
        assertEquals(1, dao.pendingOpsList.size)
        code = 204
        assertNull(sync.run(account, dav))
        assertFalse(dao.getTask("task")!!.pendingSync)
        assertTrue(dao.pendingOpsList.isEmpty())
    }

    @Test
    fun editDuringEmptyListingIsNeverDeleted() = runTest {
        dao.upsertProject(old)
        dao.upsertTask(original)
        sync.run(account, client { req ->
            when (req.method) {
                "PROPFIND" -> if (req.url.toString() == home) multi(calendar("old")) else multi()
                "REPORT" -> {
                    runBlocking { dao.saveTaskTree(original.copy(title = "Saved"), old.id, false, false) }
                    multi()
                }
                else -> error("Unexpected $req")
            }
        })
        assertEquals("Saved", dao.getTask("task")!!.title)
        assertEquals("task", dao.pendingOpsList.single().entityId)
        assertFalse(dao.applyRemoteTask(original, null))
    }

    @Test
    fun listingDistinguishesUnrestrictedEventOnlyAndUnreadableCalendars() = runTest {
        val fields = "<d:resourcetype><c:calendar/></d:resourcetype>"
        val response = resource("unrestricted/", fields) + calendar("tasks") +
            calendar("events").replace("VTODO", "VEVENT") + resource("old/", fields).replace("200 OK", "403 Forbidden")
        val dav = client { req -> if (req.url.toString() == home) multi(response) else multi() }
        assertEquals(listOf(home + "unrestricted/", home + "tasks/"), dav.fetchProjects(home).map { it.calendarUrl })
        dao.upsertProject(old)
        dao.upsertTask(original)
        sync.run(account, dav)
        assertEquals(original, dao.getTask("task"))
        assertEquals(old, dao.getProject(old.id))
    }

    @Test
    fun crossAccountTransferDefersDeletionUntilDestinationIsConfirmed() = runTest {
        val other = account.copy(id = "other", calendarHomeUrl = home + "other/")
        val dest = ProjectEntity("dest", other.id, "New", calendarUrl = home + "dest/")
        dao.upsertAccount(other)
        dao.upsertProject(old)
        dao.upsertProject(dest)
        dao.upsertTask(original)
        dao.saveTaskTree(original.copy(projectId = dest.id), old.id, false, false)
        var allow = false
        var deletes = 0
        val dav = client { req ->
            when (req.method) {
                "PROPFIND" -> when (req.url.toString()) {
                    home -> multi(calendar("old"))
                    other.calendarHomeUrl -> multi(calendar("dest"))
                    else -> multi()
                }
                "PUT" -> (if (allow) 201 else 403) to ""
                "DELETE" -> { deletes++; 204 to "" }
                "REPORT" -> if (allow && req.url.toString() == dest.calendarUrl) {
                    multi(resource("dest/task.ics", """<d:getetag>"saved"</d:getetag>"""))
                } else multi()
                else -> error("Unexpected $req")
            }
        }
        sync.run(account, dav)
        assertNotNull(sync.run(other, dav))
        sync.run(account, dav)
        assertEquals(0, deletes)
        assertEquals(source, dao.getPendingOpsByAccount(account.id).single().icalUrl)
        allow = true
        assertNull(sync.run(other, dav))
        sync.run(account, dav)
        assertEquals(1, deletes)
        assertTrue(dao.pendingOpsList.isEmpty())
        assertEquals(dest.calendarUrl + "task.ics", dao.getTask("task")!!.icalUrl)
    }

    @Test
    fun undoPreservesCustomUrlOnlyBeforeDeleteIsConfirmed() = runTest {
        dao.upsertProject(old)
        val custom = original.copy(icalUrl = home + "old/custom-name.ics")
        dao.upsertTask(custom)
        dao.deleteTaskTree(custom.id)
        val restored = dao.saveTaskTree(custom, null, false, true).single()
        assertEquals(custom.icalUrl, restored.icalUrl)
        assertEquals(custom.etag, restored.etag)
        assertEquals(PendingOpType.UPSERT_TASK, dao.pendingOpsList.single().opType)
        dao.deleteTaskTree(custom.id)
        dao.deletePendingOp(dao.pendingOpsList.single().id)
        assertEquals("", dao.saveTaskTree(custom, null, false, true).single().icalUrl)
    }

    @Test
    fun earlierTokenCatchesCreationAfterFirstReport() = runTest {
        var reports = 0
        val dav = client { req ->
            when (req.method) {
                "PROPFIND" -> if (req.url.toString() == home) multi(calendar("old"))
                    else multi(resource("old/", "<d:sync-token>v$reports</d:sync-token>"))
                "REPORT" -> {
                    reports++
                    if (reports == 1) multi() else multi(resource("old/task.ics", "<d:getetag>v1</d:getetag>"))
                }
                "GET" -> 200 to original.rawVtodo
                else -> error("Unexpected $req")
            }
        }
        sync.run(account, dav)
        assertEquals("v0", dao.getProjectsByAccount(account.id).single().syncToken)
        sync.run(account, dav)
        assertEquals(1, dao.getAllTaskIds().size)
    }

    @Test
    fun disconnectedAccountIsNotRecreatedAfterResponse() = runTest {
        sync.run(account, client {
            runBlocking { dao.deleteAccountCascade(account.id) }
            multi(calendar("old"))
        })
        assertTrue(dao.getAccounts().isEmpty())
        assertTrue(dao.getProjects().isEmpty())
    }

    @Test
    fun mixedWriteStatusesPreserveLocalProjectAndRejectPartialDelete() = runTest {
        dao.upsertProject(old)
        dao.insertPendingOp(PendingOpEntity(accountId = account.id, opType = PendingOpType.UPDATE_PROJECT, entityId = old.id))
        val dav = client { req ->
            when (req.method) {
                "PROPPATCH", "DELETE" -> multi(resource("old/", "<d:displayname/>").replace("200 OK", "403 Forbidden") +
                    resource("old/", "<d:calendar-color/>"))
                "PROPFIND" -> if (req.url.toString() == home) multi(calendar("old")) else multi()
                else -> multi()
            }
        }
        assertNotNull(sync.run(account, dav))
        assertEquals(old.name, dao.getProject(old.id)!!.name)
        assertEquals(1, dao.pendingOpsList.size)
        assertEquals(403, (runCatching { dav.deleteResource(source) }.exceptionOrNull() as CalDavHttpException).statusCode)
    }

    @Test
    fun rejectsUnconfirmedOriginBeforeBuildingAuthenticatedRequest() {
        var calls = 0
        val dav = client { calls++; 200 to "" }
        for (url in listOf("https://elsewhere.example/items/", "https://dav.example:9443/test/")) {
            assertTrue(runCatching { dav.getVtodo(url) }.exceptionOrNull() is SecurityException)
        }
        assertEquals(0, calls)
    }

    @Test
    fun clearedDueDateCancelsOldAlarm() = runTest {
        val cancelled = mutableListOf<String>()
        val pull = AccountSync(dao, { cancelled.add(it) }, {}, {}, { "conflict" })
        dao.upsertProject(old)
        dao.upsertTask(original.copy(dueDateIso = "2030-01-02", reminderMinutesBefore = 15))
        pull.run(account, client { req ->
            when (req.method) {
                "PROPFIND" -> if (req.url.toString() == home) multi(calendar("old")) else multi()
                "REPORT" -> multi(resource("old/task.ics", "<d:getetag>v2</d:getetag>"))
                "GET" -> 200 to original.rawVtodo
                else -> error("Unexpected $req")
            }
        })
        assertEquals(listOf("task"), cancelled)
        assertNull(dao.getTask("task")!!.dueDateIso)
    }

    @Test
    fun wellKnownCannotRedirectDiscoveryToAnotherOrigin() {
        var requests = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests++
            val req = chain.request()
            assertEquals("dav.example", req.url.host)
            assertNull(req.header("Authorization"))
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).message("Mock")
                .code(302).header("Location", "https://other.example/dav/").body("".toResponseBody()).build()
        }.build()
        val dav = CalDavClient("https://dav.example/", "fixture", "example", http)
        assertTrue(runCatching { dav.discover() }.exceptionOrNull() is SecurityException)
        assertEquals(1, requests)
    }

    @Test
    fun completionAndUndoIncludeOnlyNewlyCompletedDescendants() = runTest {
        dao.upsertProject(old)
        dao.upsertTask(original)
        dao.upsertTask(TaskEntity("sub", old.id, parentId = original.id, title = "Child"))
        dao.upsertTask(TaskEntity("done", old.id, parentId = original.id, title = "Done", checked = true, completedAtEpochMs = 10))
        dao.upsertTask(TaskEntity("nested", old.id, parentId = "sub", title = "Nested"))
        val completed = original.copy(checked = true, completedAtEpochMs = 20)
        assertEquals(3, dao.saveTaskTree(completed, old.id, false, false, cascadeCompletion = true).size)
        assertTrue(dao.getTask("nested")!!.checked)
        assertEquals(3, dao.pendingOpsList.size)
        dao.saveTaskTree(original, old.id, false, false, cascadeCompletion = true)
        assertFalse(dao.getTask("nested")!!.checked)
        assertTrue(dao.getTask("done")!!.checked)
        assertEquals(3, dao.pendingOpsList.size)
    }

    private suspend fun queueProject() {
        dao.upsertProject(project)
        dao.insertPendingOp(PendingOpEntity(accountId = account.id, opType = PendingOpType.CREATE_PROJECT,
            entityId = project.id, payload = "new"))
    }

    @Test
    fun rejectedProjectKeepsDependentsAndCanBeRetried() = runTest {
        queueProject()
        dao.upsertSection(SectionEntity("section", project.id, "Section"))
        dao.upsertTask(TaskEntity("task", project.id, "section", title = "Offline", pendingSync = true))
        for ((type, id) in listOf(PendingOpType.UPSERT_SECTION to "section", PendingOpType.UPSERT_TASK to "task")) {
            dao.insertPendingOp(PendingOpEntity(accountId = account.id, opType = type,
                entityId = id, targetProjectId = project.id))
        }
        for (code in listOf(403, 405, 503)) {
            val result = runCatching {
                sync.run(account, client { req ->
                    when (req.method) {
                        "MKCOL" -> code to ""
                        "PROPFIND" -> multi()
                        else -> error("Unexpected request $req")
                    }
                })
            }
            if (code == 503) assertTrue(result.exceptionOrNull() is CalDavHttpException)
            else assertTrue(result.getOrThrow()!!.contains(code.toString()))
            assertEquals(project, dao.getProject(project.id))
            assertNotNull(dao.getSection("section"))
            assertTrue(dao.getTask("task")!!.pendingSync)
            assertEquals(3, dao.pendingOpsList.size)
        }
        val writes = mutableListOf<String>()
        val issue = sync.run(account, client { req ->
            when (req.method) {
                "MKCOL" -> 201 to ""
                "PUT" -> { writes.add(req.url.encodedPath); 201 to "" }
                "PROPFIND" -> if (req.url.toString() == home) multi(calendar("new")) else multi()
                "REPORT" -> multi(writes.joinToString("") { resource(it.removePrefix("/home/"), "<d:getetag>\"saved\"</d:getetag>") })
                else -> error("Unexpected request $req")
            }
        })
        assertNull(issue)
        assertEquals(listOf("/home/new/section.ics", "/home/new/task.ics"), writes)
        assertFalse(dao.getTask("task")!!.pendingSync)
        assertNotNull(dao.getSection("section"))
        assertTrue(dao.pendingOpsList.isEmpty())
    }

    @Test
    fun staleDeleteNeverRetriesAgainstTheNewVersionAndReloadsTask() = runTest {
        dao.upsertProject(ProjectEntity("old", account.id, "Old", calendarUrl = home + "old/", syncToken = "token"))
        dao.insertPendingOp(PendingOpEntity(accountId = account.id, opType = PendingOpType.DELETE_TASK,
            entityId = "task", icalUrl = source, etag = "\"v1\""))
        var deletes = 0
        val issue = sync.run(account, client { req ->
            when (req.method) {
                "DELETE" -> {
                    deletes++
                    assertEquals("\"v1\"", req.header("If-Match"))
                    412 to ""
                }
                "PROPFIND" -> if (req.url.toString() == home) multi(calendar("old")) else multi()
                "REPORT" -> {
                    val remote = "BEGIN:VCALENDAR\nBEGIN:VTODO\nUID:task\nSUMMARY:Desktop\nEND:VTODO\nEND:VCALENDAR"
                    multi(resource("old/task.ics", """<d:getetag>"v2"</d:getetag><c:calendar-data>$remote</c:calendar-data>"""))
                }
                else -> error("Unexpected request $req")
            }
        })
        assertEquals("conflict", issue)
        assertEquals(1, deletes)
        assertEquals("Desktop", dao.getTaskByIcalUrl(source)!!.title)
        assertTrue(dao.pendingOpsList.isEmpty())
    }

    @Test
    fun staleSectionDeletionRestoresRemoteEditAndNeverRetries() = runTest {
        val url = home + "old/section.ics"
        dao.upsertProject(old.copy(syncToken = "token"))
        dao.insertPendingOp(PendingOpEntity(accountId = account.id, opType = PendingOpType.DELETE_SECTION,
            entityId = "section", icalUrl = url, etag = "\"v1\""))
        var deletes = 0
        val dav = client { req ->
            when (req.method) {
                "DELETE" -> {
                    deletes++
                    assertEquals(url, req.url.toString())
                    assertEquals("\"v1\"", req.header("If-Match"))
                    412 to ""
                }
                "PROPFIND" -> if (req.url.toString() == home) multi(calendar("old")) else multi()
                "REPORT" -> {
                    val remote = "BEGIN:VCALENDAR\nBEGIN:VTODO\nUID:section\nSUMMARY:List : Renamed\nEND:VTODO\nEND:VCALENDAR"
                    multi(resource("old/section.ics", """<d:getetag>"v2"</d:getetag><c:calendar-data>$remote</c:calendar-data>"""))
                }
                else -> error("Unexpected request $req")
            }
        }
        assertEquals("conflict", sync.run(account, dav))
        assertEquals("Renamed", dao.getSectionByIcalUrl(url)!!.name)
        assertTrue(dao.pendingOpsList.isEmpty())
        sync.run(account, dav)
        assertEquals(1, deletes)
    }

    @Test
    fun sectionDeletionWithoutAVersionNeverSendsDelete() = runTest {
        for (version in listOf("", "*")) {
            dao.insertPendingOp(PendingOpEntity(accountId = account.id, opType = PendingOpType.DELETE_SECTION,
                entityId = "section", icalUrl = home + "old/section.ics", etag = version))
            val issue = sync.run(account, client { req ->
                assertEquals("PROPFIND", req.method)
                multi()
            })
            assertEquals("conflict", issue)
            assertTrue(dao.pendingOpsList.isEmpty())
        }
    }

    @Test
    fun deletionRequiresAnExactVersionAndAcceptsMissingResources() {
        val noRequest = client { error("Unconditional deletion") }
        assertFalse(noRequest.deleteVtodo(source, ""))
        assertFalse(noRequest.deleteVtodo(source, "*"))
        for (code in listOf(204, 404, 410)) {
            val dav = client {
                assertEquals("\"v1\"", it.header("If-Match"))
                code to ""
            }
            assertTrue(dav.deleteVtodo(source, "\"v1\""))
        }
    }

    @Test
    fun rejectedMoveDoesNotClearPendingOrPullAnotherCopyFromSource() = runTest {
        queueProject()
        val edit = TaskEntity("task", project.id, title = "Edited", icalUrl = source,
            etag = "\"v1\"", pendingSync = true)
        dao.upsertTask(edit)
        dao.insertPendingOp(PendingOpEntity(accountId = account.id, opType = PendingOpType.MOVE_TASK,
            entityId = edit.id, targetProjectId = project.id, icalUrl = source, etag = edit.etag))
        val oldData = "BEGIN:VCALENDAR\nBEGIN:VTODO\nUID:task\nSUMMARY:Before\nEND:VTODO\nEND:VCALENDAR"
        val issue = sync.run(account, client { req ->
            when (req.method) {
                "MKCOL" -> 201 to ""
                "MOVE" -> 403 to ""
                "PROPFIND" -> if (req.url.toString() == home) multi(calendar("new") + calendar("old")) else multi()
                "REPORT" -> if (req.url.encodedPath.endsWith("/old/")) {
                    multi(resource("old/task.ics", "<c:calendar-data>$oldData</c:calendar-data>"))
                } else multi()
                else -> error("Unexpected request $req")
            }
        })
        assertTrue(issue!!.contains("403"))
        assertEquals(edit, dao.tasksMap.values.single())
        assertEquals(PendingOpType.MOVE_TASK, dao.pendingOpsList.single().opType)
    }

    @Test
    fun moveFallbackNeverDeletesAConcurrentSourceEdit() {
        val calls = mutableListOf<String>()
        val dav = client { req ->
            calls.add(req.method)
            when (req.method) {
                "MOVE" -> 405 to ""
                "PUT" -> {
                    assertEquals("*", req.header("If-None-Match"))
                    201 to ""
                }
                "DELETE" -> {
                    assertEquals("\"v1\"", req.header("If-Match"))
                    412 to ""
                }
                else -> error("Unexpected request $req")
            }
        }
        val error = runCatching { dav.moveVtodo(source, home + "new/task.ics", "task", "\"v1\"") }.exceptionOrNull()
        assertEquals(412, (error as CalDavHttpException).statusCode)
        assertEquals(listOf("MOVE", "PUT", "DELETE"), calls)
    }

    @Test
    fun moveToNewCalendarRetainsEditWhenFollowUpUploadNeedsRetry() = runTest {
        queueProject()
        dao.upsertTask(TaskEntity("task", project.id, title = "Edited", icalUrl = source,
            etag = "\"v1\"", pendingSync = true))
        dao.insertPendingOp(PendingOpEntity(accountId = account.id, opType = PendingOpType.MOVE_TASK,
            entityId = "task", targetProjectId = project.id, icalUrl = source, etag = "\"v1\""))
        val writes = mutableListOf<String>()
        val dest = home + "new/task.ics"
        val dav = client { req ->
            when (req.method) {
                "MKCOL" -> 201 to ""
                "MOVE" -> {
                    assertEquals(dest, req.header("Destination"))
                    assertEquals("\"v1\"", req.header("If-Match"))
                    writes.add("MOVE")
                    201 to ""
                }
                "PUT" -> {
                    assertEquals(dest, req.url.toString())
                    assertEquals("\"saved\"", req.header("If-Match"))
                    writes.add("PUT")
                    if (writes.size == 2) 503 to "" else 204 to ""
                }
                "PROPFIND" -> if (req.url.toString() == home) multi(calendar("new")) else multi()
                "REPORT" -> multi(resource("new/task.ics", "<d:getetag>\"saved\"</d:getetag>"))
                else -> error("Unexpected request $req")
            }
        }
        assertTrue(runCatching { sync.run(account, dav) }.exceptionOrNull() is CalDavHttpException)
        assertTrue(dao.getTask("task")!!.pendingSync)
        assertEquals(PendingOpType.MOVE_TASK, dao.pendingOpsList.single().opType)
        assertNull(sync.run(account, dav))
        assertEquals(listOf("MOVE", "PUT", "PUT"), writes)
        val saved = dao.getTask("task")!!
        assertEquals(project.id, saved.projectId)
        assertEquals(dest, saved.icalUrl)
        assertEquals("Edited", saved.title)
        assertFalse(saved.pendingSync)
        assertTrue(dao.pendingOpsList.isEmpty())
    }
}
