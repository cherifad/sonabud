package com.airbuds.companion.data.ble

import com.airbuds.companion.model.AncMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YfyAncControllerTest {

    @Test
    fun `writes the vendor anc setting`() = runTest {
        val executor = RecordingExecutor { request ->
            assertEquals(YfyProtocol.COMMAND_ID, request.commandId)
            assertEquals(
                "0F 09 00 00 02 00",
                request.payload.toHex(),
            )
            RaceFrame(RaceType.Response, YfyProtocol.COMMAND_ID, byteArrayOf(0x0F.toByte(), 0x09.toByte(), 0x01.toByte(), 0x00.toByte(), 0x00.toByte()))
        }

        YfyAncController(executor).setMode(AncMode.NoiseCancelling)

        assertEquals(1, executor.calls)
    }

    @Test
    fun `reads the mode from the settings array`() = runTest {
        val payload = ByteArray(YfyProtocol.OFFSET_ANC_MODE + 1).also {
            it[0] = YfyProtocol.SUB_GET_SETTINGS.toByte()
            it[YfyProtocol.OFFSET_ANC_FILTER] = 0x02
            it[YfyProtocol.OFFSET_ANC_MODE] = 0x04
        }
        val executor = RecordingExecutor {
            RaceFrame(RaceType.Response, YfyProtocol.COMMAND_ID, payload)
        }

        val state = YfyAncController(executor).readState()

        assertEquals(AncMode.NoiseCancelling, state?.mode)
        assertEquals(2, state?.filter)
    }

    @Test
    fun `returns null when the answer is not a settings array`() = runTest {
        val executor = RecordingExecutor {
            RaceFrame(
                RaceType.Response,
                YfyProtocol.COMMAND_ID,
                byteArrayOf(0x0D.toByte(), 0x00.toByte(), 0x64.toByte(), 0x64.toByte(), 0x4C.toByte(), 0x85.toByte()),
            )
        }

        assertNull(YfyAncController(executor).readState())
    }

    private class RecordingExecutor(
        private val answer: suspend (RaceFrame) -> RaceFrame,
    ) : RaceCommandExecutor {
        var calls = 0
            private set

        override suspend fun execute(request: RaceFrame): RaceFrame {
            calls++
            return answer(request)
        }
    }
}
