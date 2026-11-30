package com.airbuds.companion.data.ble

import com.airbuds.companion.model.AncMode

/**
 * Vendor ("yfy") command layer carried by RACE command `0x2100`.
 *
 * Recent Airoha TWS firmware (AB157x and the YueHu product line in general) no
 * longer implements the Airoha MMI ANC opcode `0x0E06`. Product settings are
 * read and written as one fixed byte array through this command, and the device
 * pushes state changes as `0x0D` notifications.
 *
 * Wire format (verified against FlyCC 2.0.35 and the earbuds):
 *
 * ```
 * 05 5A <len> 00 21 | 0F <settingId> 00 00 <valueLo> <valueHi>   set one setting
 * 05 5A <len> 00 21 | 0A                                        read all settings
 * 05 5B <len> 00 21 | 0A <settings bytes…>                      settings array
 * 05 5B <len> 00 21 | 0F <settingId> <status> 00 00             set ack
 * 05 5B <len> 00 21 | 0D <event> <right> <left> <case> <ear>    status push
 * ```
 *
 * See `PROTOCOL.md` §5.5.
 */
object YfyProtocol {

    const val COMMAND_ID = 0x2100

    const val SUB_CHECK_DEVICE = 0x09
    const val SUB_GET_SETTINGS = 0x0A
    const val SUB_SAVE_SETTINGS = 0x0B
    const val SUB_STATUS = 0x0D
    const val SUB_SET_SETTING = 0x0F

    /** Status event ids pushed by `0x0D`. */
    const val EVENT_STATE = 0x00
    const val EVENT_BATTERY = 0x05
    const val EVENT_LID = 0x06
    const val EVENT_GAME_MODE = 0x07
    const val EVENT_ANC_MODE = 0x08

    /** Setting ids (`libmmi1562/stage/MmiStageYfy*`, `YfyGlobalConfig`). */
    const val SETTING_ANC_FILTER = 8
    const val SETTING_ANC_MODE = 9
    const val SETTING_GAME_MODE = 11
    const val SETTING_HEAD_TRACKING = 20
    const val SETTING_EMP_MODE = 21
    const val SETTING_CONVERSATION_AWARENESS = 33

    /**
     * Offsets of the settings array returned by [SUB_GET_SETTINGS].
     *
     * FlyCC indexes the whole frame (`bArr[15]` = ANC mode), i.e. six bytes
     * before the payload; these constants are payload-relative, hence −6.
     * Verified on hardware: setting ANC on turns payload[9] from 3 to 2.
     */
    const val OFFSET_ANC_FILTER = 8
    const val OFFSET_ANC_MODE = 9
    const val OFFSET_HEAD_TRACKING = 20
    const val OFFSET_EMP_MODE = 21

    /** ANC mode values used by [SETTING_ANC_MODE]. */
    private const val ANC_OFF = 1
    private const val ANC_ON = 2
    private const val ANC_TRANSPARENCY = 3
    private const val ANC_ADAPTIVE = 4

    fun isYfyFrame(frame: RaceFrame): Boolean = frame.commandId == COMMAND_ID

    /**
     * Builds the "check device" request that identifies a YFY product.
     *
     * The project byte the real app ships is a placeholder; the device answers
     * with its own project/model and starts the status stream afterwards.
     */
    fun checkDeviceFrame(project: Int = DEFAULT_PROJECT): RaceFrame = RaceFrame(
        type = RaceType.Request,
        commandId = COMMAND_ID,
        payload = byteArrayOf(
            SUB_CHECK_DEVICE.toByte(),
            0x44,
            project.toByte(),
            0x56,
            0x49,
            0x43,
            project.toByte(),
        ),
    )

    /** True when [payload] is a check-device answer. */
    fun isCheckAnswer(payload: ByteArray): Boolean =
        payload.size >= 3 && payload[0].toInt() and 0xFF == SUB_CHECK_DEVICE

    private const val DEFAULT_PROJECT = 0x45

    private const val LID_OPEN_MASK = 0x80

    /** Builds the "read all settings" request. */
    fun getSettingsFrame(): RaceFrame = RaceFrame(
        type = RaceType.Request,
        commandId = COMMAND_ID,
        payload = byteArrayOf(SUB_GET_SETTINGS.toByte()),
    )

