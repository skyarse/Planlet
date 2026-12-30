package io.github.skyarse.planlet.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Delete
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
import androidx.compose.material.icons.rounded.Reorder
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
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.skyarse.planlet.R
import io.github.skyarse.planlet.caldav.VtodoCodec
import io.github.skyarse.planlet.data.LocalIds
import io.github.skyarse.planlet.data.ProjectEntity
import io.github.skyarse.planlet.data.SectionEntity
import io.github.skyarse.planlet.data.SidebarFilterKeys
import io.github.skyarse.planlet.data.TaskEntity
import io.github.skyarse.planlet.data.UserSettings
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
    val settings = uiState.settings

    var searchActive by rememberSaveable { mutableStateOf(false) }
    var showSettingsScreen by rememberSaveable { mutableStateOf(false) }
    var editingTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var creatingTask by rememberSaveable { mutableStateOf(false) }
    var creatingTaskSectionId by rememberSaveable { mutableStateOf<String?>(null) }
    var showCalDavDialog by remember { mutableStateOf(false) }
    var showProjectDialog by remember { mutableStateOf(false) }
    var editingProject by remember { mutableStateOf<ProjectEntity?>(null) }
    var createProjectAccountId by remember { mutableStateOf<String?>(null) }
    var showSectionDialogForProject by remember { mutableStateOf<String?>(null) }
    var renamingSection by remember { mutableStateOf<SectionEntity?>(null) }
    var deletingProject by remember { mutableStateOf<ProjectEntity?>(null) }
    var overflowMenuExpanded by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val collapsedSections = remember { mutableStateMapOf<String, Boolean>() }
    val expandedSubtasks = remember { mutableStateMapOf<String, Boolean>() }
    val dataClearedToast = stringResource(R.string.settings_data_cleared_toast)

    BackHandler(enabled = showSettingsScreen) {
        showSettingsScreen = false
    }

    LaunchedEffect(openTaskIdOnLaunch, uiState.allTasks) {
        if (!openTaskIdOnLaunch.isNullOrBlank()) {
            val found = uiState.allTasks.firstOrNull { it.id == openTaskIdOnLaunch }
            if (found != null) {
                showSettingsScreen = false
                editingTaskId = found.id
                onConsumedLaunchTask()
            }
        }
    }

    LaunchedEffect(openQuickAddOnLaunch) {
        if (openQuickAddOnLaunch) {
            showSettingsScreen = false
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

    if (showSettingsScreen) {
        SettingsScreen(
            settings = settings,
            accounts = uiState.accounts,
            projects = uiState.projects,
            viewModel = viewModel,
            snackbarHostState = snackbarHostState,
            onBack = { showSettingsScreen = false },
            onRequestNotificationPermission = onRequestNotificationPermission,
            onConnectAccountClick = { showCalDavDialog = true },
            onExportBackup = onExportBackup,
            onImportBackup = onImportBackup,
            onDataCleared = {
                showSettingsScreen = false
                scope.launch {
                    snackbarHostState.showSnackbar(dataClearedToast, duration = SnackbarDuration.Short)
                }
            }
        )
        if (showCalDavDialog) {
            CalDavConnectDialog(
                onDismiss = { showCalDavDialog = false },
                onConnect = { url, user, pass -> viewModel.connectCalDav(url, user, pass) }
            )
        }
        return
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
    val deletedToast = stringResource(R.string.task_deleted_toast)
    val recurringRolledFmt = stringResource(R.string.task_recurring_rolled)
    val undoText = stringResource(R.string.action_undo)

    fun handleToggleTask(task: TaskEntity, nextChecked: Boolean) {
        if (settings.hapticFeedbackEnabled) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
        if (nextChecked) {
            viewModel.playCompleteSound()
        }
        val snapshot = task
        scope.launch {
            val result = viewModel.toggleTaskCheckedResult(task.id, nextChecked)
            val rolledDate = result?.rolledToDateIso
            if (!settings.completeWithUndo && rolledDate == null) {
                return@launch
            }
            snackbarHostState.currentSnackbarData?.dismiss()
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

    fun collectWithSubtasks(root: TaskEntity): List<TaskEntity> {
        val result = mutableListOf(root)
        val byParent = uiState.allTasks.groupBy { it.parentId }
        val visited = mutableSetOf(root.id)
        val queue = ArrayDeque<String>()
        queue.add(root.id)
        while (queue.isNotEmpty()) {
            val pid = queue.removeFirst()
            val children = byParent[pid].orEmpty()
            for (child in children) {
                if (!visited.add(child.id)) continue
                result.add(child)
                queue.add(child.id)
            }
        }
        return result
    }

    fun handleSwipeDelete(task: TaskEntity) {
        if (settings.hapticFeedbackEnabled) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
        val snapshotTree = collectWithSubtasks(task)
        viewModel.deleteTask(task.id)
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val res = snackbarHostState.showSnackbar(
                message = deletedToast,
                actionLabel = undoText,
                duration = SnackbarDuration.Short
            )
            if (res == SnackbarResult.ActionPerformed) {
                viewModel.restoreDeletedTasks(snapshotTree)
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
                    showSettingsScreen = true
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
                                placeholder = { Text(stringResource(R.string.action_search), style = MaterialTheme.typography.bodyMedium) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(
                                text = titleText,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        if (uiState.isReorderMode) {
                            TextButton(onClick = { viewModel.toggleReorderMode() }) {
                                Text(stringResource(R.string.action_reorder_done), style = MaterialTheme.typography.labelLarge)
                            }
                        } else {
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
                                            text = { Text(stringResource(R.string.action_sort), style = MaterialTheme.typography.bodyMedium) },
                                            leadingIcon = { Icon(Icons.Rounded.SwapVert, null, Modifier.size(18.dp)) },
                                            onClick = {
                                                overflowMenuExpanded = false
                                                sortMenuExpanded = true
                                            }
                                        )
                                    }
                                    if (currentProject != null && !uiState.isKanbanMode) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.action_reorder_start), style = MaterialTheme.typography.bodyMedium) },
                                            leadingIcon = { Icon(Icons.Rounded.Reorder, null, Modifier.size(18.dp)) },
                                            onClick = {
                                                overflowMenuExpanded = false
                                                viewModel.toggleReorderMode()
                                            }
                                        )
                                    }
                                    if (uiState.accounts.isNotEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.action_sync), style = MaterialTheme.typography.bodyMedium) },
                                            leadingIcon = { Icon(Icons.Rounded.Sync, null, Modifier.size(18.dp)) },
                                            onClick = {
                                                overflowMenuExpanded = false
                                                viewModel.triggerSync()
                                            }
                                        )
                                    }
                                    if (currentProject != null && currentProject.id != LocalIds.INBOX_PROJECT_ID) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.action_add_section), style = MaterialTheme.typography.bodyMedium) },
                                            onClick = {
                                                overflowMenuExpanded = false
                                                showSectionDialogForProject = currentProject.id
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.action_edit_project), style = MaterialTheme.typography.bodyMedium) },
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
                                                    style = MaterialTheme.typography.bodyMedium,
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
                                            text = { Text(stringResource(resId), style = MaterialTheme.typography.bodyMedium) },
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
                    }
                )
            },
            floatingActionButton = {
                if (uiState.destination != NavDestination.Labels && uiState.destination != NavDestination.Completed) {
                    FloatingActionButton(
                        onClick = {
                            creatingTaskSectionId = null
                            creatingTask = true
                        },
                        shape = CircleShape,
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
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
                                style = MaterialTheme.typography.bodySmall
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
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                        )
                    }
                }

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
                                    label = { Text(stringResource(R.string.filter_all), style = MaterialTheme.typography.labelMedium) }
                                )
                            }
                            items(projectLabels, key = { it }) { lbl ->
                                FilterChip(
                                    selected = uiState.selectedLabelFilter == lbl,
                                    onClick = { viewModel.setLabelFilter(lbl) },
                                    label = { Text("#$lbl", style = MaterialTheme.typography.labelMedium) }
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
                            showCounts = settings.showTaskCounts,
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
                                settings = settings,
                                todayIso = uiState.todayIso,
                                subtasksProvider = { uiState.subtasksOf(it) },
                                expandedSubtasks = expandedSubtasks,
                                onToggleSubtasksExpand = { id, next -> expandedSubtasks[id] = next },
                                onToggleTask = ::handleToggleTask,
                                onEditTask = { editingTaskId = it.id },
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
                                settings = settings,
                                todayIso = uiState.todayIso,
                                isReorderMode = uiState.isReorderMode,
                                subtasksProvider = { uiState.subtasksOf(it) },
                                expandedSubtasks = expandedSubtasks,
                                onToggleSubtasksExpand = { id, next -> expandedSubtasks[id] = next },
                                collapsedSections = collapsedSections,
                                onToggleSectionCollapse = { id ->
                                    collapsedSections[id] = !(collapsedSections[id] ?: false)
                                },
                                onToggleTask = ::handleToggleTask,
                                onDeleteTask = ::handleSwipeDelete,
                                onEditTask = { editingTaskId = it.id },
                                onAddTaskInSection = { secId ->
                                    creatingTaskSectionId = secId
                                    creatingTask = true
                                },
                                onRenameSection = { renamingSection = it },
                                onDeleteSection = { viewModel.deleteSection(it.id) },
                                onReorderTask = { orderedIds, taskId, moveUp ->
                                    viewModel.reorderTask(orderedIds, taskId, moveUp)
                                }
                            )
                        }
                    } else {
                        val tasks = uiState.visibleTopLevelTasks()
                        val projectsById = remember(uiState.projects) { uiState.projects.associateBy { it.id } }
                        FlatTasksView(
                            destinationKey = uiState.destination.toString(),
                            tasks = tasks,
                            projectsById = projectsById,
                            settings = settings,
                            todayIso = uiState.todayIso,
                            showSubtasks = uiState.destination != NavDestination.Completed,
                            subtasksProvider = { uiState.subtasksOf(it) },
                            expandedSubtasks = expandedSubtasks,
                            onToggleSubtasksExpand = { id, next -> expandedSubtasks[id] = next },
                            onToggleTask = ::handleToggleTask,
                            onDeleteTask = ::handleSwipeDelete,
                            onEditTask = { editingTaskId = it.id }
                        )
                    }
                }
            }
        }
    }

    val liveEdited = editingTaskId?.let { id -> uiState.allTasks.firstOrNull { it.id == id } }
    if (creatingTask || liveEdited != null) {
        val defaultProj = when (val d = uiState.destination) {
            is NavDestination.Project -> {
                if (uiState.projects.any { it.id == d.projectId }) d.projectId
                else uiState.projects.firstOrNull { !it.isLocal }?.id ?: LocalIds.INBOX_PROJECT_ID
            }
            NavDestination.Today, NavDestination.Upcoming -> {
                val configured = settings.datedPagesProjectId
                if (configured.isNotBlank() && uiState.projects.any { it.id == configured }) {
                    configured
                } else {
                    uiState.projects.firstOrNull { !it.isLocal }?.id ?: LocalIds.INBOX_PROJECT_ID
                }
            }
            NavDestination.Inbox -> LocalIds.INBOX_PROJECT_ID
            else -> uiState.projects.firstOrNull { !it.isLocal }?.id ?: LocalIds.INBOX_PROJECT_ID
        }
        val defaultDue = if (uiState.destination == NavDestination.Today) uiState.todayIso else null
        TaskEditorSheet(
            existingTask = liveEdited,
            defaultProjectId = defaultProj,
            defaultSectionId = creatingTaskSectionId,
            defaultDueDateIso = defaultDue,
            settings = settings,
            projects = uiState.projects,
            sections = uiState.sections,
            subtasks = liveEdited?.let { uiState.subtasksOf(it.id) } ?: emptyList(),
            knownLabels = uiState.allKnownLabels(),
            onDismiss = {
                creatingTask = false
                editingTaskId = null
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
            title = { Text(stringResource(R.string.action_delete), style = MaterialTheme.typography.titleMedium) },
            text = { Text(stringResource(R.string.project_delete_confirm, proj.name), style = MaterialTheme.typography.bodyMedium) },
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
    val settings = uiState.settings
    val c = uiState.counts
    val allFilterMap = mapOf(
        SidebarFilterKeys.INBOX to FilterEntry(NavDestination.Inbox, stringResource(R.string.nav_inbox), c.inbox, Icons.Rounded.Inbox, PlanletColors.InboxAccent, false),
        SidebarFilterKeys.TODAY to FilterEntry(NavDestination.Today, stringResource(R.string.nav_today), c.today, Icons.Rounded.Star, PlanletColors.TodayAccent, c.todayHasOverdue && settings.showOverdueIndicator),
        SidebarFilterKeys.UPCOMING to FilterEntry(NavDestination.Upcoming, stringResource(R.string.nav_upcoming), c.upcoming, Icons.Rounded.CalendarMonth, PlanletColors.UpcomingAccent, false),
        SidebarFilterKeys.LABELS to FilterEntry(NavDestination.Labels, stringResource(R.string.nav_labels), c.labels, Icons.Rounded.Label, PlanletColors.LabelsAccent, false),
        SidebarFilterKeys.COMPLETED to FilterEntry(NavDestination.Completed, stringResource(R.string.nav_completed), c.completed, Icons.Rounded.CheckCircle, PlanletColors.CompletedAccent, false),
        SidebarFilterKeys.ALL_TASKS to FilterEntry(NavDestination.AllTasks, stringResource(R.string.nav_all_tasks), c.allTasks, Icons.Rounded.TaskAlt, PlanletColors.AllTasksAccent, false)
    )
    val filterItems = settings.visibleFilters.mapNotNull { allFilterMap[it] }

    ModalDrawerSheet(
        modifier = Modifier.width(292.dp),
        drawerContainerColor = MaterialTheme.colorScheme.surfaceVariant
    ) {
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
                    style = MaterialTheme.typography.titleLarge
                )
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.nav_settings), modifier = Modifier.size(20.dp))
                }
            }

            if (settings.filtersListView) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    filterItems.forEach { f ->
                        val selected = uiState.destination == f.destination ||
                            (f.destination == NavDestination.Labels && uiState.destination is NavDestination.Label)
                        NavigationDrawerItem(
                            selected = selected,
                            onClick = { onSelect(f.destination) },
                            modifier = Modifier.height(42.dp),
                            icon = { Icon(f.icon, null, tint = f.accent, modifier = Modifier.size(18.dp)) },
                            label = { Text(f.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            badge = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (f.showDot) {
                                        Box(Modifier.size(6.dp).clip(CircleShape).background(PlanletColors.OverdueRed))
                                    }
                                    if (settings.showTaskCounts && f.count > 0) {
                                        Text(f.count.toString(), style = MaterialTheme.typography.labelMedium, color = f.accent)
                                    }
                                }
                            }
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    filterItems.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            pair.forEach { f ->
                                val selected = uiState.destination == f.destination ||
                                    (f.destination == NavDestination.Labels && uiState.destination is NavDestination.Label)
                                QuickFilterCard(
                                    title = f.title,
                                    count = if (settings.showTaskCounts) f.count else 0,
                                    icon = f.icon,
                                    accent = f.accent,
                                    selected = selected,
                                    showDot = f.showDot,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onSelect(f.destination) }
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 3.dp))

            if (uiState.accounts.isEmpty()) {
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.nav_connect_caldav), style = MaterialTheme.typography.bodyMedium) },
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
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.nav_caldav_protocol),
                                style = MaterialTheme.typography.labelSmall,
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
                            count = if (settings.showTaskCounts) (uiState.projectCounts[proj.id] ?: 0) else 0,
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
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(onClick = { onAddProject(null) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(17.dp))
                    }
                }
                for (proj in localCustom) {
                    ProjectDrawerRow(
                        project = proj,
                        count = if (settings.showTaskCounts) (uiState.projectCounts[proj.id] ?: 0) else 0,
                        selected = uiState.destination == NavDestination.Project(proj.id),
                        onClick = { onSelect(NavDestination.Project(proj.id)) }
                    )
                }
            }
        }
    }
}

