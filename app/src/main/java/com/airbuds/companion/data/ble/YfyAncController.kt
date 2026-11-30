package com.airbuds.companion.data.ble

import android.util.Log
import com.airbuds.companion.model.AncMode

/**
 * ANC control for firmware that answers the vendor `0x2100` command instead of
 * the Airoha MMI opcode `0x0E06`.
 *
 * Writing uses `0x0F <settingId> 00 00 <value>`; reading uses the settings array
 * returned by `0x0A`. See [YfyProtocol] and `PROTOCOL.md` §5.5.
 */
class YfyAncController(private val executor: RaceCommandExecutor) {

    /** Applies a listening mode; throws [RaceAncException] when not acknowledged. */
    suspend fun setMode(mode: AncMode) {
        val response = executor.execute(
            YfyProtocol.setSettingFrame(
                YfyProtocol.SETTING_ANC_MODE,
                YfyProtocol.ancModeValue(mode),
            ),
        )
        if (!YfyProtocol.isSetAck(response.payload, YfyProtocol.SETTING_ANC_MODE)) {
            throw RaceAncException(
                "Vendor ANC command rejected: ${response.payload.toHex()}",
            )
        }
    }

    /**
     * Reads the current mode from the settings array. Returns null when the
     * answer is not a settings array, so the caller can fall back.
     */
    suspend fun readState(): AncState? {
        val response = executor.execute(YfyProtocol.getSettingsFrame())
        val mode = YfyProtocol.ancModeFromSettings(response.payload) ?: return null
        return AncState(
            filter = YfyProtocol.ancFilterFromSettings(response.payload) ?: 0,
            gainHundredths = RaceAncController.DEFAULT_GAIN_HUNDREDTHS,
            knownMode = mode,
        )
    }
}
