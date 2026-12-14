package io.github.skyarse.planlet.data

import android.content.Context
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

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val syncIntervalMinutes: Int = 15,
    val notificationsEnabled: Boolean = true
)

class AppPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<UserSettings> = _settings.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.key).apply()
        _settings.value = _settings.value.copy(themeMode = mode)
    }

    fun setLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.key).apply()
        _settings.value = _settings.value.copy(language = language)
    }

    fun setSyncIntervalMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(0, 240)
        prefs.edit().putInt(KEY_SYNC_INTERVAL, clamped).apply()
        _settings.value = _settings.value.copy(syncIntervalMinutes = clamped)
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFICATIONS, enabled).apply()
        _settings.value = _settings.value.copy(notificationsEnabled = enabled)
    }

    private fun readSettings(): UserSettings = UserSettings(
        themeMode = ThemeMode.fromKey(prefs.getString(KEY_THEME, null)),
        language = AppLanguage.fromKey(prefs.getString(KEY_LANGUAGE, null)),
        syncIntervalMinutes = prefs.getInt(KEY_SYNC_INTERVAL, 15),
        notificationsEnabled = prefs.getBoolean(KEY_NOTIFICATIONS, true)
    )

    companion object {
        private const val PREFS_NAME = "planlet_settings"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_SYNC_INTERVAL = "sync_interval_minutes"
        private const val KEY_NOTIFICATIONS = "notifications_enabled"
    }
}
