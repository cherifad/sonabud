package com.airbuds.companion.data.ble

import com.airbuds.companion.model.AncMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YfySettingsTest {

    @Test
    fun `parses the verified settings array`() {
        val snapshot = YfySettingsSnapshot.parse(payload(inEar = 1, filter = 2, mode = 3, peq = 0x52, game = 1, wind = 1))

        assertEquals(true, snapshot?.inEarDetection)
        assertEquals(false, snapshot?.voiceCommand)
        assertEquals(true, snapshot?.gameMode)
        assertEquals(true, snapshot?.windNoiseReduction)
        assertEquals(AncMode.Transparency, snapshot?.ancMode)
        assertEquals(2, snapshot?.ancFilter)
        assertEquals(5, snapshot?.eqPresetCount)
    }

    @Test
    fun `reads false flags and the off mode`() {
        val snapshot = YfySettingsSnapshot.parse(payload(inEar = 0, filter = 1, mode = 1, peq = 0x10, game = 0, wind = 0))

        assertEquals(false, snapshot?.inEarDetection)
        assertEquals(false, snapshot?.gameMode)
        assertEquals(false, snapshot?.windNoiseReduction)
        assertEquals(AncMode.Off, snapshot?.ancMode)
        assertEquals(1, snapshot?.eqPresetCount)
    }

    @Test
    fun `rejects a short or foreign payload`() {
        assertNull(YfySettingsSnapshot.parse(ByteArray(4)))
        assertNull(YfySettingsSnapshot.parse(byteArrayOf(0x0D, 0, 0x64, 0x64, 0x4C, 0x85.toByte())))
    }

    @Test
    fun `parses the game mode push`() {
        assertEquals(true, YfyProtocol.gameModeFromStatus(byteArrayOf(0x0D, 0x07, 0x01)))
        assertEquals(false, YfyProtocol.gameModeFromStatus(byteArrayOf(0x0D, 0x07, 0x00)))
        assertNull(YfyProtocol.gameModeFromStatus(byteArrayOf(0x0D, 0x08, 0x02)))
    }

    @Test
    fun `parses the lid push`() {
        assertEquals(
            true,
            YfyProtocol.lidOpenFromStatus(byteArrayOf(0x0D, 0x06, 0xE4.toByte(), 0xE4.toByte(), 0x4C, 0x85.toByte())),
        )
        assertEquals(
            false,
            YfyProtocol.lidOpenFromStatus(byteArrayOf(0x0D, 0x06, 0xE4.toByte(), 0xE4.toByte(), 0x4C, 0x05)),
        )
        assertNull(
            YfyProtocol.lidOpenFromStatus(byteArrayOf(0x0D, 0x08, 0x02)),
        )
    }

    @Test
    fun `encodes the feature writes`() {
        assertEquals(
            "05 5A 08 00 00 21 0F 0B 00 00 01 00",
            RaceCodec.encode(YfyProtocol.setSettingFrame(YfySettings.GAME_MODE, 1)).toHex(),
        )
        assertEquals(
            "05 5A 08 00 00 21 0F 10 00 00 01 00",
            RaceCodec.encode(YfyProtocol.setSettingFrame(YfySettings.WIND_NOISE, 1)).toHex(),
        )
        assertEquals(
            "05 5A 08 00 00 21 0F 01 00 00 00 00",
            RaceCodec.encode(YfyProtocol.setSettingFrame(YfySettings.IN_EAR_DETECTION, 0)).toHex(),
        )
    }

    private fun payload(
        inEar: Int,
        filter: Int,
        mode: Int,
        peq: Int,
        game: Int,
        wind: Int,
    ): ByteArray = ByteArray(YfySettings.WIND_NOISE + 1).also { array ->
        array[0] = YfyProtocol.SUB_GET_SETTINGS.toByte()
        array[YfySettings.IN_EAR_DETECTION] = inEar.toByte()
        array[YfySettings.VOICE_COMMAND] = 0
        array[YfySettings.ANC_FILTER] = filter.toByte()
        array[YfySettings.ANC_MODE] = mode.toByte()
        array[YfySettings.PEQ] = peq.toByte()
        array[YfySettings.GAME_MODE] = game.toByte()
        array[YfySettings.WIND_NOISE] = wind.toByte()
    }

    @Test
    fun `flags are only true for the value one`() {
        val snapshot = YfySettingsSnapshot.parse(payload(inEar = 2, filter = 1, mode = 1, peq = 0x10, game = 2, wind = 2))

        assertEquals(false, snapshot?.inEarDetection)
        assertEquals(false, snapshot?.gameMode)
        assertTrue(snapshot?.ancMode != null)
    }
}
