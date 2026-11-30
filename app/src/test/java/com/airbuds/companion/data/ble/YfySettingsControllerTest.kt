package com.airbuds.companion.data.ble

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YfySettingsControllerTest {

    @Test
    fun `writes the game mode with its setting id`() = runTest {
        val executor = RecordingExecutor { request ->
            assertEquals("0F 0B 00 00 01 00", request.payload.toHex())
            ack(YfySettings.GAME_MODE)
        }

        YfySettingsController(executor).setGameMode(true)

        assertEquals(1, executor.calls)
    }

    @Test
    fun `writes the wind noise flag`() = runTest {
        val executor = RecordingExecutor { request ->
            assertEquals("0F 10 00 00 00 00", request.payload.toHex())
            ack(YfySettings.WIND_NOISE)
        }

        YfySettingsController(executor).setWindNoiseReduction(false)

        assertEquals(1, executor.calls)
    }

    @Test
    fun `throws when the acknowledgement is for another setting`() = runTest {
        val executor = RecordingExecutor { ack(YfySettings.WIND_NOISE) }
        val controller = YfySettingsController(executor)

        val failure = runCatching { controller.setGameMode(true) }.exceptionOrNull()

        assertTrue(failure is RaceAncException)
    }

    @Test
    fun `reads the eq preset index`() = runTest {
        val executor = RecordingExecutor {
            RaceFrame(
                RaceType.Response,
                RaceIds.EQ_GET_INDEX,
                byteArrayOf(0x00, 0x00, 0x00, 0x05),
            )
        }

        assertEquals(5, YfySettingsController(executor).readEqIndex())
    }

    @Test
    fun `returns null when the eq answer is too short`() = runTest {
        val executor = RecordingExecutor {
            RaceFrame(RaceType.Response, RaceIds.EQ_GET_INDEX, byteArrayOf(0x00))
        }

        assertNull(YfySettingsController(executor).readEqIndex())
    }

    @Test
    fun `writes the eq preset index`() = runTest {
        val executor = RecordingExecutor { request ->
            assertEquals(RaceIds.EQ_SET_INDEX, request.commandId)
            assertEquals("00 00 03", request.payload.toHex())
            RaceFrame(RaceType.Response, request.commandId, byteArrayOf(0x00, 0x00, 0x00))
        }

        YfySettingsController(executor).setEqIndex(3)

        assertEquals(1, executor.calls)
    }

    @Test
    fun `throws when the eq preset is rejected`() = runTest {
        val executor = RecordingExecutor {
            RaceFrame(RaceType.Response, RaceIds.EQ_SET_INDEX, byteArrayOf(0x00, 0x00, 0x02))
        }
        val controller = YfySettingsController(executor)

        val failure = runCatching { controller.setEqIndex(3) }.exceptionOrNull()

        assertTrue(failure is RaceAncException)
    }

    private fun ack(settingId: Int): RaceFrame = RaceFrame(
        RaceType.Response,
        YfyProtocol.COMMAND_ID,
        byteArrayOf(0x0F, settingId.toByte(), 0x01, 0x00, 0x00),
    )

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
