package io.github.skyarse.planlet

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.skyarse.planlet.data.AppLanguage
import io.github.skyarse.planlet.notifications.ReminderScheduler
import io.github.skyarse.planlet.ui.PlanletScreen
import io.github.skyarse.planlet.ui.PlanletTheme
import io.github.skyarse.planlet.ui.PlanletViewModel
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val viewModel: PlanletViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initialTaskId = intent?.getStringExtra(ReminderScheduler.EXTRA_TASK_ID)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            var pendingTaskId by remember { mutableStateOf(initialTaskId) }

            val notifLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
                onResult = { /* User choice respected by ReminderReceiver */ }
            )

            LocalizedContent(language = uiState.settings.language) {
                PlanletTheme(themeMode = uiState.settings.themeMode) {
                    PlanletScreen(
                        uiState = uiState,
                        openTaskIdOnLaunch = pendingTaskId,
                        onConsumedLaunchTask = { pendingTaskId = null },
                        viewModel = viewModel,
                        onRequestNotificationPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalizedContent(
    language: AppLanguage,
    content: @Composable () -> Unit
) {
    val baseContext = LocalContext.current
    val localizedContext = remember(baseContext, language) {
        applyLanguage(baseContext, language)
    }
    val localizedConfig = remember(localizedContext) {
        localizedContext.resources.configuration
    }
    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedConfig,
        content = content
    )
}

private fun applyLanguage(context: Context, language: AppLanguage): Context {
    val targetLocale = when (language) {
        AppLanguage.SYSTEM -> return context
        AppLanguage.ENGLISH -> Locale.ENGLISH
        AppLanguage.RUSSIAN -> Locale("ru")
    }
    val config = Configuration(context.resources.configuration)
    config.setLocale(targetLocale)
    val resContext = context.createConfigurationContext(config)
    return object : ContextWrapper(context) {
        override fun getResources(): Resources = resContext.resources
    }
}
