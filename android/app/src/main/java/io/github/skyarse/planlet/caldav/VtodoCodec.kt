package io.github.skyarse.planlet.caldav

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ParsedVtodo(
    val uid: String,
    val isSection: Boolean,
    val title: String,
    val description: String,
    val dueDateIso: String?,
    val dueEpochMs: Long?,
    val dueHasTime: Boolean,
    val priority: Int,
    val checked: Boolean,
    val completedAtEpochMs: Long?,
    val pinned: Boolean,
    val labels: List<String>,
    val relatedParentId: String?,
    val rrule: String,
    val sortOrder: Int,
    val createdAtEpochMs: Long?,
    val reminderMinutesBefore: Int?,
    val rawVtodo: String
)

data class VtodoTaskInput(
    val uid: String,
    val title: String,
    val description: String,
    val dueDateIso: String?,
    val dueEpochMs: Long?,
    val dueHasTime: Boolean,
    val priority: Int,
    val checked: Boolean,
    val completedAtEpochMs: Long?,
    val pinned: Boolean,
    val labels: List<String>,
    val parentOrSectionId: String?,
    val rrule: String,
    val sortOrder: Int,
    val createdAtEpochMs: Long,
    val reminderMinutesBefore: Int?,
    val existingRawVtodo: String
)

object VtodoCodec {
    const val SECTION_PREFIX = "List : "
    private const val PRODID = "-//Planlet Android (https://github.com/skyarse/Planlet)//EN"

    // Planlet desktop priority scale: 4 = P1 (highest), 3 = P2, 2 = P3, 1 = P4 (none)
    const val PRIORITY_1 = 4
    const val PRIORITY_2 = 3
    const val PRIORITY_3 = 2
    const val PRIORITY_4 = 1

