package io.github.skyarse.planlet.util

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

data class SmartDateMatch(
    val cleanTitle: String,
    val date: LocalDate,
    val time: LocalTime?,
    val matchedText: String
)

/**
 * Lightweight Russian & English natural-language date/time extractor for task titles
 * (e.g. "Купить молоко завтра в 18:00", "Оплатить сервер через 3 дня", "Call mom next Friday 14:30").
 */
object SmartDateParser {
    private val RU_MONTHS = mapOf(
        "янв" to 1, "января" to 1, "январь" to 1,
        "фев" to 2, "февраля" to 2, "февраль" to 2,
        "мар" to 3, "марта" to 3, "март" to 3,
        "апр" to 4, "апреля" to 4, "апрель" to 4,
        "май" to 5, "мая" to 5,
        "июн" to 6, "июня" to 6, "июнь" to 6,
        "июл" to 7, "июля" to 7, "июль" to 7,
        "авг" to 8, "августа" to 8, "август" to 8,
        "сен" to 9, "сент" to 9, "сентября" to 9, "сентябрь" to 9,
        "окт" to 10, "октября" to 10, "октябрь" to 10,
        "ноя" to 11, "ноября" to 11, "ноябрь" to 11,
        "дек" to 12, "декабря" to 12, "декабрь" to 12
    )

    private val EN_MONTHS = mapOf(
        "jan" to 1, "january" to 1,
        "feb" to 2, "february" to 2,
        "mar" to 3, "march" to 3,
        "apr" to 4, "april" to 4,
        "may" to 5,
        "jun" to 6, "june" to 6,
        "jul" to 7, "july" to 7,
        "aug" to 8, "august" to 8,
        "sep" to 9, "sept" to 9, "september" to 9,
        "oct" to 10, "october" to 10,
        "nov" to 11, "november" to 11,
        "dec" to 12, "december" to 12
    )

    private val RU_WEEKDAYS = mapOf(
        "понедельник" to DayOfWeek.MONDAY, "пн" to DayOfWeek.MONDAY,
        "вторник" to DayOfWeek.TUESDAY, "вт" to DayOfWeek.TUESDAY,
        "среду" to DayOfWeek.WEDNESDAY, "среда" to DayOfWeek.WEDNESDAY, "ср" to DayOfWeek.WEDNESDAY,
        "четверг" to DayOfWeek.THURSDAY, "чт" to DayOfWeek.THURSDAY,
        "пятницу" to DayOfWeek.FRIDAY, "пятница" to DayOfWeek.FRIDAY, "пт" to DayOfWeek.FRIDAY,
        "субботу" to DayOfWeek.SATURDAY, "суббота" to DayOfWeek.SATURDAY, "сб" to DayOfWeek.SATURDAY,
        "воскресенье" to DayOfWeek.SUNDAY, "вс" to DayOfWeek.SUNDAY
    )

    private val EN_WEEKDAYS = mapOf(
        "monday" to DayOfWeek.MONDAY, "mon" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY, "tue" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY, "wed" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "thu" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY, "fri" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY, "sat" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY, "sun" to DayOfWeek.SUNDAY
    )

