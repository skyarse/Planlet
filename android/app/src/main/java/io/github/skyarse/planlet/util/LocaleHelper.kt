package io.github.skyarse.planlet.util

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import io.github.skyarse.planlet.data.AppLanguage
import java.util.Locale

object LocaleHelper {
    fun localeFor(language: AppLanguage, fallback: Locale = Locale.getDefault()): Locale = when (language) {
        AppLanguage.SYSTEM -> fallback
        AppLanguage.ENGLISH -> Locale.ENGLISH
        AppLanguage.RUSSIAN -> Locale.forLanguageTag("ru")
    }

    fun localizeContext(context: Context, language: AppLanguage): Context {
        val targetLocale = when (language) {
            AppLanguage.SYSTEM -> return context
            AppLanguage.ENGLISH -> Locale.ENGLISH
            AppLanguage.RUSSIAN -> Locale.forLanguageTag("ru")
        }
        val config = Configuration(context.resources.configuration)
        config.setLocale(targetLocale)
        val resContext = context.createConfigurationContext(config)
        return object : ContextWrapper(context) {
            override fun getResources(): Resources = resContext.resources
        }
    }
}
