package com.airbuds.companion.data.ble

import android.util.Log

/**
 * Debug-only trace of the RACE traffic of the live session.
 *
 * The diagnostics screen has its own log, but it opens a second transport and
 * cannot observe the session that is actually driving the UI. This is a no-op
 * unless [enabled] is set, which the controller does for debug builds only.
 */
object RaceTrace {

    @Volatile
    var enabled: Boolean = false

    fun tx(frame: RaceFrame) {
        if (enabled) Log.d(TAG, "TX ${describe(frame)}")
    }

    fun rx(frame: RaceFrame) {
        if (enabled) Log.d(TAG, "RX ${describe(frame)}")
    }

    private fun describe(frame: RaceFrame): String =
        "type=0x%02X cmd=0x%04X len=%d %s".format(
            frame.type.value,
            frame.commandId,
            frame.payload.size,
            frame.payload.toHex(),
        )

    private const val TAG = "RaceIO"
}
