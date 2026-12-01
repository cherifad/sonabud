package com.airbuds.companion.data.ble

import com.airbuds.companion.model.AncMode

/**
 * Settings array exchanged with YFY firmware through `0x2100/0x0A`.
 *
 * The array is indexed by setting id: `payload[0]` is the sub-command `0x0A`
 * and `payload[id]` holds the value of setting [id]. FlyCC indexes the whole
 * frame in its own code (`bArr[7]` for in-ear), which is why those constants
 * differ by the six-byte header.
 *
 * Only the fields verified against FlyCC's read-back are exposed; the rest of
 * the array is kept opaque so a firmware change cannot corrupt other settings.
 */
data class YfySettingsSnapshot(
    val inEarDetection: Boolean,
    val voiceCommand: Boolean,
    val gameMode: Boolean,
    val windNoiseReduction: Boolean,
    val ancMode: AncMode?,
    val ancFilter: Int?,
    val eqPresetCount: Int?,
    /** 1 Off, 2 Tracked, 3 Fixed; null when the firmware does not expose it. */
    val headTracking: Int? = null,
    val conversationAwareness: Boolean = false,
) {
    companion object {
        /** Minimum payload size needed to read the wind-noise flag. */
        private const val MIN_SIZE = YfySettings.WIND_NOISE + 1

        /** Parses a `0x0A` settings payload; null when it is not one. */
        fun parse(payload: ByteArray): YfySettingsSnapshot? {
            if (!YfyProtocol.isSettingsPayload(payload)) return null
            if (payload.size < MIN_SIZE) return null
            return YfySettingsSnapshot(
                inEarDetection = payload[YfySettings.IN_EAR_DETECTION].isOn(),
                voiceCommand = payload[YfySettings.VOICE_COMMAND].isOn(),
                gameMode = payload[YfySettings.GAME_MODE].isOn(),
                windNoiseReduction = payload[YfySettings.WIND_NOISE].isOn(),
                ancMode = YfyProtocol.ancModeFromSettings(payload),
                ancFilter = YfyProtocol.ancFilterFromSettings(payload),
                eqPresetCount = (payload[YfySettings.PEQ].toInt() ushr 4)
                    .takeIf { it in 1..MAX_EQ_PRESETS },
                headTracking = if (payload.size > YfySettings.HEAD_TRACKING) {
                    (payload[YfySettings.HEAD_TRACKING].toInt() and 0xFF)
                        .takeIf { it in HEAD_TRACKING_OFF..HEAD_TRACKING_FIXED }
                } else {
                    null
                },
                conversationAwareness = payload.size > YfySettings.CONVERSATION_AWARENESS &&
                    (payload[YfySettings.CONVERSATION_AWARENESS].toInt() and 0xFF) == 1,
            )
        }

        private const val MAX_EQ_PRESETS = 15
        private const val HEAD_TRACKING_OFF = 1
        private const val HEAD_TRACKING_FIXED = 3

        private fun Byte.isOn(): Boolean = (toInt() and 0xFF) == 1
    }
}

/** Setting ids used by the vendor settings channel (payload-relative). */
object YfySettings {
    const val IN_EAR_DETECTION = 1
    const val VOICE_COMMAND = 2
    const val POPUP_SUPPRESSION = 3
    const val ANC_FILTER = 8
    const val ANC_MODE = 9
    const val PEQ = 10
    const val GAME_MODE = 11
    const val WIND_NOISE = 16
    const val HEAD_TRACKING = 20
    const val EMP_MODE = 21
    const val CONVERSATION_AWARENESS = 33
}