private data class FilterEntry(
    val destination: NavDestination,
    val title: String,
    val count: Int,
    val icon: ImageVector,
    val accent: Color,
    val showDot: Boolean
)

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
    val container = if (selected) accent.copy(alpha = 0.22f) else accent.copy(alpha = 0.14f)
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        border = if (selected) BorderStroke(1.2.dp, accent.copy(alpha = 0.75f)) else null,
        colors = CardDefaults.cardColors(containerColor = container)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(17.dp))
                if (count > 0) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.titleSmall,
                        color = accent
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (showDot) {
                    Box(
                        modifier = Modifier
                            .padding(start = 4.dp)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(PlanletColors.OverdueRed)
                    )
                }
            }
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
    val bgColor = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (project.emoji.isNotBlank()) {
                Text(project.emoji, style = MaterialTheme.typography.titleMedium)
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
            text = project.name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (count > 0) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
    }
}

@Composable
private fun FlatTasksView(
    destinationKey: String,
    tasks: List<TaskEntity>,
    projectsById: Map<String, ProjectEntity>,
    settings: UserSettings,
    todayIso: String,
    showSubtasks: Boolean = true,
    subtasksProvider: (String) -> List<TaskEntity>,
    expandedSubtasks: Map<String, Boolean>,
    onToggleSubtasksExpand: (String, Boolean) -> Unit,
    onToggleTask: (TaskEntity, Boolean) -> Unit,
    onDeleteTask: (TaskEntity) -> Unit,
    onEditTask: (TaskEntity) -> Unit
) {
    if (tasks.isEmpty()) {
        EmptyStateView(
            title = stringResource(R.string.empty_tasks_title),
            subtitle = stringResource(R.string.empty_tasks_subtitle)
        )
        return
    }
    val listState = remember(destinationKey) { LazyListState() }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
    ) {
        items(tasks, key = { it.id }) { task ->
            val proj = projectsById[task.projectId]
            val subs = if (showSubtasks) subtasksProvider(task.id) else emptyList()
            val defaultExpanded = subs.any { !it.checked } || settings.alwaysShowCompletedSubtasks
            val isSubExpanded = expandedSubtasks[task.id] ?: defaultExpanded
            SwipeableTaskRow(
                task = task,
                projectLabel = proj?.let { if (it.emoji.isNotBlank()) "${it.emoji} ${it.name}" else it.name },
                settings = settings,
                todayIso = todayIso,
                subtasks = subs,
                subtasksExpanded = isSubExpanded,
                onToggleSubtasksExpand = { onToggleSubtasksExpand(task.id, !isSubExpanded) },
                swipeEnabled = true,
                onToggle = { onToggleTask(task, !task.checked) },
                onSwipeDelete = { onDeleteTask(task) },
                onClick = { onEditTask(task) }
            )
            if (subs.isNotEmpty() && isSubExpanded) {
                InlineSubtasksList(
                    subtasks = subs,
                    settings = settings,
                    onToggleSubtask = onToggleTask,
                    onEditSubtask = onEditTask
                )
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                modifier = Modifier.padding(start = 38.dp, end = 8.dp)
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
    settings: UserSettings,
    todayIso: String,
    isReorderMode: Boolean,
    subtasksProvider: (String) -> List<TaskEntity>,
    expandedSubtasks: Map<String, Boolean>,
    onToggleSubtasksExpand: (String, Boolean) -> Unit,
    collapsedSections: Map<String, Boolean>,
    onToggleSectionCollapse: (String) -> Unit,
    onToggleTask: (TaskEntity, Boolean) -> Unit,
    onDeleteTask: (TaskEntity) -> Unit,
    onEditTask: (TaskEntity) -> Unit,
    onAddTaskInSection: (String?) -> Unit,
    onRenameSection: (SectionEntity) -> Unit,
    onDeleteSection: (SectionEntity) -> Unit,
    onReorderTask: (List<String>, String, Boolean) -> Unit
) {
    val validSectionIds = remember(sections) { sections.map { it.id }.toSet() }
    val unsectioned = tasks.filter { it.sectionId.isNullOrBlank() || it.sectionId !in validSectionIds }
    val unsectionedIds = remember(unsectioned) { unsectioned.map { it.id } }
    val bySection = tasks.groupBy { t -> t.sectionId?.takeIf { it in validSectionIds } }

    if (tasks.isEmpty() && sections.isEmpty()) {
        EmptyStateView(
            title = stringResource(R.string.empty_tasks_title),
            subtitle = project.description.ifBlank { stringResource(R.string.empty_tasks_subtitle) }
        )
        return
    }

    val listState = remember(project.id) { LazyListState() }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
    ) {
        if (project.description.isNotBlank()) {
            item(key = "project_desc") {
                Text(
                    text = project.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        itemsIndexed(unsectioned, key = { _, t -> t.id }) { idx, task ->
            val subs = subtasksProvider(task.id)
            val defaultExpanded = subs.any { !it.checked } || settings.alwaysShowCompletedSubtasks
            val isSubExpanded = expandedSubtasks[task.id] ?: defaultExpanded
            SwipeableTaskRow(
                task = task,
                projectLabel = null,
                settings = settings,
                todayIso = todayIso,
                subtasks = subs,
                subtasksExpanded = isSubExpanded,
                onToggleSubtasksExpand = { onToggleSubtasksExpand(task.id, !isSubExpanded) },
                swipeEnabled = !isReorderMode,
                isReorderMode = isReorderMode,
                canMoveUp = idx > 0,
                canMoveDown = idx < unsectioned.lastIndex,
                onMoveUp = { onReorderTask(unsectionedIds, task.id, true) },
                onMoveDown = { onReorderTask(unsectionedIds, task.id, false) },
                onToggle = { onToggleTask(task, !task.checked) },
                onSwipeDelete = { onDeleteTask(task) },
                onClick = { onEditTask(task) }
            )
            if (subs.isNotEmpty() && isSubExpanded) {
                InlineSubtasksList(
                    subtasks = subs,
                    settings = settings,
                    onToggleSubtask = onToggleTask,
                    onEditSubtask = onEditTask
                )
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                modifier = Modifier.padding(start = 38.dp, end = 8.dp)
            )
        }

        for (sec in sections) {
            val secTasks = bySection[sec.id].orEmpty()
            val secIds = secTasks.map { it.id }
            val collapsed = collapsedSections[sec.id] == true
            item(key = "sec_${sec.id}") {
                SectionHeaderRow(
                    section = sec,
                    count = if (settings.showTaskCounts) secTasks.size else 0,
                    collapsed = collapsed,
                    onToggleCollapse = { onToggleSectionCollapse(sec.id) },
                    onAddTask = { onAddTaskInSection(sec.id) },
                    onRename = { onRenameSection(sec) },
                    onDelete = { onDeleteSection(sec) }
                )
            }
            if (!collapsed) {
                itemsIndexed(secTasks, key = { _, t -> t.id }) { idx, task ->
                    val subs = subtasksProvider(task.id)
                    val defaultExpanded = subs.any { !it.checked } || settings.alwaysShowCompletedSubtasks
                    val isSubExpanded = expandedSubtasks[task.id] ?: defaultExpanded
                    SwipeableTaskRow(
                        task = task,
                        projectLabel = null,
                        settings = settings,
                        todayIso = todayIso,
                        subtasks = subs,
                        subtasksExpanded = isSubExpanded,
                        onToggleSubtasksExpand = { onToggleSubtasksExpand(task.id, !isSubExpanded) },
                        swipeEnabled = !isReorderMode,
                        isReorderMode = isReorderMode,
                        canMoveUp = idx > 0,
                        canMoveDown = idx < secTasks.lastIndex,
                        onMoveUp = { onReorderTask(secIds, task.id, true) },
                        onMoveDown = { onReorderTask(secIds, task.id, false) },
                        onToggle = { onToggleTask(task, !task.checked) },
                        onSwipeDelete = { onDeleteTask(task) },
                        onClick = { onEditTask(task) }
                    )
                    if (subs.isNotEmpty() && isSubExpanded) {
                        InlineSubtasksList(
                            subtasks = subs,
                            settings = settings,
                            onToggleSubtask = onToggleTask,
                            onEditSubtask = onEditTask
                        )
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                        modifier = Modifier.padding(start = 38.dp, end = 8.dp)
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
    settings: UserSettings,
    todayIso: String,
    subtasksProvider: (String) -> List<TaskEntity>,
    expandedSubtasks: Map<String, Boolean>,
    onToggleSubtasksExpand: (String, Boolean) -> Unit,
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
    val validSectionIds = remember(sections) { sections.map { it.id }.toSet() }
    val bySection = tasks.groupBy { t -> t.sectionId?.takeIf { it in validSectionIds } }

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
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (settings.showTaskCounts) {
                            Text(
                                text = colTasks.size.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 4.dp)
                            )
                        }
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
                            val subs = subtasksProvider(task.id)
                            val defaultExpanded = subs.any { !it.checked } || settings.alwaysShowCompletedSubtasks
                            val isSubExpanded = expandedSubtasks[task.id] ?: defaultExpanded
                            Column {
                                TaskRowCard(
                                    task = task,
                                    projectLabel = null,
                                    settings = settings,
                                    todayIso = todayIso,
                                    subtasks = subs,
                                    subtasksExpanded = isSubExpanded,
                                    onToggleSubtasksExpand = { onToggleSubtasksExpand(task.id, !isSubExpanded) },
                                    elevatedCard = true,
                                    onToggle = { onToggleTask(task, !task.checked) },
                                    onClick = { onEditTask(task) },
                                    moveTargets = if (columns.size > 1) columns else emptyList(),
                                    onMoveToSection = { targetSec -> onMoveTaskToSection(task.id, targetSec) }
                                )
                                if (subs.isNotEmpty() && isSubExpanded) {
                                    InlineSubtasksList(
                                        subtasks = subs,
                                        settings = settings,
                                        startIndent = 18.dp,
                                        onToggleSubtask = onToggleTask,
                                        onEditSubtask = onEditTask
                                    )
                                }
                            }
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
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f)
        )
        if (count > 0) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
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
                    text = { Text(stringResource(R.string.action_rename), style = MaterialTheme.typography.bodyMedium) },
                    onClick = {
                        menuOpen = false
                        onRename()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(R.string.action_delete),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onDelete()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableTaskRow(
    task: TaskEntity,
    projectLabel: String?,
    settings: UserSettings,
    todayIso: String,
    subtasks: List<TaskEntity>,
    subtasksExpanded: Boolean = false,
    onToggleSubtasksExpand: () -> Unit = {},
    swipeEnabled: Boolean,
    isReorderMode: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
    onToggle: () -> Unit,
    onSwipeDelete: () -> Unit,
    onClick: () -> Unit
) {
    if (!swipeEnabled) {
        TaskRowCard(
            task = task,
            projectLabel = projectLabel,
            settings = settings,
            todayIso = todayIso,
            subtasks = subtasks,
            subtasksExpanded = subtasksExpanded,
            onToggleSubtasksExpand = onToggleSubtasksExpand,
            isReorderMode = isReorderMode,
            canMoveUp = canMoveUp,
            canMoveDown = canMoveDown,
            onMoveUp = onMoveUp,
            onMoveDown = onMoveDown,
            onToggle = onToggle,
            onClick = onClick
        )
        return
    }

    val currentOnToggle by rememberUpdatedState(onToggle)
    val currentOnSwipeDelete by rememberUpdatedState(onSwipeDelete)
    val swipeScope = rememberCoroutineScope()
    val dismissState = rememberSwipeToDismissBoxState()

    SwipeToDismissBox(
        state = dismissState,
        onDismiss = { direction ->
            when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    currentOnToggle()
                    swipeScope.launch { dismissState.reset() }
                }
                SwipeToDismissBoxValue.EndToStart -> {
                    currentOnSwipeDelete()
                    swipeScope.launch { dismissState.reset() }
                }
                SwipeToDismissBoxValue.Settled -> Unit
            }
        },
        backgroundContent = {
            val dir = dismissState.dismissDirection
            val bgColor = when (dir) {
                SwipeToDismissBoxValue.StartToEnd -> PlanletColors.TodayGreen.copy(alpha = 0.22f)
                SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.errorContainer
                else -> Color.Transparent
            }
            val align = if (dir == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(bgColor)
                    .padding(horizontal = 18.dp),
                contentAlignment = align
            ) {
                if (dir == SwipeToDismissBoxValue.StartToEnd) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = PlanletColors.TodayGreen)
                } else if (dir == SwipeToDismissBoxValue.EndToStart) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    ) {
        TaskRowCard(
            task = task,
            projectLabel = projectLabel,
            settings = settings,
            todayIso = todayIso,
            subtasks = subtasks,
            subtasksExpanded = subtasksExpanded,
            onToggleSubtasksExpand = onToggleSubtasksExpand,
            onToggle = onToggle,
            onClick = onClick
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskRowCard(
    task: TaskEntity,
    projectLabel: String?,
    settings: UserSettings,
    todayIso: String = LocalDate.now().toString(),
    subtasks: List<TaskEntity>,
    subtasksExpanded: Boolean = false,
    onToggleSubtasksExpand: () -> Unit = {},
    elevatedCard: Boolean = false,
    isReorderMode: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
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
    val timeFmt = remember(settings.use24HourClock) {
        DateTimeFormatter.ofPattern(if (settings.use24HourClock) "HH:mm" else "h:mm a")
            .withZone(ZoneId.systemDefault())
    }
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    var moveMenuOpen by remember { mutableStateOf(false) }

    val cardVertPad = if (settings.slimMode) 7.dp else 11.dp
    val cardHorizPad = if (elevatedCard) 10.dp else 8.dp
    val rowBg = if (elevatedCard) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.background

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(if (elevatedCard) 10.dp else 8.dp),
        color = rowBg
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = cardHorizPad, vertical = cardVertPad),
            verticalAlignment = Alignment.Top
        ) {
            // Rounded-square checkbox matching Planlet desktop
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onToggle),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .then(
                            if (task.checked) {
                                Modifier.background(PlanletColors.TodayGreen)
                            } else {
                                Modifier.border(1.6.dp, prioColor, RoundedCornerShape(5.dp))
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (task.checked) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.width(7.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.bodyLarge,
                        textDecoration = if (task.checked && settings.strikeCompletedTasks) TextDecoration.LineThrough else null,
                        color = if (task.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    if (subtasks.isNotEmpty() && !isReorderMode) {
                        IconButton(
                            onClick = onToggleSubtasksExpand,
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = if (subtasksExpanded) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                                contentDescription = stringResource(R.string.action_toggle_subtasks),
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (task.pinned) {
                        Icon(
                            Icons.Rounded.PushPin,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (isReorderMode) {
                        IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Rounded.ArrowUpward, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Rounded.ArrowDownward, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    } else if (moveTargets.isNotEmpty() && onMoveToSection != null) {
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
                                        text = { Text(secName, style = MaterialTheme.typography.bodyMedium) },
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

                if (settings.showDescriptionPreview && task.description.isNotBlank()) {
                    if (settings.enableMarkdown) {
                        val formattedNotes = remember(task.description, linkColor, codeBg) {
                            MarkdownFormatter.format(task.description, linkColor, codeBg)
                        }
                        Text(
                            text = formattedNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = task.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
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
                                        style = MaterialTheme.typography.labelSmall,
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
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                                )
                            }
                        }

                        if (subtasks.isNotEmpty()) {
                            val doneCount = subtasks.count { it.checked }
                            Surface(
                                onClick = onToggleSubtasksExpand,
                                color = if (subtasksExpanded) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.SubdirectoryArrowRight,
                                        null,
                                        modifier = Modifier.size(11.dp),
                                        tint = if (subtasksExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "$doneCount/${subtasks.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (subtasksExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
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
                                    style = MaterialTheme.typography.labelSmall,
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
private fun InlineSubtasksList(
    subtasks: List<TaskEntity>,
    settings: UserSettings,
    startIndent: androidx.compose.ui.unit.Dp = 34.dp,
    onToggleSubtask: (TaskEntity, Boolean) -> Unit,
    onEditSubtask: (TaskEntity) -> Unit
) {
    val visibleSubtasks = if (settings.alwaysShowCompletedSubtasks || subtasks.none { !it.checked }) {
        subtasks
    } else {
        subtasks.filter { !it.checked }
    }
    if (visibleSubtasks.isEmpty()) return

    val todayIso = remember { LocalDate.now().toString() }
    val rowPad = if (settings.slimMode) 4.dp else 7.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = startIndent, end = 8.dp, bottom = 4.dp)
    ) {
        visibleSubtasks.forEach { sub ->
            val subPrioColor = when (sub.priority) {
                VtodoCodec.PRIORITY_1 -> PlanletColors.Priority1
                VtodoCodec.PRIORITY_2 -> PlanletColors.Priority2
                VtodoCodec.PRIORITY_3 -> PlanletColors.Priority3
                else -> MaterialTheme.colorScheme.outline
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onEditSubtask(sub) }
                    .padding(horizontal = 6.dp, vertical = rowPad),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .clickable { onToggleSubtask(sub, !sub.checked) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(15.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .then(
                                if (sub.checked) {
                                    Modifier.background(PlanletColors.TodayGreen)
                                } else {
                                    Modifier.border(1.4.dp, subPrioColor, RoundedCornerShape(4.dp))
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (sub.checked) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.width(7.dp))
                Text(
                    text = sub.title,
                    style = MaterialTheme.typography.bodyMedium,
                    textDecoration = if (sub.checked && settings.strikeCompletedTasks) TextDecoration.LineThrough else null,
                    color = if (sub.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!sub.dueDateIso.isNullOrBlank()) {
                    val isOverdue = !sub.checked && sub.dueDateIso < todayIso
                    val isToday = sub.dueDateIso == todayIso
                    val badgeColor = when {
                        isOverdue -> PlanletColors.OverdueRed
                        isToday -> PlanletColors.TodayGreen
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = formatDateShort(sub.dueDateIso),
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor
                    )
                }
            }
        }
    }
}

@Composable
private fun LabelsListView(
    labelCounts: Map<String, Int>,
    showCounts: Boolean,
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
                    Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    if (showCounts) {
                        Text(
                            count.toString(),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
