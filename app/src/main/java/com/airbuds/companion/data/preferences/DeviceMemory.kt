package com.airbuds.companion.data.preferences

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** An earbud that answered successfully before, most recent first. */
data class RememberedDevice(
    val address: String,
    val name: String?,
    val lastSeenAt: Long,
)

/** Battery levels cached for one device, with the time they were stored. */
data class CachedBattery(
    val left: Int?,
    val right: Int?,
    val case: Int?,
    val savedAt: Long,
)

/**
 * Remembers which devices answered as Airoha earbuds and which ones clearly do
 * not, plus the last device that connected successfully.
 */
class DeviceMemory(context: Context) {

    private val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val lastAddress: String?
        get() = preferences.getString(KEY_LAST_ADDRESS, null)

    val lastName: String?
        get() = preferences.getString(KEY_LAST_NAME, null)

    /**
     * Whether the app may attach to a connected device on its own.
     *
     * True by default so the first launch finds the earbuds. "Forget" turns it
     * off until the user picks a device again; otherwise the next process
     * would auto-discover the same earbuds and undo the forget.
     */
    val autoConnectEnabled: Boolean
        get() = preferences.getBoolean(KEY_AUTO_CONNECT, true)

    /** Re-enables auto-attach after the user picked a device manually. */
    fun enableAutoConnect() {
        preferences.edit().putBoolean(KEY_AUTO_CONNECT, true).apply()
    }

    fun markSupported(address: String, name: String?) {
        val previous = rememberedDevices().firstOrNull { it.address == address }
        val remembered = (
            listOf(
                RememberedDevice(
                    address = address,
                    name = name ?: previous?.name,
                    lastSeenAt = System.currentTimeMillis(),
                ),
            ) + rememberedDevices().filterNot { it.address == address }
            ).take(MAX_REMEMBERED)
        preferences.edit()
            .putString(KEY_LAST_ADDRESS, address)
            .putString(KEY_LAST_NAME, name)
            .putString(KEY_REMEMBERED, encodeRemembered(remembered))
            .putStringSet(KEY_UNSUPPORTED, unsupported() - address)
            .apply()
    }

    fun markUnsupported(address: String) {
        preferences.edit()
            .putStringSet(KEY_UNSUPPORTED, unsupported() + address)
            .putString(
                KEY_REMEMBERED,
                encodeRemembered(rememberedDevices().filterNot { it.address == address }),
            )
            .apply()
    }

    /** Earbuds that connected successfully, most recent first. */
    fun rememberedDevices(): List<RememberedDevice> {
        val raw = preferences.getString(KEY_REMEMBERED, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val address = item.optString("address").takeIf { it.isNotEmpty() } ?: continue
                    add(
                        RememberedDevice(
                            address = address,
                            name = item.optString("name").takeIf { it.isNotEmpty() },
                            lastSeenAt = item.optLong("at"),
                        ),
                    )
                }
            }.sortedByDescending { it.lastSeenAt }
        }.getOrDefault(emptyList())
    }

    private fun encodeRemembered(devices: List<RememberedDevice>): String {
        val array = JSONArray()
        devices.forEach { device ->
            array.put(
                JSONObject()
                    .put("address", device.address)
                    .put("name", device.name ?: "")
                    .put("at", device.lastSeenAt),
            )
        }
        return array.toString()
    }

    fun isUnsupported(address: String): Boolean = address in unsupported()

    /** Last known battery for [address], or null when absent or stale. */
    fun cachedBattery(address: String): CachedBattery? {
        val savedAt = preferences.getLong(batteryKey(address, "at"), 0L)
        if (savedAt == 0L) return null
        if (System.currentTimeMillis() - savedAt > CACHED_BATTERY_TTL_MS) return null
        return CachedBattery(
            left = preferences.getInt(batteryKey(address, "left"), -1).takeIf { it >= 0 },
            right = preferences.getInt(batteryKey(address, "right"), -1).takeIf { it >= 0 },
            case = preferences.getInt(batteryKey(address, "case"), -1).takeIf { it >= 0 },
            savedAt = savedAt,
        )
    }

    /** Stores the last battery so the card is populated before the first push. */
    fun saveBattery(address: String, left: Int?, right: Int?, case: Int?) {
        if (left == null && right == null && case == null) return
        preferences.edit()
            .putInt(batteryKey(address, "left"), left ?: -1)
            .putInt(batteryKey(address, "right"), right ?: -1)
            .putInt(batteryKey(address, "case"), case ?: -1)
            .putLong(batteryKey(address, "at"), System.currentTimeMillis())
            .apply()
    }

    /**
     * Drops everything remembered about [address].
     *
     * Used by "Forget device": the app must start from a clean sheet, including
     * the cached levels and a previous "unsupported" verdict.
     */
    fun forget(address: String?) {
        val editor = preferences.edit()
        if (address != null) {
            editor
                .remove(batteryKey(address, "left"))
                .remove(batteryKey(address, "right"))
                .remove(batteryKey(address, "case"))
                .remove(batteryKey(address, "at"))
            editor.putStringSet(KEY_UNSUPPORTED, unsupported() - address)
            editor.putString(
                KEY_REMEMBERED,
                encodeRemembered(rememberedDevices().filterNot { it.address == address }),
            )
        } else {
            editor.putString(KEY_REMEMBERED, encodeRemembered(emptyList()))
        }
        if (address == null || address == lastAddress) {
            editor.remove(KEY_LAST_ADDRESS).remove(KEY_LAST_NAME)
        }
        // Do not let the next launch auto-discover the same earbuds.
        editor.putBoolean(KEY_AUTO_CONNECT, false)
        editor.apply()
    }

    private fun batteryKey(address: String, field: String) = "battery_${address}_$field"

    fun unsupported(): Set<String> =
        preferences.getStringSet(KEY_UNSUPPORTED, emptySet()).orEmpty().toSet()

    companion object {
        private const val PREFS = "sonabud"
        private const val KEY_LAST_ADDRESS = "last_device_address"
        private const val KEY_LAST_NAME = "last_device_name"
        private const val KEY_UNSUPPORTED = "unsupported_devices"
        private const val KEY_AUTO_CONNECT = "auto_connect_enabled"
        private const val KEY_REMEMBERED = "remembered_devices"
        private const val MAX_REMEMBERED = 8

        /**
         * Older values are ignored: a level from the last session is only a
         * placeholder until the first read, and half a day of playback makes
         * it plainly wrong.
         */
        private const val CACHED_BATTERY_TTL_MS = 30 * 60 * 1000L
    }
}
