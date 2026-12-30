package io.github.skyarse.planlet

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.skyarse.planlet.data.AppLanguage
import io.github.skyarse.planlet.data.ThemeMode
import io.github.skyarse.planlet.notifications.ReminderScheduler
import io.github.skyarse.planlet.ui.PlanletScreen
import io.github.skyarse.planlet.ui.PlanletTheme
import io.github.skyarse.planlet.ui.PlanletViewModel
import io.github.skyarse.planlet.util.LocaleHelper
import io.github.skyarse.planlet.widget.PlanletWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val viewModel: PlanletViewModel by viewModels()
    private val pendingTaskIdState = mutableStateOf<String?>(null)
    private val pendingQuickAddState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            consumeIntent(intent)
        }

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()
            var statusMessage by remember { mutableStateOf<String?>(null) }

            val darkTheme = when (uiState.settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK, ThemeMode.DARK_BLUE -> true
            }
            LaunchedEffect(darkTheme) {
                val style = if (darkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }

            val notifLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
                onResult = { }
            )

            val exportLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/json"),
                onResult = { uri ->
                    if (uri == null) return@rememberLauncherForActivityResult
                    scope.launch {
                        try {
                            val json = viewModel.exportBackupJson()
                            withContext(Dispatchers.IO) {
                                val stream = contentResolver.openOutputStream(uri)
                                    ?: throw IOException("Unable to open output stream")
                                stream.use { out ->
                                    out.write(json.toByteArray(Charsets.UTF_8))
                                }
                            }
                            val res = LocaleHelper.localizeContext(this@MainActivity, uiState.settings.language)
                            statusMessage = res.getString(R.string.backup_exported_toast)
                        } catch (e: Exception) {
                            val res = LocaleHelper.localizeContext(this@MainActivity, uiState.settings.language)
                            statusMessage = res.getString(R.string.backup_error_toast, e.message ?: "I/O")
                        }
                    }
                }
            )

            val importLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument(),
                onResult = { uri ->
                    if (uri == null) return@rememberLauncherForActivityResult
                    scope.launch {
                        try {
                            val json = withContext(Dispatchers.IO) {
                                val stream = contentResolver.openInputStream(uri)
                                    ?: throw IOException("Unable to open input stream")
                                stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                            }
                            val importedCount = viewModel.importBackupJson(json)
                            val res = LocaleHelper.localizeContext(this@MainActivity, uiState.settings.language)
                            statusMessage = res.getString(R.string.backup_imported_toast, importedCount)
                        } catch (e: Exception) {
                            val res = LocaleHelper.localizeContext(this@MainActivity, uiState.settings.language)
                            statusMessage = if (e is IllegalArgumentException || e is org.json.JSONException) {
                                res.getString(R.string.backup_invalid)
                            } else {
                                res.getString(R.string.backup_error_toast, e.message ?: "JSON")
                            }
                        }
                    }
                }
            )

            LocalizedContent(language = uiState.settings.language) {
                PlanletTheme(
                    themeMode = uiState.settings.themeMode,
                    useSystemAccent = uiState.settings.useSystemAccent,
                    fontScale = uiState.settings.fontScale
                ) {
                    PlanletScreen(
                        uiState = uiState,
                        openTaskIdOnLaunch = pendingTaskIdState.value,
                        onConsumedLaunchTask = { pendingTaskIdState.value = null },
                        openQuickAddOnLaunch = pendingQuickAddState.value,
                        onConsumedQuickAdd = { pendingQuickAddState.value = false },
                        externalStatusMessage = statusMessage,
                        onConsumedStatusMessage = { statusMessage = null },
                        viewModel = viewModel,
                        onRequestNotificationPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onExportBackup = {
                            exportLauncher.launch("planlet-backup-${LocalDate.now()}.json")
                        },
                        onImportBackup = {
                            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        }
                    )
                }
            }
        }
    }

    private val dateChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            viewModel.refreshCurrentDate()
            PlanletWidgetProvider.notifyDataChanged(context)
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(this, dateChanged, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStop() {
        unregisterReceiver(dateChanged)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshCurrentDate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntent(intent)
    }

    private fun consumeIntent(intent: Intent?) {
        if (intent == null) return
        val taskId = intent.getStringExtra(ReminderScheduler.EXTRA_TASK_ID)
        if (!taskId.isNullOrBlank()) {
            pendingTaskIdState.value = taskId
            intent.removeExtra(ReminderScheduler.EXTRA_TASK_ID)
        }
        if (intent.getBooleanExtra(PlanletWidgetProvider.EXTRA_QUICK_ADD, false)) {
            pendingQuickAddState.value = true
            intent.removeExtra(PlanletWidgetProvider.EXTRA_QUICK_ADD)
        }
    }
}

@Composable
private fun LocalizedContent(
    language: AppLanguage,
    content: @Composable () -> Unit
) {
    val baseContext = LocalContext.current
    val baseConfig = LocalConfiguration.current
    val localizedContext = remember(baseContext, baseConfig, language) {
        LocaleHelper.localizeContext(baseContext, language)
    }
    val localizedConfig = remember(localizedContext, baseConfig) {
        localizedContext.resources.configuration
    }
    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedConfig,
        content = content
    )
}
