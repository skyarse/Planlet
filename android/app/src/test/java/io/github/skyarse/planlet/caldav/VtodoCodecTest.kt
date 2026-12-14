package io.github.skyarse.planlet.caldav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class VtodoCodecTest {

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
