package com.airbuds.companion.data.ble

/**
 * Reads and writes the vendor settings exposed by [YfySettingsSnapshot].
 *
 * Writes use `0x2100/0x0F` and require the firmware acknowledgement echoing the
 * setting id; the EQ preset uses the Airoha host-audio enum (`0x0900`/`0x0901`)
 * because that is the path FlyCC uses for it.
 */
class YfySettingsController(private val executor: RaceCommandExecutor) {

    /** Reads all settings; null when the firmware does not answer with an array. */
    suspend fun read(): YfySettingsSnapshot? =
        YfySettingsSnapshot.parse(executor.execute(YfyProtocol.getSettingsFrame()).payload)

    suspend fun setInEarDetection(enabled: Boolean) =
        set(YfySettings.IN_EAR_DETECTION, enabled)

    suspend fun setGameMode(enabled: Boolean) = set(YfySettings.GAME_MODE, enabled)

    suspend fun setWindNoiseReduction(enabled: Boolean) = set(YfySettings.WIND_NOISE, enabled)

    /** 1 traffic, 2 Original, 3 meditation. */
    suspend fun setAncFilter(filter: Int) {
        require(filter in 1..3) { "Unknown ANC filter: $filter" }
        set(YfySettings.ANC_FILTER, filter)
    }

    suspend fun setConversationAwareness(enabled: Boolean) =
        set(YfySettings.CONVERSATION_AWARENESS, enabled)

    suspend fun setHeadTracking(mode: Int) {
        require(mode in HEAD_TRACKING_OFF..HEAD_TRACKING_FIXED) { "Unknown head-tracking mode: $mode" }
        set(YfySettings.HEAD_TRACKING, mode)
    }

    suspend fun setEmpMode(mode: Int) {
        require(mode >= 0) { "EMP mode must be positive: $mode" }
        set(YfySettings.EMP_MODE, mode)
    }

    /** Current EQ preset index, or null when the firmware does not answer. */
    suspend fun readEqIndex(): Int? {
        val response = executor.execute(
            RaceFrame(
                type = RaceType.Request,
                commandId = RaceIds.EQ_GET_INDEX,
                payload = byteArrayOf(0, 0),
            ),
        )
        if (response.payload.size < 4) return null
        return response.payload[3].toInt() and 0xFF
    }

    /** Selects an EQ preset by its 1-based position; throws when rejected. */
    suspend fun setEqIndex(index: Int) {
        require(index in 1..MAX_EQ_PRESETS) { "EQ index out of range: $index" }
        val response = executor.execute(
            RaceFrame(
                type = RaceType.Request,
                commandId = RaceIds.EQ_SET_INDEX,
                payload = byteArrayOf(0, 0, index.toByte()),
            ),
        )
        val status = response.payload.getOrNull(2)?.toInt()?.and(0xFF)
        if (status != 0) {
            throw RaceAncException("EQ preset rejected (status ${status ?: "missing"})")
        }
    }

    private suspend fun set(settingId: Int, enabled: Boolean) {
        set(settingId, if (enabled) 1 else 0)
    }

    private suspend fun set(settingId: Int, value: Int) {
        val response = executor.execute(YfyProtocol.setSettingFrame(settingId, value))
        if (!YfyProtocol.isSetAck(response.payload, settingId)) {
            throw RaceAncException(
                "Setting $settingId rejected: ${response.payload.toHex()}",
            )
        }
    }

    companion object {
        const val HEAD_TRACKING_OFF = 1
        const val HEAD_TRACKING_TRACKED = 2
        const val HEAD_TRACKING_FIXED = 3

        const val MAX_EQ_PRESETS = 15
    }
}
