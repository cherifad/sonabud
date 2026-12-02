package com.airbuds.companion.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.airbuds.companion.MainActivity
import com.airbuds.companion.R
import com.airbuds.companion.data.preferences.AppLocales
import com.airbuds.companion.model.AncMode
import com.airbuds.companion.overlay.BudsStateHolder
import com.airbuds.companion.ui.BudsUiState
import com.airbuds.companion.ui.labelRes

/**
 * Wi-Fi-style Quick Settings tile for the earbuds.
 *
 * The tile is a single tap target, like the system Wi-Fi tile: tapping cycles
 * the listening mode while connected, and opens the app otherwise. The subtitle
 * shows the levels and the current mode when the shade is open.
 *
 * Android tiles cannot expand into a custom panel, so the rich card stays in the
 * app/overlay; the tile is the one-tap access.
 */
class BudsTileService : TileService() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocales.wrap(newBase))
    }

    private val handler = Handler(Looper.getMainLooper())

    override fun onStartListening() {
        super.onStartListening()
        updateTile(BudsStateHolder.state.value)
    }

    override fun onClick() {
        super.onClick()
        val state = BudsStateHolder.state.value
        val applyMode = BudsStateHolder.onAncSelected
        if (state.connected && state.ancAvailable && applyMode != null) {
            val next = when (state.anc) {
                AncMode.Off -> AncMode.NoiseCancelling
                AncMode.NoiseCancelling -> AncMode.Transparency
                AncMode.Transparency -> AncMode.Adaptive
                AncMode.Adaptive -> AncMode.Off
            }
            applyMode(next)
            // Optimistic subtitle; the controller confirms the firmware state.
            updateTile(state.copy(anc = next))
            handler.postDelayed({ updateTile(BudsStateHolder.state.value) }, TILE_CONFIRM_MS)
        } else {
            openApp()
        }
    }

    private fun updateTile(state: BudsUiState) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = subtitle(state)
        }
        tile.state = if (state.connected) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_buds)
        tile.updateTile()
    }

    private fun subtitle(state: BudsUiState): String {
        if (!state.connected) return getString(R.string.tile_open_hint)
        val battery = buildList {
            state.battery.displayLeftPercent?.let { add("L $it%") }
            state.battery.displayRightPercent?.let { add("R $it%") }
        }.joinToString(" ")
        val mode = if (state.ancAvailable) getString(state.anc.labelRes()) else ""
        return listOf(battery, mode)
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this,
                    REQUEST_OPEN_APP,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private companion object {
        private const val TILE_CONFIRM_MS = 800L
        private const val REQUEST_OPEN_APP = 7
    }
}
