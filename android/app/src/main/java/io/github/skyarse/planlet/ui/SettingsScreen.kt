package io.github.skyarse.planlet.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.skyarse.planlet.R
import io.github.skyarse.planlet.caldav.VtodoCodec
import io.github.skyarse.planlet.data.AccountEntity
import io.github.skyarse.planlet.data.AppLanguage
import io.github.skyarse.planlet.data.HomeViewKeys
import io.github.skyarse.planlet.data.LocalIds
import io.github.skyarse.planlet.data.ProjectEntity
import io.github.skyarse.planlet.data.SidebarFilterKeys
import io.github.skyarse.planlet.data.ThemeMode
import io.github.skyarse.planlet.data.UserSettings
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private enum class SettingsPage {
    ROOT,
    ACCOUNTS,
    HOME_VIEW,
    GENERAL,
    TASKS,
    SIDEBAR,
    APPEARANCE,
    BACKUPS
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    accounts: List<AccountEntity>,
    projects: List<ProjectEntity>,
    viewModel: PlanletViewModel,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onConnectAccountClick: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onDataCleared: () -> Unit = {}
) {
    var currentPage by rememberSaveable { mutableStateOf(SettingsPage.ROOT) }
    var showClearDataConfirm by remember { mutableStateOf(false) }

    BackHandler(enabled = currentPage != SettingsPage.ROOT) {
        currentPage = SettingsPage.ROOT
    }

    val topBarTitle = when (currentPage) {
        SettingsPage.ROOT -> stringResource(R.string.nav_settings)
        SettingsPage.ACCOUNTS -> stringResource(R.string.settings_cat_accounts)
        SettingsPage.HOME_VIEW -> stringResource(R.string.settings_cat_home)
        SettingsPage.GENERAL -> stringResource(R.string.settings_cat_general)
        SettingsPage.TASKS -> stringResource(R.string.settings_cat_tasks)
        SettingsPage.SIDEBAR -> stringResource(R.string.settings_cat_sidebar)
        SettingsPage.APPEARANCE -> stringResource(R.string.settings_cat_appearance)
        SettingsPage.BACKUPS -> stringResource(R.string.settings_cat_backups)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = {
                        if (currentPage == SettingsPage.ROOT) onBack() else currentPage = SettingsPage.ROOT
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                    }
                },
                title = { Text(topBarTitle, style = MaterialTheme.typography.titleLarge) }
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
            when (currentPage) {
                SettingsPage.ROOT -> SettingsRootHub(
                    settings = settings,
                    accounts = accounts,
                    projects = projects,
                    onNavigate = { currentPage = it },
                    onRequestClearData = { showClearDataConfirm = true }
                )
                SettingsPage.ACCOUNTS -> SettingsAccountsPage(
                    settings = settings,
                    accounts = accounts,
                    viewModel = viewModel,
                    onConnectAccountClick = onConnectAccountClick
                )
                SettingsPage.HOME_VIEW -> SettingsHomeViewPage(
                    settings = settings,
                    projects = projects,
                    viewModel = viewModel
                )
                SettingsPage.GENERAL -> SettingsGeneralPage(
                    settings = settings,
                    viewModel = viewModel
                )
                SettingsPage.TASKS -> SettingsTasksPage(
                    settings = settings,
                    projects = projects,
                    viewModel = viewModel,
                    onRequestNotificationPermission = onRequestNotificationPermission
                )
                SettingsPage.SIDEBAR -> SettingsSidebarPage(
                    settings = settings,
                    viewModel = viewModel
                )
                SettingsPage.APPEARANCE -> SettingsAppearancePage(
                    settings = settings,
                    viewModel = viewModel
                )
                SettingsPage.BACKUPS -> SettingsBackupsPage(
                    settings = settings,
                    projects = projects,
                    viewModel = viewModel,
                    onExportBackup = onExportBackup,
                    onImportBackup = onImportBackup
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showClearDataConfirm) {
        AlertDialog(
            onDismissRequest = { showClearDataConfirm = false },
            title = {
                Text(
                    stringResource(R.string.settings_delete_all_confirm_title),
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Text(
                    stringResource(R.string.settings_delete_all_confirm_body),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearDataConfirm = false
                    viewModel.clearAllData()
                    onDataCleared()
                }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDataConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun SettingsRootHub(
    settings: UserSettings,
    accounts: List<AccountEntity>,
    projects: List<ProjectEntity>,
    onNavigate: (SettingsPage) -> Unit,
    onRequestClearData: () -> Unit
) {
    val accountsSub = if (accounts.isNotEmpty()) {
        accounts.joinToString(", ") { it.displayName }
    } else {
        stringResource(R.string.settings_cat_accounts_sub)
    }
    val homeSub = homeViewLabel(settings.homeViewKey, projects)
    val themeSub = when (settings.themeMode) {
        ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
        ThemeMode.LIGHT -> stringResource(R.string.settings_theme_light)
        ThemeMode.DARK -> stringResource(R.string.settings_theme_dark)
        ThemeMode.DARK_BLUE -> stringResource(R.string.settings_theme_dark_blue)
    }

    SettingsMenuGroup {
        SettingsCategoryRow(
            icon = Icons.Rounded.CloudDone,
            title = stringResource(R.string.settings_cat_accounts),
            subtitle = accountsSub,
            onClick = { onNavigate(SettingsPage.ACCOUNTS) }
        )
    }

    SettingsMenuGroup {
        SettingsCategoryRow(
            icon = Icons.Rounded.Home,
            title = stringResource(R.string.settings_cat_home),
            subtitle = homeSub,
            onClick = { onNavigate(SettingsPage.HOME_VIEW) }
        )
        SettingsGroupDivider()
        SettingsCategoryRow(
            icon = Icons.Rounded.Settings,
            title = stringResource(R.string.settings_cat_general),
            subtitle = stringResource(R.string.settings_cat_general_sub),
            onClick = { onNavigate(SettingsPage.GENERAL) }
        )
        SettingsGroupDivider()
        SettingsCategoryRow(
            icon = Icons.Rounded.CheckCircle,
            title = stringResource(R.string.settings_cat_tasks),
            subtitle = stringResource(R.string.settings_cat_tasks_sub),
            onClick = { onNavigate(SettingsPage.TASKS) }
        )
        SettingsGroupDivider()
        SettingsCategoryRow(
            icon = Icons.Rounded.Menu,
            title = stringResource(R.string.settings_cat_sidebar),
            subtitle = stringResource(R.string.settings_cat_sidebar_sub),
            onClick = { onNavigate(SettingsPage.SIDEBAR) }
        )
        SettingsGroupDivider()
        SettingsCategoryRow(
            icon = Icons.Rounded.Palette,
            title = stringResource(R.string.settings_cat_appearance),
            subtitle = themeSub,
            onClick = { onNavigate(SettingsPage.APPEARANCE) }
        )
        SettingsGroupDivider()
        SettingsCategoryRow(
            icon = Icons.Rounded.Download,
            title = stringResource(R.string.settings_cat_backups),
            subtitle = stringResource(R.string.settings_cat_backups_sub),
            onClick = { onNavigate(SettingsPage.BACKUPS) }
        )
    }

    Text(
        text = stringResource(R.string.settings_cat_privacy),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
    )
    SettingsMenuGroup {
        SettingsCategoryRow(
            icon = Icons.Rounded.Delete,
            title = stringResource(R.string.settings_delete_all_data),
            subtitle = stringResource(R.string.settings_delete_all_data_sub),
            tint = MaterialTheme.colorScheme.error,
            onClick = onRequestClearData
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsAccountsPage(
    settings: UserSettings,
    accounts: List<AccountEntity>,
    viewModel: PlanletViewModel,
    onConnectAccountClick: () -> Unit
) {
    SettingsSectionCard(title = stringResource(R.string.settings_accounts)) {
        if (accounts.isEmpty()) {
            Text(
                stringResource(R.string.settings_no_accounts),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val timeFmt = remember(settings.use24HourClock) {
                DateTimeFormatter.ofPattern(if (settings.use24HourClock) "dd.MM HH:mm" else "dd.MM h:mm a")
                    .withZone(ZoneId.systemDefault())
            }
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

    SettingsSectionCard(title = stringResource(R.string.settings_sec_sync)) {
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
}

@Composable
private fun SettingsHomeViewPage(
    settings: UserSettings,
    projects: List<ProjectEntity>,
    viewModel: PlanletViewModel
) {
    SettingsSectionCard(title = stringResource(R.string.settings_home_filters)) {
        val filterRows = listOf(
            Triple(HomeViewKeys.INBOX, R.string.nav_inbox, Icons.Rounded.Inbox to PlanletColors.InboxAccent),
            Triple(HomeViewKeys.TODAY, R.string.nav_today, Icons.Rounded.Star to PlanletColors.TodayAccent),
            Triple(HomeViewKeys.UPCOMING, R.string.nav_upcoming, Icons.Rounded.CalendarMonth to PlanletColors.UpcomingAccent),
            Triple(HomeViewKeys.LABELS, R.string.nav_labels, Icons.Rounded.Label to PlanletColors.LabelsAccent),
            Triple(HomeViewKeys.COMPLETED, R.string.nav_completed, Icons.Rounded.CheckCircle to PlanletColors.CompletedAccent),
            Triple(HomeViewKeys.ALL_TASKS, R.string.nav_all_tasks, Icons.Rounded.TaskAlt to PlanletColors.AllTasksAccent)
        )
        filterRows.forEach { (key, resId, iconPair) ->
            val selected = settings.homeViewKey == key
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { viewModel.setHomeViewKey(key) }
                    .padding(vertical = 4.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(iconPair.first, null, tint = iconPair.second, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(resId), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                RadioButton(selected = selected, onClick = { viewModel.setHomeViewKey(key) })
            }
        }
    }

    val customProjects = projects.filter { it.id != LocalIds.INBOX_PROJECT_ID }
    if (customProjects.isNotEmpty()) {
        SettingsSectionCard(title = stringResource(R.string.settings_home_projects)) {
            customProjects.forEach { proj ->
                val key = HomeViewKeys.forProject(proj.id)
                val selected = settings.homeViewKey == key
                val dotColor = parseColorHexOrNull(proj.colorHex) ?: MaterialTheme.colorScheme.primary
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { viewModel.setHomeViewKey(key) }
                        .padding(vertical = 4.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.width(22.dp), contentAlignment = Alignment.Center) {
                        if (proj.emoji.isNotBlank()) {
                            Text(proj.emoji, style = MaterialTheme.typography.titleMedium)
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        proj.name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    RadioButton(selected = selected, onClick = { viewModel.setHomeViewKey(key) })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsGeneralPage(
    settings: UserSettings,
    viewModel: PlanletViewModel
) {
    var startWeekMenu by remember { mutableStateOf(false) }

    SettingsSectionCard(title = stringResource(R.string.settings_language)) {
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
    }

    SettingsSectionCard(title = stringResource(R.string.settings_sec_projects)) {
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
        if (settings.projectsSortAlpha) {
            Text(stringResource(R.string.settings_projects_order), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = settings.projectsSortAscending,
                    onClick = { viewModel.setProjectsSortAscending(true) },
                    label = { Text(stringResource(R.string.settings_order_asc), style = MaterialTheme.typography.labelMedium) }
                )
                FilterChip(
                    selected = !settings.projectsSortAscending,
                    onClick = { viewModel.setProjectsSortAscending(false) },
                    label = { Text(stringResource(R.string.settings_order_desc), style = MaterialTheme.typography.labelMedium) }
                )
            }
        }
    }

    SettingsSectionCard(title = stringResource(R.string.settings_sec_datetime)) {
        Text(stringResource(R.string.settings_clock_format), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = settings.use24HourClock,
                onClick = { viewModel.setUse24HourClock(true) },
                label = { Text(stringResource(R.string.settings_clock_24h), style = MaterialTheme.typography.labelMedium) }
            )
            FilterChip(
                selected = !settings.use24HourClock,
                onClick = { viewModel.setUse24HourClock(false) },
                label = { Text(stringResource(R.string.settings_clock_12h), style = MaterialTheme.typography.labelMedium) }
            )
        }

        Text(stringResource(R.string.settings_start_week), style = MaterialTheme.typography.labelLarge)
        val weekdays = listOf(
            1 to R.string.weekday_mon,
            2 to R.string.weekday_tue,
            3 to R.string.weekday_wed,
            4 to R.string.weekday_thu,
            5 to R.string.weekday_fri,
            6 to R.string.weekday_sat,
            7 to R.string.weekday_sun
        )
        val selectedDayRes = weekdays.firstOrNull { it.first == settings.startOfWeek }?.second ?: R.string.weekday_mon
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { startWeekMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(selectedDayRes), style = MaterialTheme.typography.labelLarge)
            }
            DropdownMenu(expanded = startWeekMenu, onDismissRequest = { startWeekMenu = false }) {
                weekdays.forEach { (isoDay, resId) ->
                    DropdownMenuItem(
                        text = { Text(stringResource(resId), style = MaterialTheme.typography.bodyMedium) },
                        onClick = {
                            viewModel.setStartOfWeek(isoDay)
                            startWeekMenu = false
                        }
                    )
                }
            }
        }

        HorizontalDivider()
        SettingsSwitchRow(
            title = stringResource(R.string.settings_smart_dates),
            checked = settings.smartDateRecognition,
            onCheckedChange = { viewModel.setSmartDateRecognition(it) }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsTasksPage(
    settings: UserSettings,
    projects: List<ProjectEntity>,
    viewModel: PlanletViewModel,
    onRequestNotificationPermission: () -> Unit
) {
    var datedProjectMenu by remember { mutableStateOf(false) }
    var reminderMenu by remember { mutableStateOf(false) }

    SettingsSectionCard(title = stringResource(R.string.settings_cat_general)) {
        Text(stringResource(R.string.settings_complete_behavior), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = !settings.completeWithUndo,
                onClick = { viewModel.setCompleteWithUndo(false) },
                label = { Text(stringResource(R.string.settings_complete_instant), style = MaterialTheme.typography.labelMedium) }
            )
            FilterChip(
                selected = settings.completeWithUndo,
                onClick = { viewModel.setCompleteWithUndo(true) },
                label = { Text(stringResource(R.string.settings_complete_undo), style = MaterialTheme.typography.labelMedium) }
            )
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

        Text(stringResource(R.string.settings_dated_project), style = MaterialTheme.typography.labelLarge)
        val selectedDatedProj = projects.firstOrNull { it.id == settings.datedPagesProjectId }
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { datedProjectMenu = true }, modifier = Modifier.fillMaxWidth()) {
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

        HorizontalDivider()
        SettingsSwitchRow(
            title = stringResource(R.string.settings_strike_completed),
            checked = settings.strikeCompletedTasks,
            onCheckedChange = { viewModel.setStrikeCompletedTasks(it) }
        )
        SettingsSwitchRow(
            title = stringResource(R.string.settings_always_show_completed_subtasks),
            checked = settings.alwaysShowCompletedSubtasks,
            onCheckedChange = { viewModel.setAlwaysShowCompletedSubtasks(it) }
        )
        SettingsSwitchRow(
            title = stringResource(R.string.settings_task_complete_tone),
            checked = settings.taskCompleteTone,
            onCheckedChange = { viewModel.setTaskCompleteTone(it) }
        )
        SettingsSwitchRow(
            title = stringResource(R.string.settings_haptics),
            checked = settings.hapticFeedbackEnabled,
            onCheckedChange = { viewModel.setHapticFeedbackEnabled(it) }
        )
    }

    SettingsSectionCard(title = stringResource(R.string.settings_sec_editing)) {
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
    }

    SettingsSectionCard(title = stringResource(R.string.settings_sec_reminders)) {
        SettingsSwitchRow(
            title = stringResource(R.string.settings_notifications),
            checked = settings.notificationsEnabled,
            onCheckedChange = { enabled ->
                if (enabled) onRequestNotificationPermission()
                viewModel.setNotificationsEnabled(enabled)
            }
        )

        Text(stringResource(R.string.settings_default_reminder), style = MaterialTheme.typography.labelLarge)
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { reminderMenu = true },
                enabled = settings.notificationsEnabled,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(reminderLabel(settings.defaultReminderMinutes), style = MaterialTheme.typography.labelLarge)
            }
            DropdownMenu(expanded = reminderMenu, onDismissRequest = { reminderMenu = false }) {
                listOf(null, 0, 10, 15, 30, 45, 60, 120, 180, 1440).forEach { mins ->
                    DropdownMenuItem(
                        text = { Text(reminderLabel(mins), style = MaterialTheme.typography.bodyMedium) },
                        onClick = {
                            viewModel.setDefaultReminderMinutes(mins)
                            reminderMenu = false
                        }
                    )
                }
            }
        }

        SettingsSwitchRow(
            title = stringResource(R.string.settings_morning_reminder),
            checked = settings.morningReminderForDateOnly,
            onCheckedChange = { viewModel.setMorningReminderForDateOnly(it) }
        )
    }
}

@Composable
private fun SettingsSidebarPage(
    settings: UserSettings,
    viewModel: PlanletViewModel
) {
    SettingsSectionCard(title = stringResource(R.string.settings_cat_sidebar)) {
        SettingsSwitchRow(
            title = stringResource(R.string.settings_show_counts),
            checked = settings.showTaskCounts,
            onCheckedChange = { viewModel.setShowTaskCounts(it) }
        )
        SettingsSwitchRow(
            title = stringResource(R.string.settings_filters_list),
            checked = settings.filtersListView,
            onCheckedChange = { viewModel.setFiltersListView(it) }
        )
        SettingsSwitchRow(
            title = stringResource(R.string.settings_overdue_dot),
            checked = settings.showOverdueIndicator,
            onCheckedChange = { viewModel.setShowOverdueIndicator(it) }
        )
    }

    SettingsSectionCard(title = stringResource(R.string.settings_show_in_sidebar)) {
        val activeList = settings.visibleFilters
        val hiddenList = SidebarFilterKeys.DEFAULT_ORDER.filter { it !in activeList }
        val orderedAll = activeList + hiddenList

        orderedAll.forEach { key ->
            val enabled = key in activeList
            val activeIdx = activeList.indexOf(key)
            val (titleRes, icon, tint) = when (key) {
                SidebarFilterKeys.INBOX -> Triple(R.string.nav_inbox, Icons.Rounded.Inbox, PlanletColors.InboxAccent)
                SidebarFilterKeys.TODAY -> Triple(R.string.nav_today, Icons.Rounded.Star, PlanletColors.TodayAccent)
                SidebarFilterKeys.UPCOMING -> Triple(R.string.nav_upcoming, Icons.Rounded.CalendarMonth, PlanletColors.UpcomingAccent)
                SidebarFilterKeys.LABELS -> Triple(R.string.nav_labels, Icons.Rounded.Label, PlanletColors.LabelsAccent)
                SidebarFilterKeys.COMPLETED -> Triple(R.string.nav_completed, Icons.Rounded.CheckCircle, PlanletColors.CompletedAccent)
                else -> Triple(R.string.nav_all_tasks, Icons.Rounded.TaskAlt, PlanletColors.AllTasksAccent)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(titleRes),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                if (enabled) {
                    IconButton(
                        onClick = {
                            if (activeIdx > 0) {
                                val next = activeList.toMutableList()
                                val item = next.removeAt(activeIdx)
                                next.add(activeIdx - 1, item)
                                viewModel.setVisibleFilters(next)
                            }
                        },
                        enabled = activeIdx > 0,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(Icons.Rounded.ArrowUpward, null, modifier = Modifier.size(16.dp))
                    }
                    IconButton(
                        onClick = {
                            if (activeIdx in 0 until activeList.lastIndex) {
                                val next = activeList.toMutableList()
                                val item = next.removeAt(activeIdx)
                                next.add(activeIdx + 1, item)
                                viewModel.setVisibleFilters(next)
                            }
                        },
                        enabled = activeIdx < activeList.lastIndex,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(Icons.Rounded.ArrowDownward, null, modifier = Modifier.size(16.dp))
                    }
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { checked ->
                        val next = if (checked) activeList + key else activeList - key
                        viewModel.setVisibleFilters(next)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsAppearancePage(
    settings: UserSettings,
    viewModel: PlanletViewModel
) {
    SettingsSectionCard(title = stringResource(R.string.settings_theme)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                ThemeMode.SYSTEM to R.string.settings_theme_system,
                ThemeMode.LIGHT to R.string.settings_theme_light,
                ThemeMode.DARK to R.string.settings_theme_dark,
                ThemeMode.DARK_BLUE to R.string.settings_theme_dark_blue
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
    }

    SettingsSectionCard(title = stringResource(R.string.settings_font_scale)) {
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
    }

    SettingsSectionCard(title = stringResource(R.string.settings_sec_task_list)) {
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
    }
}

@Composable
private fun SettingsBackupsPage(
    settings: UserSettings,
    projects: List<ProjectEntity>,
    viewModel: PlanletViewModel,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    var widgetSourceMenu by remember { mutableStateOf(false) }

    SettingsSectionCard(title = stringResource(R.string.settings_sec_widget)) {
        Text(stringResource(R.string.settings_widget_source), style = MaterialTheme.typography.labelLarge)
        val widgetLabel = when (settings.widgetFilter) {
            UserSettings.WIDGET_FILTER_TODAY -> stringResource(R.string.nav_today)
            UserSettings.WIDGET_FILTER_ALL -> stringResource(R.string.nav_all_tasks)
            else -> projects.firstOrNull { it.id == settings.widgetFilter }?.let {
                if (it.emoji.isNotBlank()) "${it.emoji} ${it.name}" else it.name
            } ?: stringResource(R.string.nav_today)
        }
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { widgetSourceMenu = true }, modifier = Modifier.fillMaxWidth()) {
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
    }

    SettingsSectionCard(title = stringResource(R.string.settings_backup)) {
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
    }
}

@Composable
private fun homeViewLabel(key: String, projects: List<ProjectEntity>): String = when {
    key == HomeViewKeys.INBOX -> stringResource(R.string.nav_inbox)
    key == HomeViewKeys.TODAY -> stringResource(R.string.nav_today)
    key == HomeViewKeys.UPCOMING -> stringResource(R.string.nav_upcoming)
    key == HomeViewKeys.LABELS -> stringResource(R.string.nav_labels)
    key == HomeViewKeys.COMPLETED -> stringResource(R.string.nav_completed)
    key == HomeViewKeys.ALL_TASKS -> stringResource(R.string.nav_all_tasks)
    key.startsWith(HomeViewKeys.PROJECT_PREFIX) -> {
        val pid = key.removePrefix(HomeViewKeys.PROJECT_PREFIX)
        projects.firstOrNull { it.id == pid }?.let {
            if (it.emoji.isNotBlank()) "${it.emoji} ${it.name}" else it.name
        } ?: stringResource(R.string.nav_today)
    }
    else -> stringResource(R.string.nav_today)
}

@Composable
private fun SettingsMenuGroup(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun SettingsGroupDivider() {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        modifier = Modifier.padding(start = 52.dp, end = 14.dp)
    )
}

@Composable
private fun SettingsCategoryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(21.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (tint == MaterialTheme.colorScheme.error) tint else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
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
