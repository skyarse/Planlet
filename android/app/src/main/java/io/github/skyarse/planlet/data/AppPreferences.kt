package io.github.skyarse.planlet.data

import android.content.Context
import io.github.skyarse.planlet.caldav.VtodoCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

enum class AppLanguage(val key: String) {
    SYSTEM("system"),
    ENGLISH("en"),
    RUSSIAN("ru");

    companion object {
        fun fromKey(key: String?): AppLanguage = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

enum class HomeView(val key: String) {
    TODAY("today"),
    INBOX("inbox"),
    UPCOMING("upcoming"),
    ALL_TASKS("all");

    companion object {
        fun fromKey(key: String?): HomeView = entries.firstOrNull { it.key == key } ?: TODAY
    }
}

data class UserSettings(
    // Appearance
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useSystemAccent: Boolean = false,
    val fontScale: Float = 1.0f,
    val slimMode: Boolean = true,
    val showDescriptionPreview: Boolean = true,
    val strikeCompletedTasks: Boolean = true,
    val showTaskCounts: Boolean = true,
    val showOverdueIndicator: Boolean = true,
    val filtersListView: Boolean = false,
    val language: AppLanguage = AppLanguage.SYSTEM,

    // Behavior & Tasks
    val homeView: HomeView = HomeView.TODAY,
    val datedPagesProjectId: String = "",
    val defaultPriority: Int = VtodoCodec.PRIORITY_4,
    val newTasksAtTop: Boolean = false,
    val projectsSortAlpha: Boolean = false,
    val smartDateRecognition: Boolean = true,
    val enableMarkdown: Boolean = true,
    val keyboardAutoCorrect: Boolean = true,
    val hapticFeedbackEnabled: Boolean = true,

    // Notifications, Sync & Widget
    val syncIntervalMinutes: Int = 15,
    val notificationsEnabled: Boolean = true,
    val defaultReminderMinutes: Int? = null,
    val morningReminderForDateOnly: Boolean = false,
    val widgetFilter: String = WIDGET_FILTER_TODAY
) {
    companion object {
        const val WIDGET_FILTER_TODAY = "today"
        const val WIDGET_FILTER_ALL = "all"
    }
}

class AppPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<UserSettings> = _settings.asStateFlow()

    fun update(transform: (UserSettings) -> UserSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        writeSettings(next)
    }

    fun setThemeMode(mode: ThemeMode) = update { it.copy(themeMode = mode) }
    fun setUseSystemAccent(enabled: Boolean) = update { it.copy(useSystemAccent = enabled) }
    fun setFontScale(scale: Float) = update { it.copy(fontScale = scale.coerceIn(0.8f, 1.4f)) }
    fun setSlimMode(enabled: Boolean) = update { it.copy(slimMode = enabled) }
    fun setShowDescriptionPreview(enabled: Boolean) = update { it.copy(showDescriptionPreview = enabled) }
    fun setStrikeCompletedTasks(enabled: Boolean) = update { it.copy(strikeCompletedTasks = enabled) }
    fun setShowTaskCounts(enabled: Boolean) = update { it.copy(showTaskCounts = enabled) }
    fun setShowOverdueIndicator(enabled: Boolean) = update { it.copy(showOverdueIndicator = enabled) }
    fun setFiltersListView(enabled: Boolean) = update { it.copy(filtersListView = enabled) }
    fun setLanguage(language: AppLanguage) = update { it.copy(language = language) }

    fun setHomeView(view: HomeView) = update { it.copy(homeView = view) }
    fun setDatedPagesProjectId(projectId: String) = update { it.copy(datedPagesProjectId = projectId) }
    fun setDefaultPriority(priority: Int) = update { it.copy(defaultPriority = priority) }
    fun setNewTasksAtTop(atTop: Boolean) = update { it.copy(newTasksAtTop = atTop) }
    fun setProjectsSortAlpha(alpha: Boolean) = update { it.copy(projectsSortAlpha = alpha) }
    fun setSmartDateRecognition(enabled: Boolean) = update { it.copy(smartDateRecognition = enabled) }
    fun setEnableMarkdown(enabled: Boolean) = update { it.copy(enableMarkdown = enabled) }
    fun setKeyboardAutoCorrect(enabled: Boolean) = update { it.copy(keyboardAutoCorrect = enabled) }
    fun setHapticFeedbackEnabled(enabled: Boolean) = update { it.copy(hapticFeedbackEnabled = enabled) }

    fun setSyncIntervalMinutes(minutes: Int) = update { it.copy(syncIntervalMinutes = minutes.coerceIn(0, 240)) }
    fun setNotificationsEnabled(enabled: Boolean) = update { it.copy(notificationsEnabled = enabled) }
    fun setDefaultReminderMinutes(minutes: Int?) = update { it.copy(defaultReminderMinutes = minutes) }
    fun setMorningReminderForDateOnly(enabled: Boolean) = update { it.copy(morningReminderForDateOnly = enabled) }
    fun setWidgetFilter(filter: String) = update { it.copy(widgetFilter = filter) }

    private fun writeSettings(s: UserSettings) {
        prefs.edit()
            .putString(KEY_THEME, s.themeMode.key)
            .putBoolean(KEY_SYSTEM_ACCENT, s.useSystemAccent)
            .putFloat(KEY_FONT_SCALE, s.fontScale)
            .putBoolean(KEY_SLIM_MODE, s.slimMode)
            .putBoolean(KEY_DESC_PREVIEW, s.showDescriptionPreview)
            .putBoolean(KEY_STRIKE_COMPLETED, s.strikeCompletedTasks)
            .putBoolean(KEY_TASK_COUNTS, s.showTaskCounts)
            .putBoolean(KEY_OVERDUE_DOT, s.showOverdueIndicator)
            .putBoolean(KEY_FILTERS_LIST, s.filtersListView)
            .putString(KEY_LANGUAGE, s.language.key)
            .putString(KEY_HOME_VIEW, s.homeView.key)
            .putString(KEY_DATED_PROJECT, s.datedPagesProjectId)
            .putInt(KEY_DEFAULT_PRIORITY, s.defaultPriority)
            .putBoolean(KEY_NEW_AT_TOP, s.newTasksAtTop)
            .putBoolean(KEY_PROJECTS_ALPHA, s.projectsSortAlpha)
            .putBoolean(KEY_SMART_DATES, s.smartDateRecognition)
            .putBoolean(KEY_MARKDOWN, s.enableMarkdown)
            .putBoolean(KEY_AUTOCORRECT, s.keyboardAutoCorrect)
            .putBoolean(KEY_HAPTICS, s.hapticFeedbackEnabled)
            .putInt(KEY_SYNC_INTERVAL, s.syncIntervalMinutes)
            .putBoolean(KEY_NOTIFICATIONS, s.notificationsEnabled)
            .putInt(KEY_DEFAULT_REMINDER, s.defaultReminderMinutes ?: -1)
            .putBoolean(KEY_MORNING_REMINDER, s.morningReminderForDateOnly)
            .putString(KEY_WIDGET_FILTER, s.widgetFilter)
            .apply()
    }

    private fun readSettings(): UserSettings {
        val defRemRaw = prefs.getInt(KEY_DEFAULT_REMINDER, -1)
        return UserSettings(
            themeMode = ThemeMode.fromKey(prefs.getString(KEY_THEME, null)),
            useSystemAccent = prefs.getBoolean(KEY_SYSTEM_ACCENT, false),
            fontScale = prefs.getFloat(KEY_FONT_SCALE, 1.0f).coerceIn(0.8f, 1.4f),
            slimMode = prefs.getBoolean(KEY_SLIM_MODE, true),
            showDescriptionPreview = prefs.getBoolean(KEY_DESC_PREVIEW, true),
            strikeCompletedTasks = prefs.getBoolean(KEY_STRIKE_COMPLETED, true),
            showTaskCounts = prefs.getBoolean(KEY_TASK_COUNTS, true),
            showOverdueIndicator = prefs.getBoolean(KEY_OVERDUE_DOT, true),
            filtersListView = prefs.getBoolean(KEY_FILTERS_LIST, false),
            language = AppLanguage.fromKey(prefs.getString(KEY_LANGUAGE, null)),
            homeView = HomeView.fromKey(prefs.getString(KEY_HOME_VIEW, null)),
            datedPagesProjectId = prefs.getString(KEY_DATED_PROJECT, "") ?: "",
            defaultPriority = prefs.getInt(KEY_DEFAULT_PRIORITY, VtodoCodec.PRIORITY_4),
            newTasksAtTop = prefs.getBoolean(KEY_NEW_AT_TOP, false),
            projectsSortAlpha = prefs.getBoolean(KEY_PROJECTS_ALPHA, false),
            smartDateRecognition = prefs.getBoolean(KEY_SMART_DATES, true),
            enableMarkdown = prefs.getBoolean(KEY_MARKDOWN, true),
            keyboardAutoCorrect = prefs.getBoolean(KEY_AUTOCORRECT, true),
            hapticFeedbackEnabled = prefs.getBoolean(KEY_HAPTICS, true),
            syncIntervalMinutes = prefs.getInt(KEY_SYNC_INTERVAL, 15),
            notificationsEnabled = prefs.getBoolean(KEY_NOTIFICATIONS, true),
            defaultReminderMinutes = if (defRemRaw >= 0) defRemRaw else null,
            morningReminderForDateOnly = prefs.getBoolean(KEY_MORNING_REMINDER, false),
            widgetFilter = prefs.getString(KEY_WIDGET_FILTER, UserSettings.WIDGET_FILTER_TODAY)
                ?: UserSettings.WIDGET_FILTER_TODAY
        )
    }

    companion object {
        private const val PREFS_NAME = "planlet_settings"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_SYSTEM_ACCENT = "use_system_accent"
        private const val KEY_FONT_SCALE = "font_scale"
        private const val KEY_SLIM_MODE = "slim_mode"
        private const val KEY_DESC_PREVIEW = "description_preview"
        private const val KEY_STRIKE_COMPLETED = "strike_completed"
        private const val KEY_TASK_COUNTS = "show_task_counts"
        private const val KEY_OVERDUE_DOT = "show_overdue_indicator"
        private const val KEY_FILTERS_LIST = "filters_list_view"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_HOME_VIEW = "home_view"
        private const val KEY_DATED_PROJECT = "dated_pages_project_id"
        private const val KEY_DEFAULT_PRIORITY = "default_priority"
        private const val KEY_NEW_AT_TOP = "new_tasks_at_top"
        private const val KEY_PROJECTS_ALPHA = "projects_sort_alpha"
        private const val KEY_SMART_DATES = "smart_date_recognition"
        private const val KEY_MARKDOWN = "enable_markdown"
        private const val KEY_AUTOCORRECT = "keyboard_autocorrect"
        private const val KEY_HAPTICS = "haptic_feedback"
        private const val KEY_SYNC_INTERVAL = "sync_interval_minutes"
        private const val KEY_NOTIFICATIONS = "notifications_enabled"
        private const val KEY_DEFAULT_REMINDER = "default_reminder_minutes"
        private const val KEY_MORNING_REMINDER = "morning_reminder_date_only"
        private const val KEY_WIDGET_FILTER = "widget_filter"
    }
}
