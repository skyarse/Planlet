package io.github.skyarse.planlet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.skyarse.planlet.R
import io.github.skyarse.planlet.caldav.VtodoCodec
import io.github.skyarse.planlet.data.LocalIds
import io.github.skyarse.planlet.data.ProjectEntity
import io.github.skyarse.planlet.data.SectionEntity
import io.github.skyarse.planlet.data.TaskEntity
import io.github.skyarse.planlet.data.UserSettings
import io.github.skyarse.planlet.util.MarkdownFormatter
import io.github.skyarse.planlet.util.SmartDateParser
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskEditorSheet(
    existingTask: TaskEntity?,
    defaultProjectId: String,
    defaultSectionId: String?,
    defaultDueDateIso: String?,
    settings: UserSettings,
    projects: List<ProjectEntity>,
    sections: List<SectionEntity>,
    subtasks: List<TaskEntity>,
    knownLabels: List<String>,
    onDismiss: () -> Unit,
    onSave: (TaskEntity, String?) -> Unit,
    onDelete: (String) -> Unit,
    onAddSubtask: (TaskEntity, String) -> Unit,
    onToggleSubtask: (String, Boolean) -> Unit,
    onDeleteSubtask: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val zone = remember { ZoneId.systemDefault() }
    val uriHandler = LocalUriHandler.current
    val kbOptions = remember(settings.keyboardAutoCorrect) {
        KeyboardOptions(autoCorrectEnabled = settings.keyboardAutoCorrect)
    }

    var title by remember(existingTask?.id) { mutableStateOf(existingTask?.title ?: "") }
    var notes by remember(existingTask?.id) { mutableStateOf(existingTask?.description ?: "") }
    var projectId by remember(existingTask?.id) {
        mutableStateOf(existingTask?.projectId ?: defaultProjectId.ifBlank { LocalIds.INBOX_PROJECT_ID })
    }
    var sectionId by remember(existingTask?.id) {
        mutableStateOf(existingTask?.sectionId ?: defaultSectionId)
    }
    var dueDateIso by remember(existingTask?.id) {
        mutableStateOf(existingTask?.dueDateIso ?: defaultDueDateIso)
    }
    var dueHasTime by remember(existingTask?.id) {
        mutableStateOf(existingTask?.dueHasTime ?: false)
    }
    val initialTime = remember(existingTask?.id) {
        if (existingTask?.dueHasTime == true && existingTask.dueEpochMs != null) {
            Instant.ofEpochMilli(existingTask.dueEpochMs).atZone(zone).toLocalTime()
        } else {
            LocalTime.of(9, 0)
        }
    }
    var dueHour by remember(existingTask?.id) { mutableIntStateOf(initialTime.hour) }
    var dueMinute by remember(existingTask?.id) { mutableIntStateOf(initialTime.minute) }
    var priority by remember(existingTask?.id) {
        mutableIntStateOf(existingTask?.priority ?: settings.defaultPriority)
    }
    var labelsText by remember(existingTask?.id) { mutableStateOf(existingTask?.labelsCsv ?: "") }
    var pinned by remember(existingTask?.id) { mutableStateOf(existingTask?.pinned ?: false) }
    var rrule by remember(existingTask?.id) { mutableStateOf(existingTask?.rrule ?: "") }
    var reminderMinutes by remember(existingTask?.id) {
        mutableStateOf(
            if (existingTask != null) existingTask.reminderMinutesBefore
            else if (defaultDueDateIso != null) settings.defaultReminderMinutes
            else null
        )
    }
    var newSubtaskTitle by remember { mutableStateOf("") }

    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showProjectMenu by remember { mutableStateOf(false) }
    var showSectionMenu by remember { mutableStateOf(false) }
    var showRepeatMenu by remember { mutableStateOf(false) }
    var showReminderMenu by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val smartDateMatch = remember(title, settings.smartDateRecognition) {
        if (settings.smartDateRecognition) SmartDateParser.parse(title) else null
    }
    val noteUrls = remember(notes) { MarkdownFormatter.extractUrls(notes) }

    val projectSections = remember(sections, projectId) {
        sections.filter { it.projectId == projectId }
    }
    val currentProject = projects.firstOrNull { it.id == projectId }
    val currentSection = projectSections.firstOrNull { it.id == sectionId }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(if (existingTask == null) R.string.task_new else R.string.task_edit),
                    style = MaterialTheme.typography.titleMedium
                )
                if (existingTask != null) {
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(
                            Icons.Rounded.Delete,
                            contentDescription = stringResource(R.string.action_delete),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it.replace('\n', ' ') },
                label = { Text(stringResource(R.string.task_title_hint)) },
                minLines = 1,
                maxLines = 4,
                keyboardOptions = kbOptions,
                modifier = Modifier.fillMaxWidth()
            )

            if (smartDateMatch != null) {
                val formattedDate = formatDateShort(smartDateMatch.date.toString())
                val formattedSummary = if (smartDateMatch.time != null) {
                    "$formattedDate ${formatClockTime(smartDateMatch.time.hour, smartDateMatch.time.minute, settings.use24HourClock)}"
                } else {
                    formattedDate
                }
                AssistChip(
                    onClick = {
                        title = smartDateMatch.cleanTitle
                        if (dueDateIso == null && reminderMinutes == null) {
                            reminderMinutes = settings.defaultReminderMinutes
                        }
                        dueDateIso = smartDateMatch.date.toString()
                        if (smartDateMatch.time != null) {
                            dueHour = smartDateMatch.time.hour
                            dueMinute = smartDateMatch.time.minute
                            dueHasTime = true
                        }
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    label = {
                        Text(
                            stringResource(R.string.smart_date_apply, formattedSummary),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                )
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text(stringResource(R.string.task_notes_hint)) },
                minLines = 2,
                maxLines = 5,
                keyboardOptions = kbOptions,
                modifier = Modifier.fillMaxWidth()
            )

            if (noteUrls.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    noteUrls.take(4).forEach { url ->
                        val shortHost = url.removePrefix("https://").removePrefix("http://").take(32)
                        AssistChip(
                            onClick = {
                                try {
                                    uriHandler.openUri(url)
                                } catch (_: Exception) {
                                }
                            },
                            leadingIcon = { Icon(Icons.Rounded.OpenInNew, null, Modifier.size(15.dp)) },
                            label = {
                                Text(
                                    shortHost,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }

            if (existingTask?.parentId.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { showProjectMenu = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val label = currentProject?.let {
                                if (it.emoji.isNotBlank()) "${it.emoji} ${it.name}" else it.name
                            } ?: stringResource(R.string.nav_inbox)
                            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(
                            expanded = showProjectMenu,
                            onDismissRequest = { showProjectMenu = false }
                        ) {
                            for (p in projects) {
                                val label = if (p.emoji.isNotBlank()) "${p.emoji} ${p.name}" else p.name
                                DropdownMenuItem(
                                    text = { Text(label, style = MaterialTheme.typography.bodyMedium) },
                                    onClick = {
                                        if (projectId != p.id) {
                                            projectId = p.id
                                            sectionId = null
                                        }
                                        showProjectMenu = false
                                    }
                                )
                            }
                        }
                    }

                    if (projectSections.isNotEmpty()) {
                        Box(modifier = Modifier.weight(1f)) {
                            OutlinedButton(
                                onClick = { showSectionMenu = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    currentSection?.name ?: stringResource(R.string.task_no_section),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            DropdownMenu(
                                expanded = showSectionMenu,
                                onDismissRequest = { showSectionMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.task_no_section), style = MaterialTheme.typography.bodyMedium) },
                                    onClick = {
                                        sectionId = null
                                        showSectionMenu = false
                                    }
                                )
                                for (sec in projectSections) {
                                    DropdownMenuItem(
                                        text = { Text(sec.name, style = MaterialTheme.typography.bodyMedium) },
                                        onClick = {
                                            sectionId = sec.id
                                            showSectionMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AssistChip(
                    onClick = { showDatePicker = true },
                    leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(16.dp)) },
                    label = {
                        Text(
                            dueDateIso?.let { formatDateShort(it) }
                                ?: stringResource(R.string.task_set_date),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                )
                if (!dueDateIso.isNullOrBlank()) {
                    AssistChip(
                        onClick = { showTimePicker = true },
                        leadingIcon = { Icon(Icons.Rounded.AccessTime, null, Modifier.size(16.dp)) },
                        label = {
                            Text(
                                if (dueHasTime) formatClockTime(dueHour, dueMinute, settings.use24HourClock)
                                else stringResource(R.string.task_set_time),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    )
                    if (dueHasTime) {
                        AssistChip(
                            onClick = { dueHasTime = false },
                            leadingIcon = { Icon(Icons.Rounded.Close, null, Modifier.size(15.dp)) },
                            label = { Text(stringResource(R.string.task_due_time), style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                    AssistChip(
                        onClick = {
                            dueDateIso = null
                            dueHasTime = false
                            rrule = ""
                            reminderMinutes = null
                        },
                        leadingIcon = { Icon(Icons.Rounded.Close, null, Modifier.size(15.dp)) },
                        label = { Text(stringResource(R.string.action_clear), style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }

            if (!dueDateIso.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { showRepeatMenu = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Repeat, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(repeatLabel(rrule), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(
                            expanded = showRepeatMenu,
                            onDismissRequest = { showRepeatMenu = false }
                        ) {
                            listOf(
                                "" to stringResource(R.string.task_repeat_none),
                                "FREQ=DAILY" to stringResource(R.string.task_repeat_daily),
                                "FREQ=WEEKLY" to stringResource(R.string.task_repeat_weekly),
                                "FREQ=MONTHLY" to stringResource(R.string.task_repeat_monthly),
                                "FREQ=YEARLY" to stringResource(R.string.task_repeat_yearly)
                            ).forEach { (rule, label) ->
                                DropdownMenuItem(
                                    text = { Text(label, style = MaterialTheme.typography.bodyMedium) },
                                    onClick = {
                                        rrule = rule
                                        showRepeatMenu = false
                                    }
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { showReminderMenu = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Notifications, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(reminderLabel(reminderMinutes), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(
                            expanded = showReminderMenu,
                            onDismissRequest = { showReminderMenu = false }
                        ) {
                            listOf(
                                null to stringResource(R.string.task_reminder_none),
                                0 to stringResource(R.string.task_reminder_at_due),
                                10 to stringResource(R.string.task_reminder_10m),
                                15 to stringResource(R.string.task_reminder_15m),
                                30 to stringResource(R.string.task_reminder_30m),
                                45 to stringResource(R.string.task_reminder_45m),
                                60 to stringResource(R.string.task_reminder_1h),
                                120 to stringResource(R.string.task_reminder_2h),
                                180 to stringResource(R.string.task_reminder_3h),
                                1440 to stringResource(R.string.task_reminder_1d)
                            ).forEach { (mins, label) ->
                                DropdownMenuItem(
                                    text = { Text(label, style = MaterialTheme.typography.bodyMedium) },
                                    onClick = {
                                        reminderMinutes = mins
                                        showReminderMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(stringResource(R.string.task_priority), style = MaterialTheme.typography.labelMedium)
                listOf(
                    VtodoCodec.PRIORITY_1 to (R.string.task_priority_1 to PlanletColors.Priority1),
                    VtodoCodec.PRIORITY_2 to (R.string.task_priority_2 to PlanletColors.Priority2),
                    VtodoCodec.PRIORITY_3 to (R.string.task_priority_3 to PlanletColors.Priority3),
                    VtodoCodec.PRIORITY_4 to (R.string.task_priority_4 to PlanletColors.Priority4)
                ).forEach { (prioValue, pair) ->
                    FilterChip(
                        selected = priority == prioValue,
                        onClick = { priority = prioValue },
                        leadingIcon = {
                            Icon(Icons.Rounded.Flag, null, tint = pair.second, modifier = Modifier.size(15.dp))
                        },
                        label = { Text(stringResource(pair.first), style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }

            OutlinedTextField(
                value = labelsText,
                onValueChange = { labelsText = it },
                label = { Text(stringResource(R.string.task_labels)) },
                placeholder = { Text(stringResource(R.string.task_labels_hint)) },
                singleLine = true,
                keyboardOptions = kbOptions,
                modifier = Modifier.fillMaxWidth()
            )
            if (knownLabels.isNotEmpty()) {
                val activeLabels = labelsText.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    knownLabels.take(12).forEach { lbl ->
                        val selected = lbl in activeLabels
                        FilterChip(
                            selected = selected,
                            onClick = {
                                val next = activeLabels.toMutableSet()
                                if (selected) next.remove(lbl) else next.add(lbl)
                                labelsText = next.joinToString(", ")
                            },
                            label = { Text(lbl, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PushPin, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.task_pin), style = MaterialTheme.typography.bodyMedium)
                }
                Switch(checked = pinned, onCheckedChange = { pinned = it })
            }

            if (existingTask != null) {
                HorizontalDivider()
                Text(stringResource(R.string.task_subtasks), style = MaterialTheme.typography.titleSmall)
                for (sub in subtasks) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = sub.checked,
                            onCheckedChange = { onToggleSubtask(sub.id, it) }
                        )
                        Text(
                            text = sub.title,
                            modifier = Modifier.weight(1f),
                            textDecoration = if (sub.checked && settings.strikeCompletedTasks) TextDecoration.LineThrough else null,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        IconButton(onClick = { onDeleteSubtask(sub.id) }) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newSubtaskTitle,
                        onValueChange = { newSubtaskTitle = it },
                        placeholder = { Text(stringResource(R.string.task_subtask_hint)) },
                        singleLine = true,
                        keyboardOptions = kbOptions,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            if (newSubtaskTitle.isNotBlank()) {
                                onAddSubtask(existingTask, newSubtaskTitle)
                                newSubtaskTitle = ""
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.task_subtask_hint))
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel), style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = title.isNotBlank(),
                    onClick = {
                        val parsedDate = dueDateIso?.let { iso -> runCatching { LocalDate.parse(iso) }.getOrNull() }
                        val validDueDateIso = parsedDate?.toString()
                        val computedEpochMs = parsedDate?.let { localDate ->
                            if (dueHasTime) {
                                localDate.atTime(LocalTime.of(dueHour, dueMinute))
                                    .atZone(zone).toInstant().toEpochMilli()
                            } else {
                                localDate.atStartOfDay(zone).toInstant().toEpochMilli()
                            }
                        }
                        val cleanLabels = labelsText.split(',')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .distinct()
                            .joinToString(",")
                        val base = existingTask ?: TaskEntity(
                            id = UUID.randomUUID().toString(),
                            projectId = projectId,
                            title = title.trim()
                        )
                        val updated = base.copy(
                            projectId = projectId,
                            sectionId = sectionId,
                            title = title.trim(),
                            description = notes.trim(),
                            dueDateIso = validDueDateIso,
                            dueEpochMs = computedEpochMs,
                            dueHasTime = dueHasTime && validDueDateIso != null,
                            priority = priority,
                            labelsCsv = cleanLabels,
                            pinned = pinned,
                            rrule = if (validDueDateIso != null) rrule else "",
                            reminderMinutesBefore = if (validDueDateIso != null) reminderMinutes else null
                        )
                        onSave(updated, existingTask?.projectId)
                        onDismiss()
                    }
                ) {
                    Text(stringResource(R.string.action_save), style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showDatePicker) {
        val initialMillis = dueDateIso?.let {
            runCatching { LocalDate.parse(it).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val millis = datePickerState.selectedDateMillis
                    if (millis != null) {
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        if (dueDateIso == null && reminderMinutes == null) {
                            reminderMinutes = settings.defaultReminderMinutes
                        }
                        dueDateIso = picked.toString()
                    }
                    showDatePicker = false
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val timeState = rememberTimePickerState(
            initialHour = dueHour,
            initialMinute = dueMinute,
            is24Hour = settings.use24HourClock
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    dueHour = timeState.hour
                    dueMinute = timeState.minute
                    dueHasTime = true
                    showTimePicker = false
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            text = { TimePicker(state = timeState) }
        )
    }

    if (showDeleteConfirm && existingTask != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.action_delete), style = MaterialTheme.typography.titleMedium) },
            text = { Text(stringResource(R.string.task_delete_confirm), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDelete(existingTask.id)
                    onDismiss()
                }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun repeatLabel(rrule: String): String = when (rrule.trim().uppercase()) {
    "" -> stringResource(R.string.task_repeat_none)
    "FREQ=DAILY" -> stringResource(R.string.task_repeat_daily)
    "FREQ=WEEKLY" -> stringResource(R.string.task_repeat_weekly)
    "FREQ=MONTHLY" -> stringResource(R.string.task_repeat_monthly)
    "FREQ=YEARLY" -> stringResource(R.string.task_repeat_yearly)
    else -> stringResource(R.string.task_repeat_custom, rrule)
}

@Composable
fun reminderLabel(minutes: Int?): String = when (minutes) {
    null -> stringResource(R.string.task_reminder_none)
    0 -> stringResource(R.string.task_reminder_at_due)
    10 -> stringResource(R.string.task_reminder_10m)
    15 -> stringResource(R.string.task_reminder_15m)
    30 -> stringResource(R.string.task_reminder_30m)
    45 -> stringResource(R.string.task_reminder_45m)
    60 -> stringResource(R.string.task_reminder_1h)
    120 -> stringResource(R.string.task_reminder_2h)
    180 -> stringResource(R.string.task_reminder_3h)
    1440 -> stringResource(R.string.task_reminder_1d)
    else -> stringResource(R.string.task_reminder_minutes_before, minutes)
}

fun formatClockTime(hour: Int, minute: Int, use24h: Boolean): String {
    if (use24h) return String.format(Locale.US, "%02d:%02d", hour, minute)
    val amPm = if (hour < 12) "AM" else "PM"
    val h12 = when {
        hour == 0 -> 12
        hour > 12 -> hour - 12
        else -> hour
    }
    return String.format(Locale.US, "%d:%02d %s", h12, minute, amPm)
}

@Composable
fun formatDateShort(iso: String): String {
    val date = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return iso
    val today = LocalDate.now()
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    return when (date) {
        today -> stringResource(R.string.date_today)
        today.plusDays(1) -> stringResource(R.string.date_tomorrow)
        today.minusDays(1) -> stringResource(R.string.date_yesterday)
        else -> {
            val pattern = if (date.year == today.year) "d MMM" else "d MMM yyyy"
            date.format(DateTimeFormatter.ofPattern(pattern, locale))
        }
    }
}