    private val DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.US)
    private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.US)
    private val UTC_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.US)
        .withZone(ZoneOffset.UTC)

    fun parseAll(raw: String, zone: ZoneId = ZoneId.systemDefault()): List<ParsedVtodo> {
        val unfolded = unfoldLines(raw)
        val result = mutableListOf<ParsedVtodo>()
        var i = 0
        while (i < unfolded.size) {
            if (unfolded[i].equals("BEGIN:VTODO", ignoreCase = true)) {
                val start = i
                var depth = 0
                val vtodoLines = mutableListOf<String>()
                i++
                while (i < unfolded.size) {
                    val line = unfolded[i]
                    if (line.startsWith("BEGIN:", ignoreCase = true)) {
                        depth++
                        vtodoLines.add(line)
                    } else if (line.equals("END:VTODO", ignoreCase = true) && depth == 0) {
                        break
                    } else {
                        if (line.startsWith("END:", ignoreCase = true) && depth > 0) {
                            depth--
                        }
                        vtodoLines.add(line)
                    }
                    i++
                }
                if (i < unfolded.size && unfolded[i].equals("END:VTODO", ignoreCase = true)) {
                    parseSingleVtodo(vtodoLines, raw.trim(), zone)?.let { result.add(it) }
                } else if (start < unfolded.size) {
                    // Unterminated VTODO; ignore safely
                    break
                }
            }
            i++
        }
        return result
    }

    fun parseFirst(raw: String, zone: ZoneId = ZoneId.systemDefault()): ParsedVtodo? =
        parseAll(raw, zone).firstOrNull()

    private fun parseSingleVtodo(
        lines: List<String>,
        rawVtodo: String,
        zone: ZoneId
    ): ParsedVtodo? {
        var uid = ""
        var summary = ""
        var description = ""
        var dueDateIso: String? = null
        var dueEpochMs: Long? = null
        var dueHasTime = false
        var priority = PRIORITY_4
        var statusCompleted = false
        var percentComplete = 0
        var completedAtEpochMs: Long? = null
        var pinned = false
        val labels = linkedSetOf<String>()
        var relatedParentId: String? = null
        var rrule = ""
        var sortOrder: Int? = null
        var createdAtEpochMs: Long? = null
        var reminderMinutesBefore: Int? = null

        var inAlarm = false
        var alarmTriggerRaw: String? = null
        var alarmTriggerIsDateTime = false

        for (line in lines) {
            if (line.equals("BEGIN:VALARM", ignoreCase = true)) {
                inAlarm = true
                alarmTriggerRaw = null
                alarmTriggerIsDateTime = false
                continue
            }
            if (line.equals("END:VALARM", ignoreCase = true)) {
                if (inAlarm && !alarmTriggerIsDateTime && alarmTriggerRaw != null && reminderMinutesBefore == null) {
                    parseRelativeTriggerMinutes(alarmTriggerRaw)?.let { reminderMinutesBefore = it }
                }
                inAlarm = false
                continue
            }

            val parsed = splitProperty(line) ?: continue
            val name = parsed.name.uppercase(Locale.US)
            val params = parsed.params
            val value = parsed.value

            if (inAlarm) {
                if (name == "TRIGGER") {
                    val valueParam = params["VALUE"]?.uppercase(Locale.US)
                    alarmTriggerIsDateTime = valueParam == "DATE-TIME"
                    alarmTriggerRaw = value.trim()
                }
                continue
            }

            when (name) {
                "UID" -> uid = value.trim()
                "SUMMARY" -> summary = unescapeText(value)
                "DESCRIPTION" -> description = unescapeText(value)
                "DUE" -> {
                    val dt = parseIcalDateTime(value.trim(), params, zone)
                    if (dt != null) {
                        dueDateIso = dt.dateIso
                        dueEpochMs = dt.epochMs
                        dueHasTime = dt.hasTime
                    }
                }
                "PRIORITY" -> {
                    val p = value.trim().toIntOrNull() ?: 0
                    priority = icalToPlanletPriority(p)
                }
                "STATUS" -> {
                    statusCompleted = value.trim().equals("COMPLETED", ignoreCase = true)
                }
                "PERCENT-COMPLETE" -> {
                    percentComplete = value.trim().toIntOrNull() ?: 0
                }
                "COMPLETED" -> {
                    completedAtEpochMs = parseIcalDateTime(value.trim(), params, zone)?.epochMs
                }
                "X-PINNED" -> {
                    pinned = value.trim().equals("true", ignoreCase = true) || value.trim() == "1"
                }
                "X-APPLE-SORT-ORDER" -> {
                    sortOrder = value.trim().toIntOrNull()
                }
                "CREATED" -> {
                    createdAtEpochMs = parseIcalDateTime(value.trim(), params, zone)?.epochMs
                }
                "CATEGORIES" -> {
                    parseCategories(value).forEach { labels.add(it) }
                }
                "RELATED-TO" -> {
                    val relType = params["RELTYPE"]?.uppercase(Locale.US) ?: "PARENT"
                    if (relType == "PARENT" && relatedParentId == null) {
                        val rel = unescapeText(value).trim()
                        if (rel.isNotEmpty()) {
                            relatedParentId = rel
                        }
                    }
                }
                "RRULE" -> {
                    rrule = value.trim()
                }
            }
        }

        if (uid.isEmpty()) return null
        if (relatedParentId == uid) relatedParentId = null

        val isSection = isVtodoSection(summary)
        val cleanTitle = if (isSection) summary.removePrefix(SECTION_PREFIX).trim() else summary
        val checked = statusCompleted || percentComplete >= 100
        val effectiveSortOrder = sortOrder ?: createdAtEpochMs?.let {
            ((it / 1000L) - 978307200L).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        } ?: 0

        return ParsedVtodo(
            uid = uid,
            isSection = isSection,
            title = cleanTitle,
            description = description,
            dueDateIso = dueDateIso,
            dueEpochMs = dueEpochMs,
            dueHasTime = dueHasTime,
            priority = priority,
            checked = checked,
            completedAtEpochMs = if (checked) completedAtEpochMs else null,
            pinned = pinned,
            labels = labels.toList(),
            relatedParentId = relatedParentId,
            rrule = rrule,
            sortOrder = effectiveSortOrder,
            createdAtEpochMs = createdAtEpochMs,
            reminderMinutesBefore = reminderMinutesBefore,
            rawVtodo = rawVtodo
        )
    }

    fun isVtodoSection(summary: String?): Boolean =
        summary != null && summary.startsWith(SECTION_PREFIX)

    fun serializeSection(uid: String, name: String, now: Instant = Instant.now()): String {
        val out = mutableListOf<String>()
        out += "BEGIN:VCALENDAR"
        out += "VERSION:2.0"
        out += "PRODID:$PRODID"
        out += "BEGIN:VTODO"
        out += "UID:$uid"
        out += "DTSTAMP:${UTC_FMT.format(now)}"
        out += "SUMMARY:${escapeText(SECTION_PREFIX + name.trim())}"
        out += "STATUS:NEEDS-ACTION"
        out += "END:VTODO"
        out += "END:VCALENDAR"
        return out.joinToString("\r\n") { foldLine(it) } + "\r\n"
    }

    fun serializeTask(
        input: VtodoTaskInput,
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault()
    ): String {
        val preservedOuterBefore = mutableListOf<String>()
        val preservedOuterAfter = mutableListOf<String>()
        val preservedVtodoLines = mutableListOf<String>()
        var hasCreated = false

        var handledReminder = false
        if (input.existingRawVtodo.isNotBlank()) {
            val unfolded = unfoldLines(input.existingRawVtodo)
            var state = 0 // 0=before VTODO, 1=inside VTODO, 2=after VTODO
            var inSubComponent = false
            val alarmBuffer = mutableListOf<String>()
            var inAlarm = false

            for (line in unfolded) {
                if (state == 0) {
                    if (line.equals("BEGIN:VTODO", ignoreCase = true)) {
                        state = 1
                    } else if (!line.equals("BEGIN:VCALENDAR", ignoreCase = true) &&
                        !line.equals("END:VCALENDAR", ignoreCase = true) &&
                        !line.startsWith("VERSION:", ignoreCase = true) &&
                        !line.startsWith("PRODID:", ignoreCase = true) &&
                        line.isNotBlank()
                    ) {
                        preservedOuterBefore.add(line)
                    }
                } else if (state == 1) {
                    if (inAlarm) {
                        alarmBuffer.add(line)
                        if (line.equals("END:VALARM", ignoreCase = true)) {
                            inAlarm = false
                            val index = alarmBuffer.indexOfFirst { alarmLine ->
                                val prop = splitProperty(alarmLine)
                                prop != null && prop.name.equals("TRIGGER", true) &&
                                    !prop.params["VALUE"].equals("DATE-TIME", true) &&
                                    parseRelativeTriggerMinutes(prop.value.trim()) != null
                            }
                            if (index < 0 || handledReminder) {
                                preservedVtodoLines.addAll(alarmBuffer)
                            } else {
                                // Only the first relative alarm is editable in the Android UI.
                                handledReminder = true
                                val minutes = input.reminderMinutesBefore
                                if (minutes != null) {
                                    val old = alarmBuffer[index]
                                    if (parseRelativeTriggerMinutes(old.substringAfter(':').trim()) != minutes) {
                                        alarmBuffer[index] = old.substringBefore(':') + ":" + formatRelativeTrigger(minutes)
                                    }
                                    preservedVtodoLines.addAll(alarmBuffer)
                                }
                            }
                            alarmBuffer.clear()
                        }
                        continue
                    }
                    if (line.equals("BEGIN:VALARM", ignoreCase = true)) {
                        inAlarm = true
                        alarmBuffer.clear()
                        alarmBuffer.add(line)
                        continue
                    }
                    if (line.equals("END:VTODO", ignoreCase = true) && !inSubComponent) {
                        state = 2
                        continue
                    }
                    if (line.startsWith("BEGIN:", ignoreCase = true)) {
                        inSubComponent = true
                        preservedVtodoLines.add(line)
                        continue
                    }
                    if (line.startsWith("END:", ignoreCase = true)) {
                        inSubComponent = false
                        preservedVtodoLines.add(line)
                        continue
                    }
                    if (inSubComponent) {
                        preservedVtodoLines.add(line)
                        continue
                    }
                    val prop = splitProperty(line) ?: continue
                    val propName = prop.name.uppercase(Locale.US)
                    if (propName == "CREATED") {
                        hasCreated = true
                        preservedVtodoLines.add(line)
                        continue
                    }
                    if (isManagedProperty(propName, prop.params)) {
                        continue
                    }
                    preservedVtodoLines.add(line)
                } else {
                    if (!line.equals("END:VCALENDAR", ignoreCase = true) && line.isNotBlank()) {
                        preservedOuterAfter.add(line)
                    }
                }
            }
        }

        val out = mutableListOf<String>()
        out += "BEGIN:VCALENDAR"
        out += "VERSION:2.0"
        out += "PRODID:$PRODID"
        out.addAll(preservedOuterBefore)
        out += "BEGIN:VTODO"
        out += "UID:${input.uid}"
        out += "DTSTAMP:${UTC_FMT.format(now)}"
        if (!hasCreated) {
            out += "CREATED:${UTC_FMT.format(Instant.ofEpochMilli(input.createdAtEpochMs))}"
        }
        out += "SUMMARY:${escapeText(input.title)}"
        if (input.description.isNotEmpty()) {
            out += "DESCRIPTION:${escapeText(input.description)}"
        }
        if (input.pinned) {
            out += "X-PINNED:true"
        }
        if (!input.dueDateIso.isNullOrBlank()) {
            val wroteDue = if (input.dueHasTime && input.dueEpochMs != null) {
                out += "DUE:${UTC_FMT.format(Instant.ofEpochMilli(input.dueEpochMs))}"
                true
            } else {
                val localDate = runCatching { LocalDate.parse(input.dueDateIso) }.getOrNull()
                if (localDate != null) {
                    out += "DUE;VALUE=DATE:${DATE_FMT.format(localDate)}"
                    true
                } else {
                    false
                }
            }
            if (wroteDue && input.rrule.isNotBlank()) {
                out += "RRULE:${input.rrule.trim()}"
            }
        }
        if (!input.parentOrSectionId.isNullOrBlank() && input.parentOrSectionId != input.uid) {
            out += "RELATED-TO:${escapeText(input.parentOrSectionId)}"
        }
        if (input.checked) {
            out += "STATUS:COMPLETED"
            out += "PERCENT-COMPLETE:100"
            val completedInstant = input.completedAtEpochMs?.let { Instant.ofEpochMilli(it) } ?: now
            out += "COMPLETED:${UTC_FMT.format(completedInstant)}"
        } else {
            out += "STATUS:NEEDS-ACTION"
        }
        out += "PRIORITY:${planletToIcalPriority(input.priority)}"
        val cleanLabels = input.labels.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanLabels.isNotEmpty()) {
            out += "CATEGORIES:${cleanLabels.joinToString(",") { escapeText(it) }}"
        }
        out += "X-APPLE-SORT-ORDER:${input.sortOrder}"

        if (!handledReminder && input.reminderMinutesBefore != null && !input.dueDateIso.isNullOrBlank()) {
            out += "BEGIN:VALARM"
            out += "TRIGGER:${formatRelativeTrigger(input.reminderMinutesBefore)}"
            out += "ACTION:DISPLAY"
            out += "DESCRIPTION:${escapeText(input.title)}"
            out += "END:VALARM"
        }

        out.addAll(preservedVtodoLines)
        out += "END:VTODO"
        out.addAll(preservedOuterAfter)
        out += "END:VCALENDAR"

        return out.joinToString("\r\n") { foldLine(it) } + "\r\n"
    }

    private fun isManagedProperty(name: String, params: Map<String, String>): Boolean {
        return when (name) {
            "UID", "DTSTAMP", "SUMMARY", "DESCRIPTION", "DUE", "RRULE",
            "STATUS", "PERCENT-COMPLETE", "COMPLETED", "PRIORITY",
            "CATEGORIES", "X-PINNED", "X-APPLE-SORT-ORDER" -> true
            "RELATED-TO" -> {
                val rel = params["RELTYPE"]?.uppercase(Locale.US) ?: "PARENT"
                rel == "PARENT"
            }
            else -> false
        }
    }

    /** Merge independent changes. A missing baseline or divergent edits to one field require review. */
    fun mergeTask(local: VtodoTaskInput, remoteRaw: String): VtodoTaskInput? {
        val base = parseFirst(local.existingRawVtodo) ?: return null
        val remote = parseFirst(remoteRaw) ?: return null
        if (base.uid != local.uid || remote.uid != local.uid || remote.isSection) return null
        var conflict = false
        fun <T> merge(before: T, ours: T, theirs: T): T {
            if (ours == before) return theirs
            if (theirs != before && ours != theirs) conflict = true
            return ours
        }
        val due = merge(
            Triple(base.dueDateIso, base.dueEpochMs, base.dueHasTime),
            Triple(local.dueDateIso, local.dueEpochMs, local.dueHasTime),
            Triple(remote.dueDateIso, remote.dueEpochMs, remote.dueHasTime)
        )
        val completion = merge(
            base.checked to base.completedAtEpochMs, local.checked to local.completedAtEpochMs,
            remote.checked to remote.completedAtEpochMs
        )
        val result = local.copy(
            title = merge(base.title, local.title, remote.title),
            description = merge(base.description, local.description, remote.description),
            dueDateIso = due.first, dueEpochMs = due.second, dueHasTime = due.third,
            checked = completion.first, completedAtEpochMs = completion.second,
            priority = merge(base.priority, local.priority, remote.priority),
            pinned = merge(base.pinned, local.pinned, remote.pinned),
            labels = merge(base.labels, local.labels, remote.labels),
            parentOrSectionId = merge(base.relatedParentId, local.parentOrSectionId, remote.relatedParentId),
            rrule = merge(base.rrule, local.rrule, remote.rrule),
            sortOrder = merge(base.sortOrder, local.sortOrder, remote.sortOrder),
            reminderMinutesBefore = merge(base.reminderMinutesBefore, local.reminderMinutesBefore, remote.reminderMinutesBefore),
            existingRawVtodo = remoteRaw
        )
        return result.takeUnless { conflict }
    }

    fun icalToPlanletPriority(icalPriority: Int): Int = when {
        icalPriority <= 0 -> PRIORITY_4
        icalPriority in 1..4 -> PRIORITY_1
        icalPriority == 5 -> PRIORITY_2
        icalPriority in 6..9 -> PRIORITY_3
        else -> PRIORITY_4
    }

    fun planletToIcalPriority(planletPriority: Int): Int = when (planletPriority) {
        PRIORITY_1 -> 1
        PRIORITY_2 -> 5
        PRIORITY_3 -> 9
        else -> 0
    }

    fun parseRelativeTriggerMinutes(raw: String): Int? {
        val s = raw.trim().uppercase(Locale.US)
        if (s == "PT0S" || s == "-PT0S" || s == "P0D" || s == "PT0M" || s == "-PT0M") {
            return 0
        }
        if (!s.startsWith("-P")) return null
        val body = s.substring(2)
        var totalMinutes = 0
        var num = 0
        var hasDigits = false
        var inTime = false
        for (c in body) {
            when {
                c == 'T' -> inTime = true
                c in '0'..'9' -> {
                    num = num * 10 + (c - '0')
                    hasDigits = true
                }
                hasDigits -> {
                    when {
                        !inTime && c == 'W' -> totalMinutes += num * 7 * 24 * 60
                        !inTime && c == 'D' -> totalMinutes += num * 24 * 60
                        inTime && c == 'H' -> totalMinutes += num * 60
                        inTime && c == 'M' -> totalMinutes += num
                        inTime && c == 'S' -> totalMinutes += (num + 30) / 60
                        else -> return null
                    }
                    num = 0
                    hasDigits = false
                }
                else -> return null
            }
        }
        if (hasDigits) return null
        return totalMinutes
    }

    fun formatRelativeTrigger(minutesBefore: Int): String {
        if (minutesBefore <= 0) return "PT0S"
        if (minutesBefore % (24 * 60) == 0) return "-P${minutesBefore / (24 * 60)}D"
        if (minutesBefore % 60 == 0) return "-PT${minutesBefore / 60}H"
        return "-PT${minutesBefore}M"
    }

    private data class ParsedDateTime(
        val dateIso: String,
        val epochMs: Long,
        val hasTime: Boolean
    )

    private fun parseIcalDateTime(
        value: String,
        params: Map<String, String>,
        localZone: ZoneId
    ): ParsedDateTime? {
        val clean = value.trim()
        if (clean.isEmpty()) return null
        val valueType = params["VALUE"]?.uppercase(Locale.US)
        return try {
            if (valueType == "DATE" || (clean.length == 8 && clean.all { it.isDigit() })) {
                val date = LocalDate.parse(clean.substring(0, 8), DATE_FMT)
                ParsedDateTime(
                    dateIso = date.toString(),
                    epochMs = date.atStartOfDay(localZone).toInstant().toEpochMilli(),
                    hasTime = false
                )
            } else if (clean.endsWith("Z", ignoreCase = true) && clean.length >= 16) {
                val ldt = LocalDateTime.parse(clean.substring(0, 15), DATE_TIME_FMT)
                val zdt = ldt.atZone(ZoneOffset.UTC).withZoneSameInstant(localZone)
                ParsedDateTime(
                    dateIso = zdt.toLocalDate().toString(),
                    epochMs = zdt.toInstant().toEpochMilli(),
                    hasTime = true
                )
            } else if (clean.length >= 15 && clean[8] == 'T') {
                val tzid = params["TZID"]?.trim()?.trim('"')
                val sourceZone = if (!tzid.isNullOrEmpty()) {
                    try {
                        ZoneId.of(tzid)
                    } catch (_: Exception) {
                        localZone
                    }
                } else {
                    localZone
                }
                val ldt = LocalDateTime.parse(clean.substring(0, 15), DATE_TIME_FMT)
                val zdt = ldt.atZone(sourceZone).withZoneSameInstant(localZone)
                ParsedDateTime(
                    dateIso = zdt.toLocalDate().toString(),
                    epochMs = zdt.toInstant().toEpochMilli(),
                    hasTime = true
                )
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private data class IcalProperty(
        val name: String,
        val params: Map<String, String>,
        val value: String
    )

    private fun splitProperty(line: String): IcalProperty? {
        var inQuotes = false
        var colon = -1
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') inQuotes = !inQuotes
            else if (c == ':' && !inQuotes) {
                colon = i
                break
            }
        }
        if (colon <= 0) return null
        val head = line.substring(0, colon)
        val value = line.substring(colon + 1)
        val parts = mutableListOf<String>()
        val cur = StringBuilder()
        inQuotes = false
        for (c in head) {
            if (c == '"') {
                inQuotes = !inQuotes
                cur.append(c)
            } else if (c == ';' && !inQuotes) {
                parts.add(cur.toString())
                cur.setLength(0)
            } else {
                cur.append(c)
            }
        }
        parts.add(cur.toString())
        val name = parts[0].trim()
        val params = LinkedHashMap<String, String>()
        for (idx in 1 until parts.size) {
            val eq = parts[idx].indexOf('=')
            if (eq > 0) {
                val k = parts[idx].substring(0, eq).trim().uppercase(Locale.US)
                val v = parts[idx].substring(eq + 1).trim().trim('"')
                params[k] = v
            }
        }
        return IcalProperty(name, params, value)
    }

    fun unfoldLines(raw: String): List<String> {
        val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
        val out = mutableListOf<String>()
        for (line in normalized.split('\n')) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && out.isNotEmpty()) {
                out[out.lastIndex] = out.last() + line.substring(1)
            } else if (line.isNotEmpty()) {
                out.add(line)
            }
        }
        return out
    }

    fun foldLine(line: String): String {
        val bytes = line.toByteArray(Charsets.UTF_8)
        if (bytes.size <= 75) return line
        val sb = StringBuilder()
        var currentOctets = 0
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val charCount = Character.charCount(cp)
            val chunk = line.substring(i, i + charCount)
            val chunkBytes = chunk.toByteArray(Charsets.UTF_8).size
            if (currentOctets + chunkBytes > 75 && currentOctets > 0) {
                sb.append("\r\n ")
                currentOctets = 1
            }
            sb.append(chunk)
            currentOctets += chunkBytes
            i += charCount
        }
        return sb.toString()
    }

    fun parseCategories(raw: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var escaped = false
        for (c in raw) {
            when {
                escaped -> {
                    when (c) {
                        'n', 'N' -> cur.append('\n')
                        else -> cur.append(c)
                    }
                    escaped = false
                }
                c == '\\' -> escaped = true
                c == ',' -> {
                    val cat = cur.toString().trim()
                    if (cat.isNotEmpty()) out.add(cat)
                    cur.setLength(0)
                }
                else -> cur.append(c)
            }
        }
        val last = cur.toString().trim()
        if (last.isNotEmpty()) out.add(last)
        return out
    }

    fun unescapeText(value: String): String {
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when (val next = value[++i]) {
                    'n', 'N' -> out.append('\n')
                    '\\', ',', ';' -> out.append(next)
                    else -> {
                        out.append('\\')
                        out.append(next)
                    }
                }
            } else {
                out.append(c)
            }
            i++
        }
        return out.toString()
    }

    fun escapeText(value: String): String {
        val out = StringBuilder(value.length)
        for (c in value) {
            when (c) {
                '\\' -> out.append("\\\\")
                ',' -> out.append("\\,")
                ';' -> out.append("\\;")
                '\n' -> out.append("\\n")
                '\r' -> Unit
                else -> out.append(c)
            }
        }
        return out.toString()
    }

    /** Matches desktop Planlet Objects.Project.extract_leading_emoji / format_caldav_description. */
    fun extractLeadingEmoji(raw: String): Pair<String, String> {
        val trimmed = raw.trimStart()
        if (trimmed.isEmpty()) return "" to ""
        val firstCp = trimmed.codePointAt(0)
        if (!isEmojiBase(firstCp)) return "" to trimmed.trim()

        var idx = Character.charCount(firstCp)
        while (idx < trimmed.length) {
            val cp = trimmed.codePointAt(idx)
            if (isEmojiExtender(cp)) {
                idx += Character.charCount(cp)
            } else if (cp == 0x200D) { // ZWJ sequence
                idx += Character.charCount(cp)
                if (idx < trimmed.length) {
                    idx += Character.charCount(trimmed.codePointAt(idx))
                }
            } else {
                break
            }
        }
        val emoji = trimmed.substring(0, idx)
        val rest = trimmed.substring(idx).trim()
        return emoji to rest
    }

    fun formatCaldavDescription(emoji: String, description: String): String {
        val cleanEmoji = emoji.trim()
        val cleanDesc = description.trim()
        return when {
            cleanEmoji.isNotEmpty() && cleanDesc.isNotEmpty() -> "$cleanEmoji $cleanDesc"
            cleanEmoji.isNotEmpty() -> cleanEmoji
            else -> cleanDesc
        }
    }

    private fun isEmojiBase(cp: Int): Boolean {
        if (cp in 0x1F300..0x1FAFF ||
            cp in 0x1F000..0x1F02F ||
            cp in 0x2600..0x27BF ||
            cp in 0x2300..0x23FF ||
            cp in 0x2B00..0x2BFF
        ) return true
        return cp == 0x1F0CF || cp == 0x1F18E || cp in 0x1F191..0x1F19A ||
            cp == 0x00A9 || cp == 0x00AE || cp == 0x203C || cp == 0x2049 ||
            cp == 0x2122 || cp == 0x2139 || cp in 0x2194..0x2199 ||
            cp == 0x21A9 || cp == 0x21AA || cp == 0x25AA || cp == 0x25AB ||
            cp == 0x25B6 || cp == 0x25C0 || cp in 0x25FB..0x25FE ||
            cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299
    }

    private fun isEmojiExtender(cp: Int): Boolean =
        cp == 0xFE0F || cp == 0xFE0E || cp in 0x1F3FB..0x1F3FF || cp in 0xE0020..0xE007F
}
