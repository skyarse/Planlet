package io.github.skyarse.planlet.sync

import io.github.skyarse.planlet.caldav.CalDavClient
import io.github.skyarse.planlet.caldav.CalDavHttpException
import io.github.skyarse.planlet.data.AccountEntity
import io.github.skyarse.planlet.data.PendingOpEntity
import io.github.skyarse.planlet.data.PendingOpType
import io.github.skyarse.planlet.data.ProjectEntity
import io.github.skyarse.planlet.data.SectionEntity
import io.github.skyarse.planlet.data.TaskEntity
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
    fun deletionRequiresAnExactVersionAndAcceptsMissingResources() {
        val noRequest = client { error("Unconditional deletion") }
        assertFalse(noRequest.deleteTask(source, ""))
        assertFalse(noRequest.deleteTask(source, "*"))
        for (code in listOf(204, 404, 410)) {
            val dav = client {
                assertEquals("\"v1\"", it.header("If-Match"))
                code to ""
            }
            assertTrue(dav.deleteTask(source, "\"v1\""))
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
