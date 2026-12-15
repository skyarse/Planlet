package io.github.skyarse.planlet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SubdirectoryArrowRight
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.ViewKanban
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.skyarse.planlet.R
import io.github.skyarse.planlet.caldav.VtodoCodec
import io.github.skyarse.planlet.data.LocalIds
import io.github.skyarse.planlet.data.ProjectEntity
import io.github.skyarse.planlet.data.SectionEntity
import io.github.skyarse.planlet.data.TaskEntity
import io.github.skyarse.planlet.util.MarkdownFormatter
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanletScreen(
    uiState: PlanletUiState,
    openTaskIdOnLaunch: String?,
    onConsumedLaunchTask: () -> Unit,
    openQuickAddOnLaunch: Boolean,
    onConsumedQuickAdd: () -> Unit,
    externalStatusMessage: String?,
    onConsumedStatusMessage: () -> Unit,
    viewModel: PlanletViewModel,
    onRequestNotificationPermission: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current

    var searchActive by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<TaskEntity?>(null) }
    var creatingTask by remember { mutableStateOf(false) }
    var creatingTaskSectionId by remember { mutableStateOf<String?>(null) }
    var showCalDavDialog by remember { mutableStateOf(false) }
    var showProjectDialog by remember { mutableStateOf(false) }
    var editingProject by remember { mutableStateOf<ProjectEntity?>(null) }
    var createProjectAccountId by remember { mutableStateOf<String?>(null) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showSectionDialogForProject by remember { mutableStateOf<String?>(null) }
    var renamingSection by remember { mutableStateOf<SectionEntity?>(null) }
    var deletingProject by remember { mutableStateOf<ProjectEntity?>(null) }
    var overflowMenuExpanded by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val collapsedSections = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(openTaskIdOnLaunch, uiState.allTasks) {
        if (!openTaskIdOnLaunch.isNullOrBlank()) {
            val found = uiState.allTasks.firstOrNull { it.id == openTaskIdOnLaunch }
            if (found != null) {
                editingTask = found
                onConsumedLaunchTask()
            }
        }
    }

    LaunchedEffect(openQuickAddOnLaunch) {
        if (openQuickAddOnLaunch) {
            creatingTaskSectionId = null
            creatingTask = true
            onConsumedQuickAdd()
        }
    }

    LaunchedEffect(externalStatusMessage) {
        if (!externalStatusMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(externalStatusMessage, duration = SnackbarDuration.Short)
            onConsumedStatusMessage()
        }
    }

    val currentProject: ProjectEntity? = (uiState.destination as? NavDestination.Project)?.let { dest ->
        uiState.projects.firstOrNull { it.id == dest.projectId }
    }

    val titleText = when (val dest = uiState.destination) {
        NavDestination.Inbox -> stringResource(R.string.nav_inbox)
        NavDestination.Today -> stringResource(R.string.nav_today)
        NavDestination.Upcoming -> stringResource(R.string.nav_upcoming)
        NavDestination.Labels -> stringResource(R.string.nav_labels)
        NavDestination.Completed -> stringResource(R.string.nav_completed)
        NavDestination.AllTasks -> stringResource(R.string.nav_all_tasks)
        is NavDestination.Project -> currentProject?.let {
            if (it.emoji.isNotBlank()) "${it.emoji} ${it.name}" else it.name
        } ?: stringResource(R.string.app_name)
        is NavDestination.Label -> "#${dest.name}"
    }

    val completedToast = stringResource(R.string.task_completed_toast)
    val reopenedToast = stringResource(R.string.task_uncompleted_toast)
    val recurringRolledFmt = stringResource(R.string.task_recurring_rolled)
    val undoText = stringResource(R.string.action_undo)

    fun handleToggleTask(task: TaskEntity, nextChecked: Boolean) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        val snapshot = task
        scope.launch {
            val result = viewModel.toggleTaskCheckedResult(task.id, nextChecked)
            snackbarHostState.currentSnackbarData?.dismiss()
            val rolledDate = result?.rolledToDateIso
            val msg = when {
                rolledDate != null -> String.format(recurringRolledFmt, rolledDate)
                nextChecked -> completedToast
                else -> reopenedToast
            }
            val res = snackbarHostState.showSnackbar(
                message = msg,
                actionLabel = undoText,
                duration = SnackbarDuration.Short
            )
            if (res == SnackbarResult.ActionPerformed) {
                if (rolledDate != null) {
                    viewModel.saveTask(snapshot, snapshot.projectId)
                } else {
                    viewModel.toggleTaskChecked(task.id, !nextChecked)
                }
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            PlanletDrawerContent(
                uiState = uiState,
                onSelect = { dest ->
                    viewModel.selectDestination(dest)
                    scope.launch { drawerState.close() }
                },
                onSync = { viewModel.triggerSync() },
                onAddProject = { accountId ->
                    editingProject = null
                    createProjectAccountId = accountId
                    showProjectDialog = true
                },
                onConnectCalDav = {
                    scope.launch { drawerState.close() }
                    showCalDavDialog = true
                },
                onOpenSettings = {
                    scope.launch { drawerState.close() }
                    showSettingsSheet = true
                }
            )
        }
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Rounded.Menu, contentDescription = null)
                        }
                    },
                    title = {
                        if (searchActive) {
                            OutlinedTextField(
                                value = uiState.searchQuery,
                                onValueChange = { viewModel.setSearchQuery(it) },
                                placeholder = { Text(stringResource(R.string.action_search), fontSize = 14.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(
                                text = titleText,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (searchActive) {
                                searchActive = false
                                viewModel.setSearchQuery("")
                            } else {
                                searchActive = true
                            }
                        }) {
                            Icon(
                                if (searchActive) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = stringResource(R.string.action_search),
                                modifier = Modifier.size(21.dp)
                            )
                        }

                        if (currentProject != null) {
                            IconButton(onClick = { viewModel.toggleKanbanMode() }) {
                                Icon(
                                    if (uiState.isKanbanMode) Icons.Rounded.ViewList else Icons.Rounded.ViewKanban,
                                    contentDescription = stringResource(
                                        if (uiState.isKanbanMode) R.string.view_list else R.string.view_kanban
                                    ),
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }

                        Box {
                            IconButton(onClick = { overflowMenuExpanded = true }) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = null, modifier = Modifier.size(21.dp))
                            }
                            DropdownMenu(
                                expanded = overflowMenuExpanded,
                                onDismissRequest = { overflowMenuExpanded = false }
                            ) {
                                if (uiState.destination != NavDestination.Labels) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_sort)) },
                                        leadingIcon = { Icon(Icons.Rounded.SwapVert, null, Modifier.size(18.dp)) },
                                        onClick = {
                                            overflowMenuExpanded = false
                                            sortMenuExpanded = true
                                        }
                                    )
                                }
                                if (uiState.accounts.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_sync)) },
                                        leadingIcon = { Icon(Icons.Rounded.Sync, null, Modifier.size(18.dp)) },
                                        onClick = {
                                            overflowMenuExpanded = false
                                            viewModel.triggerSync()
                                        }
                                    )
                                }
                                if (currentProject != null && currentProject.id != LocalIds.INBOX_PROJECT_ID) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_add_section)) },
                                        onClick = {
                                            overflowMenuExpanded = false
                                            showSectionDialogForProject = currentProject.id
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_edit_project)) },
                                        onClick = {
                                            overflowMenuExpanded = false
                                            editingProject = currentProject
                                            showProjectDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(R.string.action_delete),
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        },
                                        onClick = {
                                            overflowMenuExpanded = false
                                            deletingProject = currentProject
                                        }
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false }
                            ) {
                                listOf(
                                    SortOrder.DEFAULT to R.string.sort_default,
                                    SortOrder.DUE_DATE to R.string.sort_due,
                                    SortOrder.PRIORITY to R.string.sort_priority,
                                    SortOrder.TITLE to R.string.sort_title
                                ).forEach { (order, resId) ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(resId)) },
                                        trailingIcon = if (uiState.sortOrder == order) {
                                            { Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) }
                                        } else null,
                                        onClick = {
                                            viewModel.setSortOrder(order)
                                            sortMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                )
            },
            floatingActionButton = {
                if (uiState.destination != NavDestination.Labels && uiState.destination != NavDestination.Completed) {
                    FloatingActionButton(
                        onClick = {
                            creatingTaskSectionId = null
                            creatingTask = true
                        }
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.action_add_task))
                    }
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                if (uiState.pendingOpsCount > 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.CloudQueue, null, Modifier.size(15.dp))
                            Text(
                                text = stringResource(R.string.caldav_pending_banner, uiState.pendingOpsCount),
                                fontSize = 12.sp
                            )
                        }
                    }
                }
                if (!uiState.syncState.lastError.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.caldav_sync_error, uiState.syncState.lastError),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                        )
                    }
                }

                // Quick label filter chips inside a project
                if (currentProject != null) {
                    val projectLabels = remember(uiState.allTasks, currentProject.id) {
                        uiState.labelsInProject(currentProject.id)
                    }
                    if (projectLabels.isNotEmpty()) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            item {
                                FilterChip(
                                    selected = uiState.selectedLabelFilter == null,
                                    onClick = { viewModel.setLabelFilter(null) },
                                    label = { Text(stringResource(R.string.filter_all), fontSize = 12.sp) }
                                )
                            }
                            items(projectLabels, key = { it }) { lbl ->
                                FilterChip(
                                    selected = uiState.selectedLabelFilter == lbl,
                                    onClick = { viewModel.setLabelFilter(lbl) },
                                    label = { Text("#$lbl", fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                }

                PullToRefreshBox(
                    isRefreshing = uiState.syncState.isSyncing,
                    onRefresh = { viewModel.triggerSync() },
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (uiState.destination == NavDestination.Labels) {
                        LabelsListView(
                            labelCounts = uiState.labelCounts,
                            onSelectLabel = { viewModel.selectDestination(NavDestination.Label(it)) }
                        )
                    } else if (currentProject != null) {
                        val projectSections = remember(uiState.sections, currentProject.id) {
                            uiState.sections.filter { it.projectId == currentProject.id }
                        }
                        val projectTasks = uiState.visibleTopLevelTasks()
                        if (uiState.isKanbanMode) {
                            ProjectKanbanView(
                                sections = projectSections,
                                tasks = projectTasks,
                                subtasksProvider = { uiState.subtasksOf(it) },
                                onToggleTask = ::handleToggleTask,
                                onEditTask = { editingTask = it },
                                onAddTaskInSection = { secId ->
                                    creatingTaskSectionId = secId
                                    creatingTask = true
                                },
                                onMoveTaskToSection = { taskId, secId ->
                                    viewModel.moveTaskToSection(taskId, secId)
                                }
                            )
                        } else {
                            ProjectTasksView(
                                project = currentProject,
                                sections = projectSections,
                                tasks = projectTasks,
                                subtasksProvider = { uiState.subtasksOf(it) },
                                collapsedSections = collapsedSections,
                                onToggleSectionCollapse = { id ->
                                    collapsedSections[id] = !(collapsedSections[id] ?: false)
                                },
                                onToggleTask = ::handleToggleTask,
                                onEditTask = { editingTask = it },
                                onAddTaskInSection = { secId ->
                                    creatingTaskSectionId = secId
                                    creatingTask = true
                                },
                                onRenameSection = { renamingSection = it },
                                onDeleteSection = { viewModel.deleteSection(it.id) }
                            )
                        }
                    } else {
                        val tasks = uiState.visibleTopLevelTasks()
                        val projectsById = remember(uiState.projects) { uiState.projects.associateBy { it.id } }
                        FlatTasksView(
                            tasks = tasks,
                            projectsById = projectsById,
                            subtasksProvider = { uiState.subtasksOf(it) },
                            onToggleTask = ::handleToggleTask,
                            onEditTask = { editingTask = it }
                        )
                    }
                }
            }
        }
    }

    if (creatingTask || editingTask != null) {
        val defaultProj = when (val d = uiState.destination) {
            is NavDestination.Project -> d.projectId
            else -> uiState.projects.firstOrNull { !it.isLocal }?.id ?: LocalIds.INBOX_PROJECT_ID
        }
        val defaultDue = if (uiState.destination == NavDestination.Today) LocalDate.now().toString() else null
        val liveEdited = editingTask?.let { t -> uiState.allTasks.firstOrNull { it.id == t.id } ?: t }
        TaskEditorSheet(
            existingTask = liveEdited,
            defaultProjectId = defaultProj,
            defaultSectionId = creatingTaskSectionId,
            defaultDueDateIso = defaultDue,
            projects = uiState.projects,
            sections = uiState.sections,
            subtasks = liveEdited?.let { uiState.subtasksOf(it.id) } ?: emptyList(),
            knownLabels = uiState.allKnownLabels(),
            onDismiss = {
                creatingTask = false
                editingTask = null
                creatingTaskSectionId = null
            },
            onSave = { task, prevProj -> viewModel.saveTask(task, prevProj) },
            onDelete = { viewModel.deleteTask(it) },
            onAddSubtask = { parent, subTitle -> viewModel.addSubtask(parent, subTitle) },
            onToggleSubtask = { subId, checked -> viewModel.toggleTaskChecked(subId, checked) },
            onDeleteSubtask = { viewModel.deleteTask(it) }
        )
    }

    if (showCalDavDialog) {
        CalDavConnectDialog(
            onDismiss = { showCalDavDialog = false },
            onConnect = { url, user, pass -> viewModel.connectCalDav(url, user, pass) }
        )
    }

    if (showProjectDialog) {
        ProjectDialog(
            existingProject = editingProject,
            accounts = uiState.accounts,
            defaultAccountId = createProjectAccountId,
            onDismiss = {
                showProjectDialog = false
                editingProject = null
            },
            onCreate = { accId, name, emoji, color, desc ->
                viewModel.createProject(accId, name, emoji, color, desc)
            },
            onUpdate = { updated -> viewModel.updateProject(updated) }
        )
    }

    if (showSectionDialogForProject != null) {
        val pid = showSectionDialogForProject!!
        SectionDialog(
            onDismiss = { showSectionDialogForProject = null },
            onSave = { name -> viewModel.createOrRenameSection(pid, name, null) }
        )
    }

    if (renamingSection != null) {
        val sec = renamingSection!!
        SectionDialog(
            initialName = sec.name,
            onDismiss = { renamingSection = null },
            onSave = { name -> viewModel.createOrRenameSection(sec.projectId, name, sec.id) }
        )
    }

    if (deletingProject != null) {
        val proj = deletingProject!!
        AlertDialog(
            onDismissRequest = { deletingProject = null },
            title = { Text(stringResource(R.string.action_delete)) },
            text = { Text(stringResource(R.string.project_delete_confirm, proj.name)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteProject(proj.id)
                    deletingProject = null
                }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingProject = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showSettingsSheet) {
        SettingsSheet(
            settings = uiState.settings,
            accounts = uiState.accounts,
            onDismiss = { showSettingsSheet = false },
            onThemeChange = { viewModel.setThemeMode(it) },
            onLanguageChange = { viewModel.setLanguage(it) },
            onSyncIntervalChange = { viewModel.setSyncInterval(it) },
            onNotificationsChange = { enabled ->
                if (enabled) onRequestNotificationPermission()
                viewModel.setNotificationsEnabled(enabled)
            },
            onConnectAccountClick = { showCalDavDialog = true },
            onDisconnectAccount = { viewModel.disconnectAccount(it) },
            onExportBackup = onExportBackup,
            onImportBackup = onImportBackup
        )
    }
}

@Composable
private fun PlanletDrawerContent(
    uiState: PlanletUiState,
    onSelect: (NavDestination) -> Unit,
    onSync: () -> Unit,
    onAddProject: (String?) -> Unit,
    onConnectCalDav: () -> Unit,
    onOpenSettings: () -> Unit
) {
    ModalDrawerSheet(modifier = Modifier.width(296.dp)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.nav_settings), modifier = Modifier.size(20.dp))
                }
            }

            // Compact 2x3 quick filter cards grid matching desktop Planlet
            val c = uiState.counts
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickFilterCard(
                        title = stringResource(R.string.nav_inbox),
                        count = c.inbox,
                        icon = Icons.Rounded.Inbox,
                        accent = PlanletColors.InboxAccent,
                        selected = uiState.destination == NavDestination.Inbox,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelect(NavDestination.Inbox) }
                    )
                    QuickFilterCard(
                        title = stringResource(R.string.nav_today),
                        count = c.today,
                        icon = Icons.Rounded.Star,
                        accent = PlanletColors.TodayAccent,
                        selected = uiState.destination == NavDestination.Today,
                        showDot = c.todayHasOverdue,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelect(NavDestination.Today) }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickFilterCard(
                        title = stringResource(R.string.nav_upcoming),
                        count = c.upcoming,
                        icon = Icons.Rounded.CalendarMonth,
                        accent = PlanletColors.UpcomingAccent,
                        selected = uiState.destination == NavDestination.Upcoming,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelect(NavDestination.Upcoming) }
                    )
                    QuickFilterCard(
                        title = stringResource(R.string.nav_labels),
                        count = c.labels,
                        icon = Icons.Rounded.Label,
                        accent = PlanletColors.LabelsAccent,
                        selected = uiState.destination == NavDestination.Labels || uiState.destination is NavDestination.Label,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelect(NavDestination.Labels) }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickFilterCard(
                        title = stringResource(R.string.nav_completed),
                        count = c.completed,
                        icon = Icons.Rounded.CheckCircle,
                        accent = PlanletColors.CompletedAccent,
                        selected = uiState.destination == NavDestination.Completed,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelect(NavDestination.Completed) }
                    )
                    QuickFilterCard(
                        title = stringResource(R.string.nav_all_tasks),
                        count = c.allTasks,
                        icon = Icons.Rounded.TaskAlt,
                        accent = PlanletColors.AllTasksAccent,
                        selected = uiState.destination == NavDestination.AllTasks,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelect(NavDestination.AllTasks) }
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 3.dp))

            if (uiState.accounts.isEmpty()) {
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.nav_connect_caldav), fontSize = 14.sp) },
                    selected = false,
                    icon = { Icon(Icons.Rounded.CloudDone, null, Modifier.size(18.dp)) },
                    onClick = onConnectCalDav,
                    modifier = Modifier.height(44.dp)
                )
            } else {
                for (acc in uiState.accounts) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = acc.displayName,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.nav_caldav_protocol),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = onSync, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Sync, contentDescription = stringResource(R.string.action_sync), modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onAddProject(acc.id) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.action_add_project), modifier = Modifier.size(18.dp))
                        }
                    }

                    val accProjects = uiState.projects.filter { it.accountId == acc.id }
                    for (proj in accProjects) {
                        ProjectDrawerRow(
                            project = proj,
                            count = uiState.projectCounts[proj.id] ?: 0,
                            selected = uiState.destination == NavDestination.Project(proj.id),
                            onClick = { onSelect(NavDestination.Project(proj.id)) }
                        )
                    }
                }
            }

            val localCustom = uiState.projects.filter { it.isLocal && it.id != LocalIds.INBOX_PROJECT_ID }
            if (localCustom.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 3.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        stringResource(R.string.nav_local_projects),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(onClick = { onAddProject(null) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(17.dp))
                    }
                }
                for (proj in localCustom) {
                    ProjectDrawerRow(
                        project = proj,
                        count = uiState.projectCounts[proj.id] ?: 0,
                        selected = uiState.destination == NavDestination.Project(proj.id),
                        onClick = { onSelect(NavDestination.Project(proj.id)) }
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickFilterCard(
    title: String,
    count: Int,
    icon: ImageVector,
    accent: Color,
    selected: Boolean,
    showDot: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val container = if (selected) accent.copy(alpha = 0.22f) else accent.copy(alpha = 0.11f)
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = container)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (showDot) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(PlanletColors.OverdueRed)
                        )
                    }
                    if (count > 0) {
                        Text(
                            text = count.toString(),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                    }
                }
            }
            Text(
                text = title,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ProjectDrawerRow(
    project: ProjectEntity,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    val dotColor = parseColorHexOrNull(project.colorHex) ?: MaterialTheme.colorScheme.primary
    NavigationDrawerItem(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.height(42.dp),
        icon = {
            if (project.emoji.isNotBlank()) {
                Text(project.emoji, fontSize = 16.sp)
            } else {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
        },
        label = {
            Text(
                project.name,
                fontSize = 13.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        badge = {
            if (count > 0) {
                Text(
                    count.toString(),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}

@Composable
private fun FlatTasksView(
    tasks: List<TaskEntity>,
    projectsById: Map<String, ProjectEntity>,
    subtasksProvider: (String) -> List<TaskEntity>,
    onToggleTask: (TaskEntity, Boolean) -> Unit,
    onEditTask: (TaskEntity) -> Unit
) {
    if (tasks.isEmpty()) {
        EmptyStateView(
            title = stringResource(R.string.empty_tasks_title),
            subtitle = stringResource(R.string.empty_tasks_subtitle)
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        items(tasks, key = { it.id }) { task ->
            val proj = projectsById[task.projectId]
            TaskRowCard(
                task = task,
                projectLabel = proj?.let { if (it.emoji.isNotBlank()) "${it.emoji} ${it.name}" else it.name },
                subtasks = subtasksProvider(task.id),
                onToggle = { onToggleTask(task, !task.checked) },
                onClick = { onEditTask(task) }
            )
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun ProjectTasksView(
    project: ProjectEntity,
    sections: List<SectionEntity>,
    tasks: List<TaskEntity>,
    subtasksProvider: (String) -> List<TaskEntity>,
    collapsedSections: Map<String, Boolean>,
    onToggleSectionCollapse: (String) -> Unit,
    onToggleTask: (TaskEntity, Boolean) -> Unit,
    onEditTask: (TaskEntity) -> Unit,
    onAddTaskInSection: (String?) -> Unit,
    onRenameSection: (SectionEntity) -> Unit,
    onDeleteSection: (SectionEntity) -> Unit
) {
    val unsectioned = tasks.filter { it.sectionId.isNullOrBlank() }
    val bySection = tasks.groupBy { it.sectionId }

    if (tasks.isEmpty() && sections.isEmpty()) {
        EmptyStateView(
            title = stringResource(R.string.empty_tasks_title),
            subtitle = project.description.ifBlank { stringResource(R.string.empty_tasks_subtitle) }
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (project.description.isNotBlank()) {
            item(key = "project_desc") {
                Text(
                    text = project.description,
                    fontSize = 12.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }

        items(unsectioned, key = { it.id }) { task ->
            TaskRowCard(
                task = task,
                projectLabel = null,
                subtasks = subtasksProvider(task.id),
                onToggle = { onToggleTask(task, !task.checked) },
                onClick = { onEditTask(task) }
            )
        }

        for (sec in sections) {
            val secTasks = bySection[sec.id].orEmpty()
            val collapsed = collapsedSections[sec.id] == true
            item(key = "sec_${sec.id}") {
                SectionHeaderRow(
                    section = sec,
                    count = secTasks.size,
                    collapsed = collapsed,
                    onToggleCollapse = { onToggleSectionCollapse(sec.id) },
                    onAddTask = { onAddTaskInSection(sec.id) },
                    onRename = { onRenameSection(sec) },
                    onDelete = { onDeleteSection(sec) }
                )
            }
            if (!collapsed) {
                items(secTasks, key = { it.id }) { task ->
                    TaskRowCard(
                        task = task,
                        projectLabel = null,
                        subtasks = subtasksProvider(task.id),
                        onToggle = { onToggleTask(task, !task.checked) },
                        onClick = { onEditTask(task) }
                    )
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun ProjectKanbanView(
    sections: List<SectionEntity>,
    tasks: List<TaskEntity>,
    subtasksProvider: (String) -> List<TaskEntity>,
    onToggleTask: (TaskEntity, Boolean) -> Unit,
    onEditTask: (TaskEntity) -> Unit,
    onAddTaskInSection: (String?) -> Unit,
    onMoveTaskToSection: (String, String?) -> Unit
) {
    val unsectionedTitle = stringResource(R.string.section_unsectioned)
    val columns: List<Pair<String?, String>> = buildList {
        add(null to unsectionedTitle)
        sections.forEach { add(it.id to it.name) }
    }
    val bySection = tasks.groupBy { it.sectionId }

    LazyRow(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(columns, key = { it.first ?: "__unsectioned__" }) { (secId, colTitle) ->
            val colTasks = bySection[secId].orEmpty()
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .width(276.dp)
                    .fillMaxHeight()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = colTitle,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = colTasks.size.toString(),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 4.dp)
                        )
                        IconButton(onClick = { onAddTaskInSection(secId) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        contentPadding = PaddingValues(bottom = 64.dp)
                    ) {
                        items(colTasks, key = { it.id }) { task ->
                            TaskRowCard(
                                task = task,
                                projectLabel = null,
                                subtasks = subtasksProvider(task.id),
                                onToggle = { onToggleTask(task, !task.checked) },
                                onClick = { onEditTask(task) },
                                moveTargets = if (columns.size > 1) columns else emptyList(),
                                onMoveToSection = { targetSec -> onMoveTaskToSection(task.id, targetSec) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeaderRow(
    section: SectionEntity,
    count: Int,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onAddTask: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggleCollapse() }
            .padding(top = 8.dp, bottom = 2.dp, start = 4.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (collapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = section.name,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        if (count > 0) {
            Text(
                text = count.toString(),
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 4.dp)
            )
        }
        IconButton(onClick = onAddTask, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(17.dp))
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.MoreVert, contentDescription = null, modifier = Modifier.size(17.dp))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_rename)) },
                    onClick = {
                        menuOpen = false
                        onRename()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                    onClick = {
                        menuOpen = false
                        onDelete()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskRowCard(
    task: TaskEntity,
    projectLabel: String?,
    subtasks: List<TaskEntity>,
    onToggle: () -> Unit,
    onClick: () -> Unit,
    moveTargets: List<Pair<String?, String>> = emptyList(),
    onMoveToSection: ((String?) -> Unit)? = null
) {
    val prioColor = when (task.priority) {
        VtodoCodec.PRIORITY_1 -> PlanletColors.Priority1
        VtodoCodec.PRIORITY_2 -> PlanletColors.Priority2
        VtodoCodec.PRIORITY_3 -> PlanletColors.Priority3
        else -> MaterialTheme.colorScheme.outline
    }
    val todayIso = remember { LocalDate.now().toString() }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()) }
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    var moveMenuOpen by remember { mutableStateOf(false) }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.Top
        ) {
            IconButton(
                onClick = onToggle,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = if (task.checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (task.checked) PlanletColors.TodayGreen else prioColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(7.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = task.title,
                        fontSize = 14.5.sp,
                        lineHeight = 19.sp,
                        textDecoration = if (task.checked) TextDecoration.LineThrough else null,
                        color = if (task.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    if (task.pinned) {
                        Icon(
                            Icons.Rounded.PushPin,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (moveTargets.isNotEmpty() && onMoveToSection != null) {
                        Box {
                            IconButton(onClick = { moveMenuOpen = true }, modifier = Modifier.size(24.dp)) {
                                Icon(
                                    Icons.Rounded.DriveFileMove,
                                    contentDescription = stringResource(R.string.action_move_section),
                                    modifier = Modifier.size(15.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            DropdownMenu(expanded = moveMenuOpen, onDismissRequest = { moveMenuOpen = false }) {
                                moveTargets.forEach { (secId, secName) ->
                                    DropdownMenuItem(
                                        text = { Text(secName, fontSize = 13.sp) },
                                        trailingIcon = if (task.sectionId == secId) {
                                            { Icon(Icons.Rounded.Check, null, Modifier.size(15.dp)) }
                                        } else null,
                                        onClick = {
                                            moveMenuOpen = false
                                            onMoveToSection(secId)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (task.description.isNotBlank()) {
                    val formattedNotes = remember(task.description, linkColor, codeBg) {
                        MarkdownFormatter.format(task.description, linkColor, codeBg)
                    }
                    Text(
                        text = formattedNotes,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val labels = task.labelsList()
                val hasMeta = !task.dueDateIso.isNullOrBlank() ||
                    !projectLabel.isNullOrBlank() ||
                    labels.isNotEmpty() ||
                    subtasks.isNotEmpty() ||
                    task.rrule.isNotBlank()

                if (hasMeta) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        if (!task.dueDateIso.isNullOrBlank()) {
                            val isOverdue = !task.checked && task.dueDateIso < todayIso
                            val isToday = task.dueDateIso == todayIso
                            val badgeColor = when {
                                isOverdue -> PlanletColors.OverdueRed
                                isToday -> PlanletColors.TodayGreen
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            val timePart = if (task.dueHasTime && task.dueEpochMs != null) {
                                " " + timeFmt.format(Instant.ofEpochMilli(task.dueEpochMs))
                            } else ""
                            Surface(
                                color = badgeColor.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = formatDateShort(task.dueDateIso) + timePart,
                                        fontSize = 11.sp,
                                        color = badgeColor
                                    )
                                    if (task.rrule.isNotBlank()) {
                                        Icon(Icons.Rounded.Repeat, null, tint = badgeColor, modifier = Modifier.size(11.dp))
                                    }
                                }
                            }
                        }

                        if (!projectLabel.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = projectLabel,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                                )
                            }
                        }

                        if (subtasks.isNotEmpty()) {
                            val doneCount = subtasks.count { it.checked }
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(Icons.Rounded.SubdirectoryArrowRight, null, modifier = Modifier.size(11.dp))
                                    Text(
                                        text = "$doneCount/${subtasks.size}",
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }

                        labels.forEach { lbl ->
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "#$lbl",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LabelsListView(
    labelCounts: Map<String, Int>,
    onSelectLabel: (String) -> Unit
) {
    if (labelCounts.isEmpty()) {
        EmptyStateView(
            title = stringResource(R.string.empty_labels_title),
            subtitle = stringResource(R.string.empty_labels_subtitle)
        )
        return
    }
    val sorted = remember(labelCounts) { labelCounts.entries.sortedBy { it.key.lowercase() } }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(sorted, key = { it.key }) { (label, count) ->
            Card(
                onClick = { onSelectLabel(label) },
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Label, null, tint = PlanletColors.LabelsAccent, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(label, fontSize = 14.5.sp, modifier = Modifier.weight(1f))
                    Text(
                        count.toString(),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyStateView(title: String, subtitle: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                Icons.Rounded.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.outlineVariant
            )
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
