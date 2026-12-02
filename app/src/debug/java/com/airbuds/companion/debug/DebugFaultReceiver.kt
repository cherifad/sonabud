package com.airbuds.companion.debug

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.airbuds.companion.data.ble.DebugFaults
import com.airbuds.companion.data.ble.RaceIds
import com.airbuds.companion.data.ble.YfyProtocol
import com.airbuds.companion.overlay.BudsOverlayService
import com.airbuds.companion.session.BudsController

/**
 * Debug-only fault injection for the on-device validation protocol.
 *
 * Exists only in the debug source set and is declared exported only in the
 * debug manifest. It is never part of a release build.
 *
 * Usage:
 * ```
 * adb shell am broadcast -a com.airbuds.companion.DEBUG_FAULT \
 *   -n com.airbuds.companion/.debug.DebugFaultReceiver \
 *   --es action drop_next_answer --ei command 0x2100 --ei count 3
 * ```
 */
class DebugFaultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.getStringExtra(EXTRA_ACTION)
        if (action == null) {
            Log.w(TAG, "Ignoring fault request without an action")
            return
        }
        when (action) {
            ACTION_DROP_NEXT_ANSWER -> {
                val command = intent.getIntExtra(EXTRA_COMMAND, -1)
                    .takeIf { it >= 0 }
                DebugFaults.arm(
                    commandId = command,
                    skip = intent.getIntExtra(EXTRA_SKIP, 0),
                    count = intent.getIntExtra(EXTRA_COUNT, 1),
                )
            }

            // Losing the whole write (all three queue attempts) is what used to
            // make the session fall back to the unimplemented Airoha ANC
            // opcode. The fixed session retries the vendor write once.
            ACTION_DROP_NEXT_ANC_WRITE -> DebugFaults.arm(
                commandId = YfyProtocol.COMMAND_ID,
                skip = 0,
                count = intent.getIntExtra(EXTRA_COUNT, 3),
            )

            // Drop the settings read that verifies an ANC write, after letting
            // the write acknowledgement through.
            ACTION_DROP_NEXT_ANC_READ -> DebugFaults.arm(
                commandId = YfyProtocol.COMMAND_ID,
                skip = 1,
                count = intent.getIntExtra(EXTRA_COUNT, 3),
            )

            ACTION_DROP_NEXT_BATTERY -> DebugFaults.arm(
                commandId = RaceIds.TWS_GET_BATTERY,
                skip = 0,
                count = intent.getIntExtra(EXTRA_COUNT, 3),
            )

            // README and UI previews: publish a fake connected session so the
            // popup, overlay and widget can be rendered without earbuds.
            ACTION_DEMO_SESSION -> withController(context) { it.applyDemoSession() }

            ACTION_DEMO_OVERLAY -> withController(context) { controller ->
                controller.applyDemoSession()
                BudsOverlayService.start(context)
                BudsOverlayService.show(context)
            }

            ACTION_DEMO_CLEAR -> withController(context) { controller ->
                controller.clearDemoSession()
                BudsOverlayService.hide(context)
            }

            ACTION_CLEAR -> DebugFaults.clear()

            else -> {
                Log.w(TAG, "Unknown fault action: $action")
                return
            }
        }
        Log.w(TAG, "Fault '$action' applied, armed=${DebugFaults.isArmed()}")
    }

    private fun withController(context: Context, block: (BudsController) -> Unit) {
        val application = context.applicationContext as? Application ?: return
        block(BudsController.get(application))
    }

    companion object {
        const val ACTION = "com.airbuds.companion.DEBUG_FAULT"
        const val EXTRA_ACTION = "action"
        const val EXTRA_COMMAND = "command"
        const val EXTRA_SKIP = "skip"
        const val EXTRA_COUNT = "count"

        const val ACTION_DROP_NEXT_ANSWER = "drop_next_answer"
        const val ACTION_DROP_NEXT_ANC_WRITE = "drop_next_anc_write"
        const val ACTION_DROP_NEXT_ANC_READ = "drop_next_anc_read"
        const val ACTION_DROP_NEXT_BATTERY = "drop_next_battery"
        const val ACTION_CLEAR = "clear"
        const val ACTION_DEMO_SESSION = "demo_session"
        const val ACTION_DEMO_OVERLAY = "demo_overlay"
        const val ACTION_DEMO_CLEAR = "demo_clear"

        private const val TAG = "DebugFaults"
    }
}
