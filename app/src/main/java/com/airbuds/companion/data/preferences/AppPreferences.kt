package com.airbuds.companion.data.preferences

import android.content.Context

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

    companion object {
        private const val PREFS = "sonabud_settings"
        private const val KEY_SHOW_POPUP = "show_popup_on_connect"
    }
}
