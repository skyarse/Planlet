package io.github.skyarse.planlet.util

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class RecurrenceAdvance(
    val nextDueDateIso: String,
    val nextDueEpochMs: Long,
    val updatedRrule: String,
    val requiresTime: Boolean = false
)

/**
 * Computes the next occurrence of a recurring VTODO when completed,
 * matching desktop Planlet's RRULE semantics (FREQ, INTERVAL, BYDAY, BYMONTHDAY=-1, COUNT, UNTIL).
 */
object RecurrenceEngine {
    private val UNTIL_DATE_FMT = DateTimeFormatter.BASIC_ISO_DATE
    private val UNTIL_TIME_FMT = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss", Locale.US)

    fun computeNextOccurrence(
        rrule: String,
        currentDueDateIso: String?,
        currentDueEpochMs: Long?,
        dueHasTime: Boolean,
        zone: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zone)
    ): RecurrenceAdvance? {
        val cleanRule = rrule.trim()
        if (cleanRule.isEmpty()) return null

        val parts = LinkedHashMap<String, String>()
        for (token in cleanRule.split(';')) {
            val eq = token.indexOf('=')
            if (eq > 0) {
                val k = token.substring(0, eq).trim().uppercase(Locale.US)
                val v = token.substring(eq + 1).trim().uppercase(Locale.US)
                if (k.isNotEmpty() && v.isNotEmpty()) parts[k] = v
            }
        }

        val freq = parts["FREQ"] ?: return null
        val interval = (parts["INTERVAL"]?.toIntOrNull() ?: 1).coerceAtLeast(1)
        val count = parts["COUNT"]?.toIntOrNull()
        if (count != null && count <= 1) {
            // Final occurrence was just completed
            return null
        }
        val until = parts["UNTIL"]
        val untilDate = until?.takeIf { it.length == 8 }?.let {
            runCatching { LocalDate.parse(it, UNTIL_DATE_FMT) }.getOrNull() ?: return null
        }
        val untilInstant = until?.takeIf { it.length != 8 }?.let {
            runCatching {
                val end = LocalDateTime.parse(it.removeSuffix("Z"), UNTIL_TIME_FMT)
                end.atZone(if (it.endsWith("Z")) ZoneOffset.UTC else zone).toInstant()
            }.getOrNull() ?: return null
        }
        val weekdays = parts["BYDAY"]?.split(',')?.map { code ->
            val day = DayOfWeek.values().firstOrNull { it.name.take(2) == code.takeLast(2) } ?: return null
            val ordinal = if (code.length == 2) 0 else {
                if (freq != "MONTHLY") return null
                code.dropLast(2).toIntOrNull()?.takeIf { it != 0 && it in -5..5 } ?: return null
            }
            day to ordinal
        }.orEmpty()
        val days = weekdays.map { it.first }.distinct().sortedBy { it.value }
        if (days.isNotEmpty() && freq !in listOf("DAILY", "WEEKLY", "MONTHLY")) return null
        if ("BYMONTHDAY" in parts && freq != "MONTHLY") return null

        val baseDate = try {
            if (!currentDueDateIso.isNullOrBlank()) LocalDate.parse(currentDueDateIso) else today
        } catch (_: Exception) {
            today
        }
        val preservedTime: LocalTime? = if (dueHasTime && currentDueEpochMs != null) {
            Instant.ofEpochMilli(currentDueEpochMs).atZone(zone).toLocalTime()
        } else {
            null
        }

        val updatedRrule = if (count != null) {
            parts["COUNT"] = (count - 1).toString()
            parts.entries.joinToString(";") { "${it.key}=${it.value}" }
        } else {
            cleanRule
        }

        if (freq == "HOURLY" || freq == "MINUTELY") {
            val baseZdt = if (dueHasTime && currentDueEpochMs != null) {
                Instant.ofEpochMilli(currentDueEpochMs).atZone(zone)
            } else {
                baseDate.atStartOfDay(zone)
            }
            val nextZdt = if (freq == "HOURLY") {
                baseZdt.plusHours(interval.toLong())
            } else {
                baseZdt.plusMinutes(interval.toLong())
            }
            val nextDate = nextZdt.toLocalDate()
            if (untilInstant != null && nextZdt.toInstant().isAfter(untilInstant)) return null
            if (untilDate != null && nextDate.isAfter(untilDate)) {
                return null
            }
            return RecurrenceAdvance(
                nextDueDateIso = nextDate.toString(),
                nextDueEpochMs = nextZdt.toInstant().toEpochMilli(),
                updatedRrule = updatedRrule,
                requiresTime = true
            )
        }

        val nextDate = when (freq) {
            "DAILY" -> (1..7).asSequence().map { baseDate.plusDays(interval.toLong() * it) }
                .firstOrNull { days.isEmpty() || it.dayOfWeek in days } ?: return null
            "WEEKLY" -> nextWeeklyDate(baseDate, interval, days)
            "MONTHLY" -> nextMonthlyDate(baseDate, interval, parts["BYMONTHDAY"], weekdays) ?: return null
            "YEARLY" -> baseDate.plusYears(interval.toLong())
            else -> return null
        }

        if (untilDate != null && nextDate.isAfter(untilDate)) {
            return null
        }

        val nextEpochMs = if (preservedTime != null) {
            nextDate.atTime(preservedTime).atZone(zone).toInstant().toEpochMilli()
        } else {
            nextDate.atStartOfDay(zone).toInstant().toEpochMilli()
        }

        if (untilInstant != null && Instant.ofEpochMilli(nextEpochMs).isAfter(untilInstant)) return null
        return RecurrenceAdvance(
            nextDueDateIso = nextDate.toString(),
            nextDueEpochMs = nextEpochMs,
            updatedRrule = updatedRrule
        )
    }

    private fun nextWeeklyDate(baseDate: LocalDate, interval: Int, days: List<DayOfWeek>): LocalDate {
        if (days.isEmpty()) return baseDate.plusWeeks(interval.toLong())

        // Look for a later matching day within the same ISO week (Mon..Sun)
        val laterInSameWeek = days.firstOrNull { it.value > baseDate.dayOfWeek.value }
        if (laterInSameWeek != null) {
            return baseDate.plusDays((laterInSameWeek.value - baseDate.dayOfWeek.value).toLong())
        }

        // Advance to the start of the week + interval weeks, then pick the earliest matching weekday
        val weekStart = baseDate.minusDays((baseDate.dayOfWeek.value - DayOfWeek.MONDAY.value).toLong())
        val targetWeekStart = weekStart.plusWeeks(interval.toLong())
        return targetWeekStart.plusDays((days.first().value - DayOfWeek.MONDAY.value).toLong())
    }

    private fun nextMonthlyDate(
        base: LocalDate, interval: Int, byMonthDay: String?, weekdays: List<Pair<DayOfWeek, Int>>
    ): LocalDate? {
        val dates = byMonthDay?.split(',')?.map {
            it.toIntOrNull()?.takeIf { day -> day != 0 && day in -31..31 } ?: return null
        }.orEmpty()
        if (dates.isEmpty() && weekdays.isEmpty()) return base.plusMonths(interval.toLong())

        // A single day retains Planlet's end-of-short-month fallback.
        val start = if (dates.size == 1 && weekdays.isEmpty()) 1 else 0
        for (step in start..4800) {
            val month = base.withDayOfMonth(1).plusMonths(step.toLong() * interval)
            val length = month.lengthOfMonth()
            val candidates = if (dates.isEmpty()) (1..length).toList() else dates.map {
                if (it < 0) length + 1 + it else if (start == 1) it.coerceAtMost(length) else it
            }.sorted()
            for (day in candidates) {
                if (day !in 1..length) continue
                val date = month.withDayOfMonth(day)
                if (date <= base) continue
                if (weekdays.isEmpty() || weekdays.any { (weekday, ordinal) ->
                        date.dayOfWeek == weekday && (ordinal == 0 ||
                            ordinal == (day - 1) / 7 + 1 || ordinal == -((length - day) / 7 + 1))
                    }) return date
            }
        }
        return null
    }
}
