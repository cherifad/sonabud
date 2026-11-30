package com.airbuds.companion.data.ble

import com.airbuds.companion.model.AncMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YfyProtocolTest {

    @Test
    fun `encodes a set-setting frame`() {
        val frame = YfyProtocol.setSettingFrame(YfyProtocol.SETTING_ANC_MODE, 2)

        assertEquals(
            "05 5A 08 00 00 21 0F 09 00 00 02 00",
            RaceCodec.encode(frame).toHex(),
        )
    }

    @Test
    fun `reads the settings request`() {
        val frame = YfyProtocol.getSettingsFrame()

        assertEquals(YfyProtocol.COMMAND_ID, frame.commandId)
        assertEquals("05 5A 03 00 00 21 0A", RaceCodec.encode(frame).toHex())
    }

    @Test
    fun `maps domain modes to firmware values`() {
        assertEquals(1, YfyProtocol.ancModeValue(AncMode.Off))
        assertEquals(2, YfyProtocol.ancModeValue(AncMode.NoiseCancelling))
        assertEquals(3, YfyProtocol.ancModeValue(AncMode.Transparency))
    }

    @Test
    fun `maps firmware values to domain modes`() {
        assertEquals(AncMode.Off, YfyProtocol.ancModeFromValue(1))
        assertEquals(AncMode.NoiseCancelling, YfyProtocol.ancModeFromValue(2))
        assertEquals(AncMode.Transparency, YfyProtocol.ancModeFromValue(3))
        // Adaptive is surfaced as noise cancelling until the UI has a slot for it.
        assertEquals(AncMode.NoiseCancelling, YfyProtocol.ancModeFromValue(4))
        assertNull(YfyProtocol.ancModeFromValue(9))
    }

    @Test
    fun `parses the settings array`() {
        val payload = settingsPayload(filter = 2, mode = 3)

        assertTrue(YfyProtocol.isSettingsPayload(payload))
        assertEquals(AncMode.Transparency, YfyProtocol.ancModeFromSettings(payload))
        assertEquals(2, YfyProtocol.ancFilterFromSettings(payload))
    }

    @Test
    fun `rejects a non-settings payload`() {
        val payload = byteArrayOf(0x0D.toByte(), 0x00.toByte(), 0x64.toByte(), 0x64.toByte(), 0x4C.toByte(), 0x85.toByte())

        assertFalse(YfyProtocol.isSettingsPayload(payload))
        assertNull(YfyProtocol.ancModeFromSettings(payload))
        assertNull(YfyProtocol.ancFilterFromSettings(payload))
    }

    @Test
    fun `reads the lid bit from the status flags`() {
        assertEquals(
            true,
            YfyProtocol.lidOpenFromStatus(
                byteArrayOf(0x0D.toByte(), 0x06, 0x64, 0x64, 0x4C.toByte(), 0x85.toByte()),
            ),
        )
        assertEquals(
            false,
            YfyProtocol.lidOpenFromStatus(
                byteArrayOf(0x0D.toByte(), 0x06, 0x64, 0x64, 0x4C.toByte(), 0x05),
            ),
        )
        // Another event does not carry a lid state.
        assertNull(
            YfyProtocol.lidOpenFromStatus(
                byteArrayOf(0x0D.toByte(), 0x00, 0x64, 0x64, 0x4C.toByte(), 0x85.toByte()),
            ),
        )
    }

    @Test
    fun `parses the anc status push`() {
        assertEquals(
            AncMode.NoiseCancelling,
            YfyProtocol.ancModeFromStatus(byteArrayOf(0x0D.toByte(), 0x08.toByte(), 0x02.toByte())),
        )
        assertEquals(
            AncMode.NoiseCancelling,
            YfyProtocol.ancModeFromStatus(byteArrayOf(0x0D.toByte(), 0x08.toByte(), 0x04.toByte())),
        )
        assertEquals(
            AncMode.Off,
            YfyProtocol.ancModeFromStatus(byteArrayOf(0x0D.toByte(), 0x08.toByte(), 0x01.toByte())),
        )
        assertNull(YfyProtocol.ancModeFromStatus(byteArrayOf(0x0D.toByte(), 0x00.toByte(), 0x64.toByte())))
    }

    @Test
    fun `recognises the set acknowledgement`() {
        val ack = byteArrayOf(0x0F.toByte(), 0x09.toByte(), 0x01.toByte(), 0x00.toByte(), 0x00.toByte())

        assertTrue(YfyProtocol.isSetAck(ack, YfyProtocol.SETTING_ANC_MODE))
        assertFalse(YfyProtocol.isSetAck(ack, YfyProtocol.SETTING_ANC_FILTER))
    }

    private fun settingsPayload(filter: Int, mode: Int): ByteArray =
        ByteArray(YfyProtocol.OFFSET_ANC_MODE + 1).also { payload ->
            payload[0] = YfyProtocol.SUB_GET_SETTINGS.toByte()
            payload[YfyProtocol.OFFSET_ANC_FILTER] = filter.toByte()
            payload[YfyProtocol.OFFSET_ANC_MODE] = mode.toByte()
        }
}
