package io.github.skyarse.planlet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.skyarse.planlet.R
import io.github.skyarse.planlet.data.AccountEntity
import io.github.skyarse.planlet.data.AppLanguage
import io.github.skyarse.planlet.data.ProjectEntity
import io.github.skyarse.planlet.data.ThemeMode
import io.github.skyarse.planlet.data.UserSettings
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun CalDavConnectDialog(
    onDismiss: () -> Unit,
    onConnect: suspend (serverUrl: String, username: String, password: String) -> Result<AccountEntity>
) {
    var serverUrl by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isConnecting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!isConnecting) onDismiss() },
        title = { Text(stringResource(R.string.caldav_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text(stringResource(R.string.caldav_server_label)) },
                    placeholder = { Text(stringResource(R.string.caldav_server_placeholder)) },
                    singleLine = true,
                    enabled = !isConnecting,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(stringResource(R.string.caldav_user_hint)) },
                    singleLine = true,
                    enabled = !isConnecting,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.caldav_password_hint)) },
                    singleLine = true,
                    enabled = !isConnecting,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (isConnecting) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.caldav_connecting), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isConnecting && serverUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank(),
                onClick = {
                    isConnecting = true
                    errorMessage = null
                    scope.launch {
                        val res = onConnect(serverUrl, username, password)
                        isConnecting = false
                        if (res.isSuccess) {
                            onDismiss()
                        } else {
                            errorMessage = res.exceptionOrNull()?.message ?: "Connection failed"
                        }
                    }
                }
            ) {
                Text(stringResource(R.string.action_connect))
            }
        },
        dismissButton = {
            TextButton(enabled = !isConnecting, onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun ProjectDialog(
    existingProject: ProjectEntity?,
    accounts: List<AccountEntity>,
    defaultAccountId: String?,
    onDismiss: () -> Unit,
    onCreate: (accountId: String?, name: String, emoji: String, colorHex: String, description: String) -> Unit,
    onUpdate: (ProjectEntity) -> Unit
) {
    var name by remember(existingProject?.id) { mutableStateOf(existingProject?.name ?: "") }
    var emoji by remember(existingProject?.id) { mutableStateOf(existingProject?.emoji ?: "") }
    var description by remember(existingProject?.id) { mutableStateOf(existingProject?.description ?: "") }
    var selectedColor by remember(existingProject?.id) {
        mutableStateOf(existingProject?.colorHex?.takeIf { it.isNotBlank() } ?: PlanletColors.ProjectPalette.first())
    }
    var selectedAccountId by remember(existingProject?.id) {
        mutableStateOf(existingProject?.accountId ?: defaultAccountId ?: accounts.firstOrNull()?.id)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (existingProject == null) R.string.action_add_project else R.string.action_edit_project))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.project_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = emoji,
                    onValueChange = { emoji = it },
                    label = { Text(stringResource(R.string.project_emoji_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.project_desc_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    PlanletColors.ProjectPalette.forEach { hex ->
                        val c = parseColorHexOrNull(hex) ?: PlanletColors.PrimaryBlue
                        val selected = selectedColor.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(c)
                                .then(
                                    if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    else Modifier
                                )
                                .clickable { selectedColor = hex }
                        )
                    }
                }
                if (existingProject == null && accounts.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedAccountId == null,
                            onClick = { selectedAccountId = null },
                            label = { Text(stringResource(R.string.nav_local_projects)) }
                        )
                        accounts.forEach { acc ->
                            FilterChip(
                                selected = selectedAccountId == acc.id,
                                onClick = { selectedAccountId = acc.id },
                                label = { Text(acc.displayName.take(18)) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    if (existingProject != null) {
                        onUpdate(
                            existingProject.copy(
                                name = name.trim(),
                                emoji = emoji.trim(),
                                colorHex = selectedColor,
                                description = description.trim()
                            )
                        )
                    } else {
                        onCreate(selectedAccountId, name, emoji, selectedColor, description)
                    }
                    onDismiss()
                }
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
fun SectionDialog(
    initialName: String = "",
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (initialName.isBlank()) R.string.action_add_section else R.string.action_rename))
        },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.section_name_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    onSave(name.trim())
                    onDismiss()
                }
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(
    settings: UserSettings,
    accounts: List<AccountEntity>,
    onDismiss: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onSyncIntervalChange: (Int) -> Unit,
    onNotificationsChange: (Boolean) -> Unit,
    onConnectAccountClick: () -> Unit,
    onDisconnectAccount: (String) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.nav_settings), style = MaterialTheme.typography.titleMedium)

            // Theme
            Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    ThemeMode.SYSTEM to R.string.settings_theme_system,
                    ThemeMode.LIGHT to R.string.settings_theme_light,
                    ThemeMode.DARK to R.string.settings_theme_dark
                ).forEach { (mode, resId) ->
                    FilterChip(
                        selected = settings.themeMode == mode,
                        onClick = { onThemeChange(mode) },
                        label = { Text(stringResource(resId)) }
                    )
                }
            }

            // Language (updates immediately without restart)
            Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    AppLanguage.SYSTEM to R.string.settings_language_system,
                    AppLanguage.RUSSIAN to R.string.settings_language_ru,
                    AppLanguage.ENGLISH to R.string.settings_language_en
                ).forEach { (lang, resId) ->
                    FilterChip(
                        selected = settings.language == lang,
                        onClick = { onLanguageChange(lang) },
                        label = { Text(stringResource(resId)) }
                    )
                }
            }

            // Background sync interval
            Text(stringResource(R.string.settings_sync_interval), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 15, 30, 60).forEach { mins ->
                    FilterChip(
                        selected = settings.syncIntervalMinutes == mins,
                        onClick = { onSyncIntervalChange(mins) },
                        label = {
                            Text(
                                if (mins == 0) stringResource(R.string.settings_sync_off)
                                else stringResource(R.string.settings_sync_minutes, mins)
                            )
                        }
                    )
                }
            }

            // Notifications
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(stringResource(R.string.settings_notifications), style = MaterialTheme.typography.titleSmall)
                Switch(
                    checked = settings.notificationsEnabled,
                    onCheckedChange = onNotificationsChange
                )
            }

            HorizontalDivider()

            // Backup export / import
            Text(stringResource(R.string.settings_backup), style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onExportBackup()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.settings_backup_export))
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onImportBackup()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.settings_backup_import))
                }
            }

            HorizontalDivider()

            // Connected accounts
            Text(stringResource(R.string.settings_accounts), style = MaterialTheme.typography.titleSmall)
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
                            Text(acc.displayName, style = MaterialTheme.typography.bodyMedium)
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
                        IconButton(onClick = { onDisconnectAccount(acc.id) }) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = stringResource(R.string.action_disconnect),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onConnectAccountClick()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.nav_connect_caldav))
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