    private val TIME_REGEX = Regex(
        """(?i)(?:^|\s)(?:(?:в|at)\s+)?([01]?\d|2[0-3]):([0-5]\d)(?=$|\s|[,.;!?])"""
    )
    private val RELATIVE_RU_REGEX = Regex(
        """(?iu)(?:^|\s)(послезавтра|завтра|сегодня)(?=$|\s|[,.;!?])"""
    )
    private val RELATIVE_EN_REGEX = Regex(
        """(?i)(?:^|\s)(today|tomorrow|tmr)(?=$|\s|[,.;!?])"""
    )
    private val IN_DAYS_RU_REGEX = Regex(
        """(?iu)(?:^|\s)через\s+(\d{1,3})\s+(д(?:ень|ня|ней)|недел(?:ю|и|ь))(?=$|\s|[,.;!?])"""
    )
    private val IN_DAYS_EN_REGEX = Regex(
        """(?i)(?:^|\s)in\s+(\d{1,3})\s+(days?|weeks?)(?=$|\s|[,.;!?])"""
    )
    private val WEEKDAY_RU_REGEX = Regex(
        """(?iu)(?:^|\s)(?:(?:в|во|на)\s+)?(понедельник|вторник|среду|среда|четверг|пятницу|пятница|субботу|суббота|воскресенье|пн|вт|ср|чт|пт|сб|вс)(?=$|\s|[,.;!?])"""
    )
    private val WEEKDAY_EN_REGEX = Regex(
        """(?i)(?:^|\s)(?:(?:on|next)\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday|mon|tue|wed|thu|fri|sat|sun)(?=$|\s|[,.;!?])"""
    )
    private val DAY_MONTH_RU_REGEX = Regex(
        """(?iu)(?:^|\s)(\d{1,2})\s+(января|январь|янв|февраля|февраль|фев|марта|март|мар|апреля|апрель|апр|мая|май|июня|июнь|июн|июля|июль|июл|августа|август|авг|сентября|сентябрь|сент|сен|октября|октябрь|окт|ноября|ноябрь|ноя|декабря|декабрь|дек)(?:\s+(\d{4}))?(?=$|\s|[,.;!?])"""
    )
    private val DAY_MONTH_EN_REGEX = Regex(
        """(?i)(?:^|\s)(?:(\d{1,2})\s+(january|jan|february|feb|march|mar|april|apr|may|june|jun|july|jul|august|aug|september|sept|sep|october|oct|november|nov|december|dec)|(january|jan|february|feb|march|mar|april|apr|may|june|jun|july|jul|august|aug|september|sept|sep|october|oct|november|nov|december|dec)\s+(\d{1,2}))(?:\s+(\d{4}))?(?=$|\s|[,.;!?])"""
    )
    private val NUMERIC_DATE_REGEX = Regex(
        """(?:^|\s)(\d{1,2})\.(\d{1,2})(?:\.(\d{4}))?(?!\.\d)(?=$|\s|[,.;!?])"""
    )

    fun parse(input: String, today: LocalDate = LocalDate.now()): SmartDateMatch? {
        if (input.isBlank()) return null

        var working = input
        var foundDate: LocalDate? = null
        val matchedParts = mutableListOf<String>()

        // 1. Explicit date expressions
        findFirstDate(working, today)?.let { (date, range) ->
            foundDate = date
            matchedParts.add(working.substring(range).trim())
            working = working.removeRange(range)
        }

        // 2. Optional time expression (e.g. "в 18:30", "at 09:00", "14:15")
        var foundTime: LocalTime? = null
        val timeMatch = TIME_REGEX.find(working)
        if (timeMatch != null) {
            val h = timeMatch.groupValues[1].toIntOrNull()
            val m = timeMatch.groupValues[2].toIntOrNull()
            if (h != null && m != null && h in 0..23 && m in 0..59) {
                foundTime = LocalTime.of(h, m)
                matchedParts.add(timeMatch.value.trim())
                working = working.removeRange(timeMatch.range)
                if (foundDate == null) {
                    foundDate = today
                }
            }
        }

        val finalDate = foundDate ?: return null
        val cleanTitle = working.replace(Regex("""\s{2,}"""), " ").trim().trimEnd(',', ';')
        if (cleanTitle.isEmpty()) return null

        return SmartDateMatch(
            cleanTitle = cleanTitle,
            date = finalDate,
            time = foundTime,
            matchedText = matchedParts.joinToString(" ")
        )
    }

