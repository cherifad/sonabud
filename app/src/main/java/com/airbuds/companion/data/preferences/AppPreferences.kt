package com.airbuds.companion.data.preferences

import android.content.Context

/** How the app chooses its light/dark palette. */
enum class ThemeMode { System, Light, Dark }

/** Language override; [System] follows the Android per-app language setting. */
enum class LocaleMode { System, English, French }

/** App-wide preferences that are not tied to one accessory. */
class AppPreferences(context: Context) {

    private val preferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Whether the accessory card is shown when the earbuds connect.
     *
     * Defaults to true: opening the case and seeing the levels is the reason the
     * app exists, but users who find it intrusive can turn it off.
     */
    var showPopupOnConnect: Boolean
        get() = preferences.getBoolean(KEY_SHOW_POPUP, true)
        set(value) {
            preferences.edit().putBoolean(KEY_SHOW_POPUP, value).apply()
        }

    /** System / Light / Dark; the reference design is the warm light palette. */
    var themeMode: ThemeMode
        get() = runCatching {
            ThemeMode.valueOf(preferences.getString(KEY_THEME, ThemeMode.System.name)!!)
        }.getOrDefault(ThemeMode.System)
        set(value) {
            preferences.edit().putString(KEY_THEME, value.name).apply()
        }

    /**
     * Forced app language on Android 12 and older.
     *
     * Android 13+ stores the per-app locale in [android.app.LocaleManager]
     * instead, so this value is only read on older releases.
     */
    var localeMode: LocaleMode
        get() = runCatching {
            LocaleMode.valueOf(preferences.getString(KEY_LOCALE, LocaleMode.System.name)!!)
        }.getOrDefault(LocaleMode.System)
        set(value) {
            preferences.edit().putString(KEY_LOCALE, value.name).apply()
        }

    companion object {
        private const val PREFS = "sonabud_settings"
        private const val KEY_SHOW_POPUP = "show_popup_on_connect"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_LOCALE = "locale_mode"
    }
}
