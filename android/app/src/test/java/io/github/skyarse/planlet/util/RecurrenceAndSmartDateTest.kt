package io.github.skyarse.planlet.util

import io.github.skyarse.planlet.data.TaskEntity
import io.github.skyarse.planlet.notifications.ReminderScheduler
import io.github.skyarse.planlet.ui.buildPlanletTypography
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class RecurrenceAndSmartDateTest {

    @Test
    fun filtersWeekdaysAndAdvancesWithinTheMonth() {
        fun next(rule: String) = RecurrenceEngine.computeNextOccurrence(
            rule, "2027-02-01", null, false, ZoneId.of("UTC")
        )?.nextDueDateIso
        assertEquals("2027-02-15", next("FREQ=MONTHLY;BYMONTHDAY=1,15"))
        assertEquals("2027-02-03", next("FREQ=DAILY;BYDAY=MO,WE,FR"))
        assertEquals("2027-02-22", next("FREQ=MONTHLY;BYDAY=-1MO"))
        assertEquals("2027-03-01", next("FREQ=MONTHLY;BYDAY=1MO"))
    }

    @Test
    fun hourlyUntilIsAnInclusiveInstant() {
        fun next(until: String) = RecurrenceEngine.computeNextOccurrence(
            "FREQ=HOURLY;UNTIL=$until", "2027-02-01", Instant.parse("2027-02-01T15:00:00Z").toEpochMilli(),
            true, ZoneId.of("Europe/Moscow")
        )
        assertNull(next("20270201T153000Z"))
        assertNotNull(next("20270201T160000Z"))
        assertNull(next("20270201T185959"))
    }

    @Test
    fun shortYearIsNotPartiallyConsumed() {
        val today = LocalDate.of(2026, 12, 27)
        assertNull(SmartDateParser.parse("Позвонить 12.05.30", today))
        assertEquals(LocalDate.of(2027, 5, 12), SmartDateParser.parse("Позвонить 12.05", today)?.date)
        val full = SmartDateParser.parse("Позвонить 12.05.2030", today)
        assertEquals("Позвонить", full?.cleanTitle)
        assertEquals(LocalDate.of(2030, 5, 12), full?.date)
    }

    @Test
    fun disabledReminderDiffersFromReminderAtDueTime() {
        val zone = ZoneId.of("UTC")
        val task = TaskEntity(
            id = "t", projectId = "p", title = "Timed", dueDateIso = "2027-02-01",
            dueEpochMs = Instant.parse("2027-02-01T15:00:00Z").toEpochMilli(), dueHasTime = true
        )
        assertNull(ReminderScheduler.computeTriggerEpochMs(task, zone, true))
        assertEquals(task.dueEpochMs, ReminderScheduler.computeTriggerEpochMs(task.copy(reminderMinutesBefore = 0), zone))
    }


    @Test
    fun advancesDailyAndPreservesTime() {
        val zone = ZoneId.of("Europe/Moscow")
        val currentMs = LocalDate.of(2026, 12, 15)
            .atTime(LocalTime.of(18, 30))
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

        val next = RecurrenceEngine.computeNextOccurrence(
            rrule = "FREQ=DAILY;INTERVAL=2",
            currentDueDateIso = "2026-12-15",
            currentDueEpochMs = currentMs,
            dueHasTime = true,
            zone = zone
        )
        assertNotNull(next)
        assertEquals("2026-12-17", next!!.nextDueDateIso)
        val nextTime = Instant.ofEpochMilli(next.nextDueEpochMs).atZone(zone).toLocalTime()
        assertEquals(LocalTime.of(18, 30), nextTime)
    }

    @Test
    fun advancesWeeklyWithByDayAndRespectsCountAndUntil() {
        // 2026-12-15 is Tuesday; BYDAY=MO,TH -> Thursday 2026-12-17
        val next = RecurrenceEngine.computeNextOccurrence(
            rrule = "FREQ=WEEKLY;BYDAY=MO,TH;COUNT=3",
            currentDueDateIso = "2026-12-15",
            currentDueEpochMs = null,
            dueHasTime = false,
            zone = ZoneId.of("UTC")
        )
        assertNotNull(next)
        assertEquals("2026-12-17", next!!.nextDueDateIso)
        assertEquals("FREQ=WEEKLY;BYDAY=MO,TH;COUNT=2", next.updatedRrule)

        val doneByCount = RecurrenceEngine.computeNextOccurrence(
            rrule = "FREQ=DAILY;COUNT=1",
            currentDueDateIso = "2026-12-15",
            currentDueEpochMs = null,
            dueHasTime = false,
            zone = ZoneId.of("UTC")
        )
        assertNull(doneByCount)

        val doneByUntil = RecurrenceEngine.computeNextOccurrence(
            rrule = "FREQ=MONTHLY;BYMONTHDAY=-1;UNTIL=20261231",
            currentDueDateIso = "2026-12-31",
            currentDueEpochMs = null,
            dueHasTime = false,
            zone = ZoneId.of("UTC")
        )
        assertNull(doneByUntil)
    }

    @Test
    fun advancesMonthlyLastDayOfMonth() {
        val next = RecurrenceEngine.computeNextOccurrence(
            rrule = "FREQ=MONTHLY;BYMONTHDAY=-1",
            currentDueDateIso = "2027-01-31",
            currentDueEpochMs = null,
            dueHasTime = false,
            zone = ZoneId.of("UTC")
        )
        assertNotNull(next)
        assertEquals("2027-02-28", next!!.nextDueDateIso)
    }

    @Test
    fun advancesHourlyMinutelyAndPositiveByMonthDay() {
        val zone = ZoneId.of("UTC")
        val baseMs = LocalDate.of(2026, 12, 15)
            .atTime(LocalTime.of(23, 0))
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

        val hourly = RecurrenceEngine.computeNextOccurrence(
            rrule = "FREQ=HOURLY;INTERVAL=3",
            currentDueDateIso = "2026-12-15",
            currentDueEpochMs = baseMs,
            dueHasTime = true,
            zone = zone
        )
        assertNotNull(hourly)
        assertEquals("2026-12-16", hourly!!.nextDueDateIso)
        assertTrue(hourly.requiresTime)
        assertEquals(LocalTime.of(2, 0), Instant.ofEpochMilli(hourly.nextDueEpochMs).atZone(zone).toLocalTime())

        val minutely = RecurrenceEngine.computeNextOccurrence(
            rrule = "FREQ=MINUTELY;INTERVAL=45",
            currentDueDateIso = "2026-12-15",
            currentDueEpochMs = baseMs,
            dueHasTime = true,
            zone = zone
        )
        assertNotNull(minutely)
        assertEquals("2026-12-15", minutely!!.nextDueDateIso)
        assertEquals(LocalTime.of(23, 45), Instant.ofEpochMilli(minutely.nextDueEpochMs).atZone(zone).toLocalTime())

        val byMonthDay = RecurrenceEngine.computeNextOccurrence(
            rrule = "FREQ=MONTHLY;BYMONTHDAY=31",
            currentDueDateIso = "2027-01-15",
            currentDueEpochMs = null,
            dueHasTime = false,
            zone = zone
        )
        assertNotNull(byMonthDay)
        assertEquals("2027-02-28", byMonthDay!!.nextDueDateIso)
    }

    @Test
    fun parsesRussianAndEnglishSmartDates() {
        val today = LocalDate.of(2026, 12, 15) // Tuesday

        val ruTomorrow = SmartDateParser.parse("Купить молоко завтра в 18:00", today)!!
        assertEquals("Купить молоко", ruTomorrow.cleanTitle)
        assertEquals(LocalDate.of(2026, 12, 16), ruTomorrow.date)
        assertEquals(LocalTime.of(18, 0), ruTomorrow.time)

        val ruInDays = SmartDateParser.parse("Оплатить сервер через 3 дня", today)!!
        assertEquals("Оплатить сервер", ruInDays.cleanTitle)
        assertEquals(LocalDate.of(2026, 12, 18), ruInDays.date)
        assertNull(ruInDays.time)

        val ruWeekday = SmartDateParser.parse("Позвонить в пятницу 14:30", today)!!
        assertEquals("Позвонить", ruWeekday.cleanTitle)
        assertEquals(LocalDate.of(2026, 12, 18), ruWeekday.date)
        assertEquals(LocalTime.of(14, 30), ruWeekday.time)

        val ruMonth = SmartDateParser.parse("Подарок 25 дек", today)!!
        assertEquals("Подарок", ruMonth.cleanTitle)
        assertEquals(LocalDate.of(2026, 12, 25), ruMonth.date)

        val enTomorrow = SmartDateParser.parse("Deploy build tomorrow at 09:15", today)!!
        assertEquals("Deploy build", enTomorrow.cleanTitle)
        assertEquals(LocalDate.of(2026, 12, 16), enTomorrow.date)
        assertEquals(LocalTime.of(9, 15), enTomorrow.time)

        assertNull(SmartDateParser.parse("Просто задача без даты", today))
    }

    @Test
    fun extractsCleanUrlsFromMarkdownNotes() {
        val urls = MarkdownFormatter.extractUrls(
            "Смотреть тут: https://aniliberty.top/anime/releases/test. и ещё [ссылка](https://example.com/a)"
        )
        assertEquals(
            listOf("https://aniliberty.top/anime/releases/test", "https://example.com/a"),
            urls
        )
    }

    @Test
    fun morningReminderSchedulesAt9AmOnlyWhenEnabled() {
        val zone = ZoneId.of("Europe/Moscow")
        val dateOnlyTask = TaskEntity(
            id = "t1",
            projectId = "p1",
            title = "Pay bill",
            dueDateIso = "2026-12-20",
            dueHasTime = false,
            reminderMinutesBefore = null
        )
        assertNull(ReminderScheduler.computeTriggerEpochMs(dateOnlyTask, zone, morningReminderForDateOnly = false))
        val triggerMs = ReminderScheduler.computeTriggerEpochMs(dateOnlyTask, zone, morningReminderForDateOnly = true)
        assertNotNull(triggerMs)
        val dt = Instant.ofEpochMilli(triggerMs!!).atZone(zone)
        assertEquals(LocalDate.of(2026, 12, 20), dt.toLocalDate())
        assertEquals(LocalTime.of(9, 0), dt.toLocalTime())

        val noDateTask = dateOnlyTask.copy(dueDateIso = null)
        assertNull(ReminderScheduler.computeTriggerEpochMs(noDateTask, zone, morningReminderForDateOnly = true))
    }

    @Test
    fun unifiedTypographyScalesUniformlyWithSameFontFamily() {
        val t100 = buildPlanletTypography(1.0f)
        val t130 = buildPlanletTypography(1.3f)
        assertEquals(t100.bodyLarge.fontFamily, t100.titleLarge.fontFamily)
        assertEquals(t100.bodyLarge.fontFamily, t100.labelSmall.fontFamily)
        assertTrue(t130.bodyLarge.fontSize.value > t100.bodyLarge.fontSize.value)
        assertTrue(t130.labelSmall.fontSize.value > t100.labelSmall.fontSize.value)
    }
}
