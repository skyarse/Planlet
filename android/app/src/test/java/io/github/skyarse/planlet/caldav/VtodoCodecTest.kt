package io.github.skyarse.planlet.caldav

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class VtodoCodecTest {

    private val baseTask = VtodoTaskInput(
        uid = "shared", title = "Original", description = "Notes", dueDateIso = "2027-02-01",
        dueEpochMs = null, dueHasTime = false, priority = VtodoCodec.PRIORITY_4, checked = false,
        completedAtEpochMs = null, pinned = false, labels = emptyList(), parentOrSectionId = null,
        rrule = "", sortOrder = 0, createdAtEpochMs = 0, reminderMinutesBefore = null, existingRawVtodo = ""
    )

    @Test
    fun editingFirstReminderPreservesOtherAlarmsAndParameters() {
        val alarms = """
            BEGIN:VALARM
            ACTION:DISPLAY
            TRIGGER;RELATED=END:-PT15M
            DESCRIPTION:First
            END:VALARM
            BEGIN:VALARM
            ACTION:AUDIO
            TRIGGER:-PT30M
            END:VALARM
            BEGIN:VALARM
            ACTION:DISPLAY
            TRIGGER;VALUE=DATE-TIME:20270101T120000Z
            END:VALARM
        """.trimIndent()
        val raw = VtodoCodec.serializeTask(baseTask).replace("END:VTODO", "$alarms\nEND:VTODO")
        val edited = baseTask.copy(existingRawVtodo = raw, title = "Renamed", reminderMinutesBefore = 15)
        assertTrue(VtodoCodec.serializeTask(edited).replace("\r", "").contains(alarms))
        val changed = VtodoCodec.serializeTask(edited.copy(reminderMinutesBefore = 5))
        assertTrue(changed.contains("TRIGGER;RELATED=END:-PT5M"))
        val disabled = VtodoCodec.serializeTask(edited.copy(reminderMinutesBefore = null))
        assertFalse(disabled.contains("DESCRIPTION:First"))
        for (result in listOf(changed, disabled)) {
            assertTrue(result.contains("TRIGGER:-PT30M"))
            assertTrue(result.contains("TRIGGER;VALUE=DATE-TIME:20270101T120000Z"))
        }
    }

    @Test
    fun stalePutFetchesAndMergesBeforeRetryingWithFreshEtag() {
        val local = baseTask.copy(title = "Local", existingRawVtodo = VtodoCodec.serializeTask(baseTask))
        val remote = VtodoCodec.serializeTask(baseTask.copy(description = "Remote"))
        val calls = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            calls.add(request.method)
            val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("Mock")
            when (calls.size) {
                1 -> {
                    assertEquals("\"old\"", request.header("If-Match"))
                    response.code(412).body("".toResponseBody())
                }
                2 -> response.code(200).header("ETag", "\"fresh\"").body(remote.toResponseBody())
                else -> {
                    assertEquals("\"fresh\"", request.header("If-Match"))
                    response.code(204).header("ETag", "\"saved\"").body("".toResponseBody())
                }
            }.build()
        }.build()
        val url = "https://dav.example/tasks/shared.ics"
        val result = CalDavClient(url, "", "", http).putTask(url, local, "\"old\"")!!
        assertEquals(listOf("PUT", "GET", "PUT"), calls)
        assertEquals("\"saved\"", result.etag)
        val saved = VtodoCodec.parseFirst(result.body)!!
        assertEquals("Local", saved.title)
        assertEquals("Remote", saved.description)
    }

    @Test
    fun conflictRetryCombinesIndependentChangesAndRefusesOverwrites() {
        val local = baseTask.copy(title = "Local", existingRawVtodo = VtodoCodec.serializeTask(baseTask))
        val remote = VtodoCodec.serializeTask(baseTask.copy(description = "Remote"))
        val merged = VtodoCodec.mergeTask(local, remote)!!
        assertEquals("Local", merged.title)
        assertEquals("Remote", merged.description)
        assertEquals(remote, merged.existingRawVtodo)
        assertNull(VtodoCodec.mergeTask(local, VtodoCodec.serializeTask(baseTask.copy(title = "Other"))))
        assertNull(VtodoCodec.mergeTask(local, remote.replace("UID:shared", "UID:other")))
        assertNull(VtodoCodec.mergeTask(local.copy(existingRawVtodo = ""), remote))
    }


    @Test
    fun parsesUtcDueInLocalTimezoneAndPreservesTime() {
        val raw = """
            
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VTODO
            UID:task-utc-1
            SUMMARY:Вечерняя задача
            DTSTART:20261214T090000Z
            DUE:20261214T223000Z
            PRIORITY:1
            X-PINNED:true
            CATEGORIES:Работа\, важное,Дом
            RRULE:FREQ=WEEKLY
            BEGIN:VALARM
            TRIGGER:-PT15M
            ACTION:DISPLAY
            DESCRIPTION:Вечерняя задача
            END:VALARM
            END:VTODO
            END:VCALENDAR
            
        """.trimIndent()

        val moscow = ZoneId.of("Europe/Moscow") // UTC+3 -> 2026-12-15 01:30
        val parsed = VtodoCodec.parseFirst(raw, moscow)
        assertNotNull(parsed)
        parsed!!
        assertEquals("task-utc-1", parsed.uid)
        assertFalse(parsed.isSection)
        assertEquals("Вечерняя задача", parsed.title)
        assertEquals("2026-12-15", parsed.dueDateIso)
        assertTrue(parsed.dueHasTime)
        assertEquals(VtodoCodec.PRIORITY_1, parsed.priority)
        assertTrue(parsed.pinned)
        assertEquals(listOf("Работа, важное", "Дом"), parsed.labels)
        assertEquals("FREQ=WEEKLY", parsed.rrule)
        assertEquals(15, parsed.reminderMinutesBefore)
    }

    @Test
    fun parsesDateOnlyDueWithoutTime() {
        val raw = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VTODO
            UID:task-date-only
            SUMMARY:Без времени
            DUE;VALUE=DATE:20261220
            STATUS:COMPLETED
            END:VTODO
            END:VCALENDAR
        """.trimIndent()

        val parsed = VtodoCodec.parseFirst(raw, ZoneId.of("UTC"))!!
        assertEquals("2026-12-20", parsed.dueDateIso)
        assertFalse(parsed.dueHasTime)
        assertTrue(parsed.checked)
        assertEquals(VtodoCodec.PRIORITY_4, parsed.priority)
    }

    @Test
    fun recognizesAndSerializesPlanletSections() {
        val vtodo = VtodoCodec.serializeSection(
            uid = "sec-123",
            name = "Посмотреть позже",
            now = Instant.parse("2026-12-15T10:00:00Z")
        )
        val parsed = VtodoCodec.parseFirst(vtodo, ZoneId.of("UTC"))!!
        assertTrue(parsed.isSection)
        assertEquals("sec-123", parsed.uid)
        assertEquals("Посмотреть позже", parsed.title)
    }

    @Test
    fun roundTripPreservesUnknownPropertiesAndCyrillicFolding() {
        val original = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VTODO
            UID:rt-1
            CREATED:20261201T080000Z
            SUMMARY:Old title
            LOCATION:Home Office
            X-CUSTOM-FIELD:keep-me
            END:VTODO
            END:VCALENDAR
        """.trimIndent()

        val longTitle = "Очень длинное название задачи на русском языке для проверки корректного сворачивания строк RFC 5545"
        val serialized = VtodoCodec.serializeTask(
            VtodoTaskInput(
                uid = "rt-1",
                title = longTitle,
                description = "Строка 1\nСтрока 2, с запятой; и точкой",
                dueDateIso = "2026-12-31",
                dueEpochMs = Instant.parse("2026-12-31T18:00:00Z").toEpochMilli(),
                dueHasTime = true,
                priority = VtodoCodec.PRIORITY_2,
                checked = false,
                completedAtEpochMs = null,
                pinned = true,
                labels = listOf("Кино", "Семья"),
                parentOrSectionId = "sec-123",
                rrule = "FREQ=MONTHLY",
                sortOrder = 42,
                createdAtEpochMs = Instant.parse("2026-12-01T08:00:00Z").toEpochMilli(),
                reminderMinutesBefore = 60,
                existingRawVtodo = original
            ),
            now = Instant.parse("2026-12-15T12:00:00Z"),
            zone = ZoneId.of("UTC")
        )

        assertTrue(serialized.contains("LOCATION:Home Office"))
        assertTrue(serialized.contains("X-CUSTOM-FIELD:keep-me"))
        assertTrue(serialized.contains("CREATED:20261201T080000Z"))
        assertTrue(serialized.contains("TRIGGER:-PT1H"))

        val parsed = VtodoCodec.parseFirst(serialized, ZoneId.of("UTC"))!!
        assertEquals(longTitle, parsed.title)
        assertEquals("Строка 1\nСтрока 2, с запятой; и точкой", parsed.description)
        assertEquals("2026-12-31", parsed.dueDateIso)
        assertTrue(parsed.dueHasTime)
        assertEquals(VtodoCodec.PRIORITY_2, parsed.priority)
        assertEquals(listOf("Кино", "Семья"), parsed.labels)
        assertEquals("sec-123", parsed.relatedParentId)
        assertEquals(42, parsed.sortOrder)
        assertEquals(60, parsed.reminderMinutesBefore)
    }

    @Test
    fun extractsAndFormatsProjectEmoji() {
        val (emoji, rest) = VtodoCodec.extractLeadingEmoji("🎬 Фильмы и сериалы")
        assertEquals("🎬", emoji)
        assertEquals("Фильмы и сериалы", rest)
        assertEquals("🎬 Фильмы и сериалы", VtodoCodec.formatCaldavDescription(emoji, rest))

        val (noEmoji, plain) = VtodoCodec.extractLeadingEmoji("Обычное описание")
        assertEquals("", noEmoji)
        assertEquals("Обычное описание", plain)
    }

    @Test
    fun ignoresSelfReferencingRelatedTo() {
        val raw = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VTODO
            UID:self-1
            SUMMARY:Loop
            RELATED-TO:self-1
            END:VTODO
            END:VCALENDAR
        """.trimIndent()
        val parsed = VtodoCodec.parseFirst(raw)!!
        assertNull(parsed.relatedParentId)
    }
}