    private fun findFirstDate(text: String, today: LocalDate): Pair<LocalDate, IntRange>? {
        RELATIVE_RU_REGEX.find(text)?.let { m ->
            val date = when (m.groupValues[1].lowercase(Locale.ROOT)) {
                "сегодня" -> today
                "завтра" -> today.plusDays(1)
                "послезавтра" -> today.plusDays(2)
                else -> return null
            }
            return date to m.range
        }

        RELATIVE_EN_REGEX.find(text)?.let { m ->
            val date = when (m.groupValues[1].lowercase(Locale.US)) {
                "today" -> today
                "tomorrow", "tmr" -> today.plusDays(1)
                else -> return null
            }
            return date to m.range
        }

        IN_DAYS_RU_REGEX.find(text)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: return null
            val unit = m.groupValues[2].lowercase(Locale.ROOT)
            val date = if (unit.startsWith("недел")) today.plusWeeks(n) else today.plusDays(n)
            return date to m.range
        }

        IN_DAYS_EN_REGEX.find(text)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: return null
            val unit = m.groupValues[2].lowercase(Locale.US)
            val date = if (unit.startsWith("week")) today.plusWeeks(n) else today.plusDays(n)
            return date to m.range
        }

        DAY_MONTH_RU_REGEX.find(text)?.let { m ->
            val day = m.groupValues[1].toIntOrNull() ?: return null
            val month = RU_MONTHS[m.groupValues[2].lowercase(Locale.ROOT)] ?: return null
            val year = m.groupValues[3].toIntOrNull()
            val date = resolveDayMonth(day, month, year, today) ?: return null
            return date to m.range
        }

        DAY_MONTH_EN_REGEX.find(text)?.let { m ->
            val day = (m.groupValues[1].ifEmpty { m.groupValues[4] }).toIntOrNull() ?: return null
            val monthStr = (m.groupValues[2].ifEmpty { m.groupValues[3] }).lowercase(Locale.US)
            val month = EN_MONTHS[monthStr] ?: return null
            val year = m.groupValues[5].toIntOrNull()
            val date = resolveDayMonth(day, month, year, today) ?: return null
            return date to m.range
        }

        NUMERIC_DATE_REGEX.find(text)?.let { m ->
            val day = m.groupValues[1].toIntOrNull() ?: return null
            val month = m.groupValues[2].toIntOrNull() ?: return null
            val year = m.groupValues[3].toIntOrNull()
            if (month in 1..12 && day in 1..31) {
                val date = resolveDayMonth(day, month, year, today) ?: return null
                return date to m.range
            }
        }

        WEEKDAY_RU_REGEX.find(text)?.let { m ->
            val dow = RU_WEEKDAYS[m.groupValues[1].lowercase(Locale.ROOT)] ?: return null
            return nextWeekday(today, dow) to m.range
        }

        WEEKDAY_EN_REGEX.find(text)?.let { m ->
            val dow = EN_WEEKDAYS[m.groupValues[1].lowercase(Locale.US)] ?: return null
            return nextWeekday(today, dow) to m.range
        }

        return null
    }

    private fun resolveDayMonth(day: Int, month: Int, explicitYear: Int?, today: LocalDate): LocalDate? {
        if (explicitYear != null) {
            return safeDate(explicitYear, month, day)
        }
        val candidate = safeDate(today.year, month, day)
        if (candidate != null && !candidate.isBefore(today)) {
            return candidate
        }
        // Roll forward to next valid year (handles Feb 29 leap years safely)
        for (offset in 1..4) {
            val next = safeDate(today.year + offset, month, day)
            if (next != null) return next
        }
        return null
    }

    private fun safeDate(year: Int, month: Int, day: Int): LocalDate? = try {
        LocalDate.of(year, month, day)
    } catch (_: Exception) {
        null
    }

    private fun nextWeekday(today: LocalDate, target: DayOfWeek): LocalDate {
        val diff = (target.value - today.dayOfWeek.value + 7) % 7
        return today.plusDays(if (diff == 0) 7L else diff.toLong())
    }
}
