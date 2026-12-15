package io.github.skyarse.planlet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.skyarse.planlet.R
import io.github.skyarse.planlet.caldav.VtodoCodec
import io.github.skyarse.planlet.data.AccountEntity
import io.github.skyarse.planlet.data.AppLanguage
import io.github.skyarse.planlet.data.HomeView
import io.github.skyarse.planlet.data.ProjectEntity
import io.github.skyarse.planlet.data.ThemeMode
import io.github.skyarse.planlet.data.UserSettings
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    accounts: List<AccountEntity>,
    projects: List<ProjectEntity>,
    viewModel: PlanletViewModel,
    onBack: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onConnectAccountClick: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    var datedProjectMenu by remember { mutableStateOf(false) }
    var widgetSourceMenu by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                    }
                },
                title = { Text(stringResource(R.string.nav_settings), style = MaterialTheme.typography.titleLarge) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ===== APPEARANCE =====
            SettingsSectionCard(title = stringResource(R.string.settings_sec_appearance)) {
                Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        ThemeMode.SYSTEM to R.string.settings_theme_system,
                        ThemeMode.LIGHT to R.string.settings_theme_light,
                        ThemeMode.DARK to R.string.settings_theme_dark
                    ).forEach { (mode, resId) ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = { Text(stringResource(resId), style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }

                SettingsSwitchRow(
                    title = stringResource(R.string.settings_system_accent),
                    checked = settings.useSystemAccent,
                    onCheckedChange = { viewModel.setUseSystemAccent(it) }
                )

                Text(stringResource(R.string.settings_font_scale), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.85f to "85%", 1.0f to "100%", 1.15f to "115%", 1.3f to "130%").forEach { (scale, label) ->
                        FilterChip(
                            selected = abs(settings.fontScale - scale) < 0.03f,
                            onClick = { viewModel.setFontScale(scale) },
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.settings_font_preview),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }

                Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        AppLanguage.SYSTEM to R.string.settings_language_system,
                        AppLanguage.RUSSIAN to R.string.settings_language_ru,
                        AppLanguage.ENGLISH to R.string.settings_language_en
                    ).forEach { (lang, resId) ->
                        FilterChip(
                            selected = settings.language == lang,
                            onClick = { viewModel.setLanguage(lang) },
                            label = { Text(stringResource(resId), style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }

                HorizontalDivider()
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_slim_mode),
                    checked = settings.slimMode,
                    onCheckedChange = { viewModel.setSlimMode(it) }
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_desc_preview),
                    checked = settings.showDescriptionPreview,
                    onCheckedChange = { viewModel.setShowDescriptionPreview(it) }
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_strike_completed),
                    checked = settings.strikeCompletedTasks,
                    onCheckedChange = { viewModel.setStrikeCompletedTasks(it) }
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_show_counts),
                    checked = settings.showTaskCounts,
                    onCheckedChange = { viewModel.setShowTaskCounts(it) }
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_overdue_dot),
                    checked = settings.showOverdueIndicator,
                    onCheckedChange = { viewModel.setShowOverdueIndicator(it) }
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_filters_list),
                    checked = settings.filtersListView,
                    onCheckedChange = { viewModel.setFiltersListView(it) }
                )
            }

            // ===== TASKS & BEHAVIOR =====
            SettingsSectionCard(title = stringResource(R.string.settings_sec_behavior)) {
                Text(stringResource(R.string.settings_home_view), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        HomeView.TODAY to R.string.nav_today,
                        HomeView.INBOX to R.string.nav_inbox,
                        HomeView.UPCOMING to R.string.nav_upcoming,
                        HomeView.ALL_TASKS to R.string.nav_all_tasks
                    ).forEach { (hv, resId) ->
                        FilterChip(
                            selected = settings.homeView == hv,
                            onClick = { viewModel.setHomeView(hv) },
                            label = { Text(stringResource(resId), style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }

                Text(stringResource(R.string.settings_dated_project), style = MaterialTheme.typography.labelLarge)
                val selectedDatedProj = projects.firstOrNull { it.id == settings.datedPagesProjectId }
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { datedProjectMenu = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val label = selectedDatedProj?.let {
                            if (it.emoji.isNotBlank()) "${it.emoji} ${it.name}" else it.name
                        } ?: stringResource(R.string.settings_dated_project_auto)
                        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = datedProjectMenu, onDismissRequest = { datedProjectMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.settings_dated_project_auto), style = MaterialTheme.typography.bodyMedium) },
                            onClick = {
                                viewModel.setDatedPagesProjectId("")
                                datedProjectMenu = false
                            }
                        )
                        projects.forEach { proj ->
                            val lbl = if (proj.emoji.isNotBlank()) "${proj.emoji} ${proj.name}" else proj.name
                            DropdownMenuItem(
                                text = { Text(lbl, style = MaterialTheme.typography.bodyMedium) },
                                onClick = {
                                    viewModel.setDatedPagesProjectId(proj.id)
                                    datedProjectMenu = false
                                }
                            )
                        }
                    }
                }

                Text(stringResource(R.string.settings_default_priority), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        VtodoCodec.PRIORITY_1 to R.string.task_priority_1,
                        VtodoCodec.PRIORITY_2 to R.string.task_priority_2,
                        VtodoCodec.PRIORITY_3 to R.string.task_priority_3,
                        VtodoCodec.PRIORITY_4 to R.string.task_priority_4
                    ).forEach { (prio, resId) ->
                        FilterChip(
                            selected = settings.defaultPriority == prio,
                            onClick = { viewModel.setDefaultPriority(prio) },
                            label = { Text(stringResource(resId), style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }

                Text(stringResource(R.string.settings_new_tasks_pos), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = settings.newTasksAtTop,
                        onClick = { viewModel.setNewTasksAtTop(true) },
                        label = { Text(stringResource(R.string.settings_pos_top), style = MaterialTheme.typography.labelMedium) }
                    )
                    FilterChip(
                        selected = !settings.newTasksAtTop,
                        onClick = { viewModel.setNewTasksAtTop(false) },
                        label = { Text(stringResource(R.string.settings_pos_bottom), style = MaterialTheme.typography.labelMedium) }
                    )
                }

                Text(stringResource(R.string.settings_projects_sort), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = !settings.projectsSortAlpha,
                        onClick = { viewModel.setProjectsSortAlpha(false) },
                        label = { Text(stringResource(R.string.settings_projects_sort_server), style = MaterialTheme.typography.labelMedium) }
                    )
                    FilterChip(
                        selected = settings.projectsSortAlpha,
                        onClick = { viewModel.setProjectsSortAlpha(true) },
                        label = { Text(stringResource(R.string.settings_projects_sort_alpha), style = MaterialTheme.typography.labelMedium) }
                    )
                }

                HorizontalDivider()
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_smart_dates),
                    checked = settings.smartDateRecognition,
                    onCheckedChange = { viewModel.setSmartDateRecognition(it) }
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_markdown),
                    checked = settings.enableMarkdown,
                    onCheckedChange = { viewModel.setEnableMarkdown(it) }
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_autocorrect),
                    checked = settings.keyboardAutoCorrect,
                    onCheckedChange = { viewModel.setKeyboardAutoCorrect(it) }
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_haptics),
                    checked = settings.hapticFeedbackEnabled,
                    onCheckedChange = { viewModel.setHapticFeedbackEnabled(it) }
                )
            }

            // ===== NOTIFICATIONS, WIDGET & SYNC =====
            SettingsSectionCard(title = stringResource(R.string.settings_sec_notifications)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_notifications),
                    checked = settings.notificationsEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled) onRequestNotificationPermission()
                        viewModel.setNotificationsEnabled(enabled)
                    }
                )

                Text(stringResource(R.string.settings_default_reminder), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        null to R.string.task_reminder_none,
                        0 to R.string.task_reminder_at_due,
                        15 to R.string.task_reminder_15m,
                        60 to R.string.task_reminder_1h,
                        1440 to R.string.task_reminder_1d
                    ).forEach { (mins, resId) ->
                        FilterChip(
                            selected = settings.defaultReminderMinutes == mins,
                            onClick = { viewModel.setDefaultReminderMinutes(mins) },
                            label = { Text(stringResource(resId), style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }

                SettingsSwitchRow(
                    title = stringResource(R.string.settings_morning_reminder),
                    checked = settings.morningReminderForDateOnly,
                    onCheckedChange = { viewModel.setMorningReminderForDateOnly(it) }
                )

                HorizontalDivider()
                Text(stringResource(R.string.settings_widget_source), style = MaterialTheme.typography.labelLarge)
                val widgetLabel = when (settings.widgetFilter) {
                    UserSettings.WIDGET_FILTER_TODAY -> stringResource(R.string.nav_today)
                    UserSettings.WIDGET_FILTER_ALL -> stringResource(R.string.nav_all_tasks)
                    else -> projects.firstOrNull { it.id == settings.widgetFilter }?.let {
                        if (it.emoji.isNotBlank()) "${it.emoji} ${it.name}" else it.name
                    } ?: stringResource(R.string.nav_today)
                }
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { widgetSourceMenu = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(widgetLabel, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = widgetSourceMenu, onDismissRequest = { widgetSourceMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.nav_today), style = MaterialTheme.typography.bodyMedium) },
                            onClick = {
                                viewModel.setWidgetFilter(UserSettings.WIDGET_FILTER_TODAY)
                                widgetSourceMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.nav_all_tasks), style = MaterialTheme.typography.bodyMedium) },
                            onClick = {
                                viewModel.setWidgetFilter(UserSettings.WIDGET_FILTER_ALL)
                                widgetSourceMenu = false
                            }
                        )
                        projects.forEach { proj ->
                            val lbl = if (proj.emoji.isNotBlank()) "${proj.emoji} ${proj.name}" else proj.name
                            DropdownMenuItem(
                                text = { Text(lbl, style = MaterialTheme.typography.bodyMedium) },
                                onClick = {
                                    viewModel.setWidgetFilter(proj.id)
                                    widgetSourceMenu = false
                                }
                            )
                        }
                    }
                }

                HorizontalDivider()
                Text(stringResource(R.string.settings_sync_interval), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 15, 30, 60).forEach { mins ->
                        FilterChip(
                            selected = settings.syncIntervalMinutes == mins,
                            onClick = { viewModel.setSyncInterval(mins) },
                            label = {
                                Text(
                                    text = if (mins == 0) stringResource(R.string.settings_sync_off)
                                    else stringResource(R.string.settings_sync_minutes, mins),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        )
                    }
                }
            }

            // ===== BACKUP & ACCOUNTS =====
            SettingsSectionCard(title = stringResource(R.string.settings_sec_data)) {
                Text(stringResource(R.string.settings_backup), style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onExportBackup, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_backup_export), style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(onClick = onImportBackup, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_backup_import), style = MaterialTheme.typography.labelLarge)
                    }
                }

                HorizontalDivider()
                Text(stringResource(R.string.settings_accounts), style = MaterialTheme.typography.labelLarge)
                if (accounts.isEmpty()) {
                    Text(
                        stringResource(R.string.settings_no_accounts),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val timeFmt = remember { DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault()) }
                    for (acc in accounts) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(acc.displayName, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    acc.serverUrl,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val syncText = if (acc.lastSyncEpochMs > 0) {
                                    stringResource(R.string.settings_last_sync, timeFmt.format(Instant.ofEpochMilli(acc.lastSyncEpochMs)))
                                } else {
                                    stringResource(R.string.settings_never_synced)
                                }
                                Text(
                                    syncText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (acc.lastError.isNotBlank()) {
                                    Text(
                                        acc.lastError,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            IconButton(onClick = { viewModel.disconnectAccount(acc.id) }) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = stringResource(R.string.action_disconnect),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                OutlinedButton(onClick = onConnectAccountClick, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.nav_connect_caldav), style = MaterialTheme.typography.labelLarge)
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