    /** Builds a "set one setting" request ([value] is 16-bit little-endian). */
    fun setSettingFrame(settingId: Int, value: Int): RaceFrame {
        require(settingId in 0..0xFF) { "Setting id must fit in one byte: $settingId" }
        require(value in 0..0xFFFF) { "Setting value must fit in 16 bits: $value" }
        return RaceFrame(
            type = RaceType.Request,
            commandId = COMMAND_ID,
            payload = byteArrayOf(
                SUB_SET_SETTING.toByte(),
                settingId.toByte(),
                0,
                0,
                (value and 0xFF).toByte(),
                ((value shr 8) and 0xFF).toByte(),
            ),
        )
    }

    /** Maps the domain mode to the firmware value (Adaptive has no Sonabud mode). */
    fun ancModeValue(mode: AncMode): Int = when (mode) {
        AncMode.Off -> ANC_OFF
        AncMode.NoiseCancelling -> ANC_ON
        AncMode.Transparency -> ANC_TRANSPARENCY
    }

    /**
     * Maps a firmware ANC value to the domain mode.
     *
     * Adaptive (4) is surfaced as noise cancelling: the firmware keeps adapting
     * the cancellation level, which is the closest user-visible behaviour until
     * the UI grows an explicit Adaptive entry.
     */
    fun ancModeFromValue(value: Int): AncMode? = when (value) {
        ANC_OFF -> AncMode.Off
        ANC_ON, ANC_ADAPTIVE -> AncMode.NoiseCancelling
        ANC_TRANSPARENCY -> AncMode.Transparency
        else -> null
    }

    /** True when [payload] is a settings array with an ANC byte. */
    fun isSettingsPayload(payload: ByteArray): Boolean =
        payload.size > OFFSET_ANC_MODE && payload[0].toInt() and 0xFF == SUB_GET_SETTINGS

    /** Reads the ANC mode from a settings array; null when absent/unknown. */
    fun ancModeFromSettings(payload: ByteArray): AncMode? {
        if (!isSettingsPayload(payload)) return null
        return ancModeFromValue(payload[OFFSET_ANC_MODE].toInt() and 0xFF)
    }

    /** Reads the ANC filter from a settings array; null when absent. */
    fun ancFilterFromSettings(payload: ByteArray): Int? {
        if (!isSettingsPayload(payload)) return null
        return (payload[OFFSET_ANC_FILTER].toInt() and 0xFF).takeIf { it in 1..3 }
    }

    /** True when [payload] is the acknowledgement of [settingId]. */
    fun isSetAck(payload: ByteArray, settingId: Int): Boolean =
        payload.size >= 3 &&
            payload[0].toInt() and 0xFF == SUB_SET_SETTING &&
            payload[1].toInt() and 0xFF == settingId

    /** True when [payload] is a `0x0D` status push. */
    fun isStatusPayload(payload: ByteArray): Boolean =
        payload.isNotEmpty() && payload[0].toInt() and 0xFF == SUB_STATUS

    /**
     * Case-lid state carried by a `0x0D` `EVENT_LID` push, if any.
     *
     * The state bytes are `right, left, case, flags`; bit 7 of the flags byte is
     * set while the lid is open (verified by opening and closing the case).
     */
    fun lidOpenFromStatus(payload: ByteArray): Boolean? {
        if (!isStatusPayload(payload) || payload.size < 6) return null
        if (payload[1].toInt() and 0xFF != EVENT_LID) return null
        return payload[5].toInt() and LID_OPEN_MASK != 0
    }

    /** Game-mode flag carried by a `0x0D` `EVENT_GAME_MODE` push, if any. */
    fun gameModeFromStatus(payload: ByteArray): Boolean? {
        if (!isStatusPayload(payload) || payload.size < 3) return null
        if (payload[1].toInt() and 0xFF != EVENT_GAME_MODE) return null
        return (payload[2].toInt() and 0xFF) == 1
    }

    /** ANC mode carried by a `0x0D` `EVENT_ANC_MODE` push, if any. */
    fun ancModeFromStatus(payload: ByteArray): AncMode? {
        if (!isStatusPayload(payload) || payload.size < 3) return null
        if (payload[1].toInt() and 0xFF != EVENT_ANC_MODE) return null
        return ancModeFromValue(payload[2].toInt() and 0xFF)
    }
}
