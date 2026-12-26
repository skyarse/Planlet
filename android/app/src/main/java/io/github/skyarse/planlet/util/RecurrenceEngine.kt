package io.github.skyarse.planlet.util

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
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
    private val UNTIL_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.US)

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
        val untilDate = parts["UNTIL"]?.let { parseUntilDate(it) }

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
            "DAILY" -> baseDate.plusDays(interval.toLong())
            "WEEKLY" -> nextWeeklyDate(baseDate, interval, parts["BYDAY"])
            "MONTHLY" -> nextMonthlyDate(baseDate, interval, parts["BYMONTHDAY"])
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

        return RecurrenceAdvance(
            nextDueDateIso = nextDate.toString(),
            nextDueEpochMs = nextEpochMs,
            updatedRrule = updatedRrule
        )
    }

    private fun nextWeeklyDate(baseDate: LocalDate, interval: Int, byDay: String?): LocalDate {
        if (byDay.isNullOrBlank()) {
            return baseDate.plusWeeks(interval.toLong())
        }
        val days = byDay.split(',').mapNotNull { token ->
            when (token.trim().takeLast(2)) {
                "MO" -> DayOfWeek.MONDAY
                "TU" -> DayOfWeek.TUESDAY
                "WE" -> DayOfWeek.WEDNESDAY
                "TH" -> DayOfWeek.THURSDAY
                "FR" -> DayOfWeek.FRIDAY
                "SA" -> DayOfWeek.SATURDAY
                "SU" -> DayOfWeek.SUNDAY
                else -> null
            }
        }.distinct().sortedBy { it.value }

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

    private fun nextMonthlyDate(baseDate: LocalDate, interval: Int, byMonthDay: String?): LocalDate {
        val shifted = baseDate.plusMonths(interval.toLong())
        if (byMonthDay == "-1") {
            return shifted.withDayOfMonth(shifted.lengthOfMonth())
        }
        val dayNum = byMonthDay?.split(',')?.firstOrNull()?.trim()?.toIntOrNull()
        if (dayNum != null && dayNum in 1..31) {
            return shifted.withDayOfMonth(dayNum.coerceAtMost(shifted.lengthOfMonth()))
        }
        return shifted
    }

    private fun parseUntilDate(raw: String): LocalDate? {
        val digits = raw.take(8)
        if (digits.length != 8 || !digits.all { it.isDigit() }) return null
        return try {
            LocalDate.parse(digits, UNTIL_DATE_FMT)
        } catch (_: Exception) {
            null
        }
    }
}
