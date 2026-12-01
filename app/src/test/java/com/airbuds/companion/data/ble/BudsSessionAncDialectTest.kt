package com.airbuds.companion.data.ble

import com.airbuds.companion.model.AncMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ANC dialect selection for AB157x firmware, which only implements the vendor
 * `0x2100` channel.
 *
 * A single lost frame used to switch the whole session to the Airoha MMI
 * opcode, which this firmware does not implement: every later mode change
 * failed and the selector was reported as unavailable.
 */
class BudsSessionAncDialectTest {

    @Test
    fun `a transient vendor read failure keeps the vendor dialect`() = runTest {
        val executor = FakeYfyExecutor()
        val session = BudsSession(executor)
        session.handshake()

        executor.settingsReadFails = true
        val state = session.readAncState()

        assertNull(state)
        assertTrue(
            "must not probe the Airoha opcode once the vendor channel is known",
            executor.requests.none { it.commandId == RaceIds.MMI_GET_STATUS },
        )

        executor.settingsReadFails = false
        val recovered = session.readAncState()

        assertEquals(AncMode.NoiseCancelling, recovered?.mode)
    }

    @Test
    fun `the vendor write is retried once before it reports a failure`() = runTest {
        val executor = FakeYfyExecutor()
        val session = BudsSession(executor)
        session.handshake()
        executor.settingWritesFail = true

        val error = runCatching { session.setAnc(AncMode.Off) }.exceptionOrNull()

        assertTrue(error is RaceCommandTimeoutException)
        assertEquals(2, executor.settingWrites)
        assertTrue(
            "the Airoha opcode is not implemented on this firmware",
            executor.requests.none { it.commandId == RaceIds.ANC_CONTROL },
        )
    }

    @Test
    fun `an acknowledged vendor write changes the mode`() = runTest {
        val executor = FakeYfyExecutor()
        val session = BudsSession(executor)
        session.handshake()

        session.setAnc(AncMode.Transparency)

        val write = executor.requests.last { request ->
            request.commandId == YfyProtocol.COMMAND_ID &&
                (request.payload[0].toInt() and 0xFF) == YfyProtocol.SUB_SET_SETTING
        }
        assertEquals(
            listOf(0x0F, YfyProtocol.SETTING_ANC_MODE, 0, 0, 3, 0),
            write.payload.map { it.toInt() and 0xFF },
        )
        assertEquals(AncMode.Transparency, session.readAncState()?.mode)
    }

    private class FakeYfyExecutor : RaceCommandExecutor {
        val requests = mutableListOf<RaceFrame>()

        var settingsReadFails = false
        var settingWritesFail = false
        var settingWrites = 0
        private var ancMode = YfyProtocol.ancModeValue(AncMode.NoiseCancelling)

        override suspend fun execute(request: RaceFrame): RaceFrame {
            requests += request
            return when (request.commandId) {
                RaceIds.NVKEY_READ -> when (val nvkeyId = readUInt16Le(request.payload, 0)) {
                    RaceIds.NVKEY_CHIP_NAME ->
                        nvkeyResponse("AB1571AM".toByteArray(Charsets.US_ASCII))

                    RaceIds.NVKEY_DEVICE_TYPE_PRIMARY,
                    RaceIds.NVKEY_DEVICE_TYPE_FALLBACK,
                    -> nvkeyResponse(byteArrayOf(1, *ByteArray(38), 0))

                    RaceIds.NVKEY_NVDM_VERSION -> nvkeyResponse(byteArrayOf(0x0C))

                    else -> nvkeyResponse(byteArrayOf(0, 2))
                }

                RaceIds.GET_ROLE ->
                    RaceFrame(RaceType.Response, RaceIds.GET_ROLE, byteArrayOf(0, 1))

                RaceIds.GET_AVAILABLE_DESTINATIONS -> RaceFrame(
                    RaceType.Response,
                    RaceIds.GET_AVAILABLE_DESTINATIONS,
                    byteArrayOf(RaceIds.DESTINATION_TYPE_AWSPEER.toByte(), 9),
                )

                YfyProtocol.COMMAND_ID -> when (request.payload[0].toInt() and 0xFF) {
                    YfyProtocol.SUB_CHECK_DEVICE ->
                        RaceFrame(RaceType.Response, YfyProtocol.COMMAND_ID, byteArrayOf(0x09, 1))

                    YfyProtocol.SUB_GET_SETTINGS -> {
                        if (settingsReadFails) {
                            throw RaceCommandTimeoutException(YfyProtocol.COMMAND_ID, 3)
                        }
                        RaceFrame(
                            RaceType.Response,
                            YfyProtocol.COMMAND_ID,
                            settingsPayload(ancMode),
                        )
                    }

                    YfyProtocol.SUB_SET_SETTING -> {
                        settingWrites++
                        if (settingWritesFail) {
                            throw RaceCommandTimeoutException(YfyProtocol.COMMAND_ID, 3)
                        }
                        ancMode = request.payload[4].toInt() and 0xFF
                        RaceFrame(
                            RaceType.Response,
                            YfyProtocol.COMMAND_ID,
                            byteArrayOf(0x0F, request.payload[1], 1, 0, 0),
                        )
                    }

                    else -> error("Unexpected vendor sub-command")
                }

                else -> error("Unexpected command 0x${request.commandId.toString(16)}")
            }
        }

        private fun settingsPayload(ancMode: Int): ByteArray =
            ByteArray(40).also {
                it[0] = YfyProtocol.SUB_GET_SETTINGS.toByte()
                it[YfyProtocol.OFFSET_ANC_FILTER] = 1
                it[YfyProtocol.OFFSET_ANC_MODE] = ancMode.toByte()
            }
    }
}

private fun nvkeyResponse(data: ByteArray): RaceFrame {
    val payload = ByteArray(2 + data.size)
    writeUInt16Le(payload, 0, data.size)
    data.copyInto(payload, destinationOffset = 2)
    return RaceFrame(RaceType.Response, RaceIds.NVKEY_READ, payload)
}
