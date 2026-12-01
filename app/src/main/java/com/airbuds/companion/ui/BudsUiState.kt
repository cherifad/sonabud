package com.airbuds.companion.ui

import com.airbuds.companion.data.ble.ScannedDevice
import com.airbuds.companion.data.ble.YfySettingsSnapshot
import com.airbuds.companion.data.history.BatterySample
import com.airbuds.companion.data.preferences.RememberedDevice
import com.airbuds.companion.domain.model.BudsBattery
import com.airbuds.companion.domain.model.BudsConnection
import com.airbuds.companion.domain.model.BudsError
import com.airbuds.companion.model.AncMode

/** State of the product screens, driven by the BLE session. */
data class BudsUiState(
    val connection: BudsConnection = BudsConnection.Disconnected,
    val scanning: Boolean = false,
    val devices: List<ScannedDevice> = emptyList(),
    val pairedDevices: List<ScannedDevice> = emptyList(),
    val connectedDevices: List<ScannedDevice> = emptyList(),
    val rememberedDevices: List<RememberedDevice> = emptyList(),
    val bluetoothEnabled: Boolean = true,
    val deviceName: String? = null,
    val chipName: String? = null,
    val battery: BudsBattery = BudsBattery.Unknown,
    /** Rolling 24 h of battery readings for the connected device. */
    val batteryHistory: List<BatterySample> = emptyList(),
    /** When the firmware last reported the case level, null when unknown. */
    val caseUpdatedAt: Long? = null,
    val anc: AncMode = AncMode.NoiseCancelling,
    val ancAvailable: Boolean = false,
    /** The firmware kept its old mode: usually because the buds are not worn. */
    val ancChangeRejected: Boolean = false,
    val batteryLoading: Boolean = false,
    /** Both earbuds are ringing from the in-app Find Me action. */
    val findMeActive: Boolean = false,
    val settings: YfySettingsSnapshot? = null,
    val eqIndex: Int? = null,
    val error: BudsError? = null,
    val connectSheetVisible: Boolean = false,
) {
    val connected: Boolean get() = connection is BudsConnection.Ready
    /** True when the connected firmware exposes the vendor settings array. */
    val featuresAvailable: Boolean get() = connected && settings != null

    val busy: Boolean
        get() = connection is BudsConnection.Connecting ||
            connection is BudsConnection.Initializing

    /** Error to show, including a failure published by the repository. */
    val visibleError: BudsError?
        get() = error ?: (connection as? BudsConnection.Failed)?.error

    /**
     * True when the case level is only the last value the firmware sent.
     *
     * The case cannot be polled: it is reported in the `0x2100` status stream
     * when the buds talk to it. After [CASE_STALE_MS] without a report the UI
     * labels the value instead of presenting it as live.
     */
    fun caseIsStale(now: Long, thresholdMillis: Long = CASE_STALE_MS): Boolean =
        battery.casePercent != null &&
            caseUpdatedAt != null &&
            now - caseUpdatedAt >= thresholdMillis

    companion object {
        /** Ten minutes without a case report is enough to call it "last seen". */
        const val CASE_STALE_MS = 10 * 60 * 1000L
    }
}
