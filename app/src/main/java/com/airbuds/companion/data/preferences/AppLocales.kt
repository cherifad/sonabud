package com.airbuds.companion.data.preferences

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * App language override.
 *
 * Android 13+ owns the per-app locale through [LocaleManager] (the same store
 * as the system "App language" page), so the framework configures every
 * context and recreates the activity. Older releases have no such API: the
 * choice is persisted and applied by [wrap] from `attachBaseContext`.
 */
object AppLocales {

    /** Language selected right now, for the settings control. */
    fun current(context: Context): LocaleMode {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java)
                ?.applicationLocales
                ?: return LocaleMode.System
            if (locales.isEmpty) return LocaleMode.System
            return fromTag(locales.toLanguageTags())
        }
        return AppPreferences(context).localeMode
    }

    /**
     * Stores [mode] and lets the system apply it.
     *
     * Callers on API 33+ do not need to recreate the activity; the framework
     * does it. On older APIs the caller must recreate it after this call.
     */
    fun set(context: Context, mode: LocaleMode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java)?.applicationLocales =
                when (mode) {
                    LocaleMode.System -> LocaleList.getEmptyLocaleList()
                    LocaleMode.English -> LocaleList.forLanguageTags("en")
                    LocaleMode.French -> LocaleList.forLanguageTags("fr")
                }
        } else {
            AppPreferences(context).localeMode = mode
        }
    }

    /**
     * Wraps [base] with the forced locale on Android 12 and older.
     *
     * On 13+ this is a no-op: the framework already configured the context from
     * [LocaleManager], and wrapping again would fight the system setting.
     */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val locale = localeOf(AppPreferences(base).localeMode) ?: return base
        val configuration = Configuration(base.resources.configuration)
        configuration.setLocale(locale)
        return base.createConfigurationContext(configuration)
    }

    private fun localeOf(mode: LocaleMode): Locale? = when (mode) {
        LocaleMode.System -> null
        LocaleMode.English -> Locale("en")
        LocaleMode.French -> Locale("fr")
    }

    private fun fromTag(tags: String): LocaleMode = when (tags.substringBefore('-')) {
        "fr" -> LocaleMode.French
        "en" -> LocaleMode.English
        else -> LocaleMode.System
    }
}
