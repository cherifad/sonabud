package com.airbuds.companion.data.ble

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Emulated earbuds for the queue: a transport that decodes what the app writes
 * and answers through the same callback the real GATT/SPP layer uses.
 *
 * Covers the YFY behaviour that broke on hardware: the firmware pushes status
 * as an unsolicited response (`0x5B`), interleaved with the answer to the
 * command that is currently pending.
 */
class RaceCommandQueueStatusTest {

    @Test
    fun `unsolicited status response is delivered as an indication`() = runTest {
        val indications = mutableListOf<RaceFrame>()
        lateinit var queue: RaceCommandQueue
        val transport = RaceTransport { bytes ->
            val request = RaceCodec.decode(bytes)
            // The device pushes a status frame before answering the request.
            queue.onFrame(
                RaceFrame(
                    RaceType.Response,
                    YfyProtocol.COMMAND_ID,
                    byteArrayOf(0x0D, 0x00, 0x64, 0x64, 0x4C, 0x85.toByte()),
                ),
            )
            queue.onFrame(
                RaceFrame(
                    RaceType.Response,
                    request.commandId,
                    byteArrayOf(0x0A, 0x01, 0x01, 0x01),
                ),
            )
        }
        queue = RaceCommandQueue(transport, onIndication = { indications += it })

        val answer = queue.execute(YfyProtocol.getSettingsFrame())

        assertEquals(0x0A, answer.payload[0].toInt())
        assertEquals(1, indications.size)
        assertTrue(YfyProtocol.isStatusPayload(indications.single().payload))
    }

    @Test
    fun `status push after a completed request still reaches the UI`() = runTest {
        val indications = mutableListOf<RaceFrame>()
        lateinit var queue: RaceCommandQueue
        val transport = RaceTransport { bytes ->
            val request = RaceCodec.decode(bytes)
            queue.onFrame(
                RaceFrame(RaceType.Response, request.commandId, byteArrayOf(0x0A)),
            )
        }
        queue = RaceCommandQueue(transport, onIndication = { indications += it })

        queue.execute(YfyProtocol.getSettingsFrame())
        queue.onFrame(
            RaceFrame(
                RaceType.Response,
                YfyProtocol.COMMAND_ID,
                byteArrayOf(0x0D, 0x08, 0x02),
            ),
        )

        val status = indications.singleOrNull()
        assertNotNull(status)
        assertEquals(com.airbuds.companion.model.AncMode.NoiseCancelling, YfyProtocol.ancModeFromStatus(status!!.payload))
    }

    @Test
    fun `a request that opts in is completed by an indication`() = runTest {
        lateinit var queue: RaceCommandQueue
        val transport = RaceTransport { bytes ->
            val request = RaceCodec.decode(bytes)
            // AB157x answers 0x0CD6 with an indication, after a one-byte ack.
            queue.onFrame(
                RaceFrame(
                    RaceType.Response,
                    request.commandId,
                    byteArrayOf(0x00),
                ),
            )
            queue.onFrame(
                RaceFrame(
                    RaceType.Indication,
                    request.commandId,
                    byteArrayOf(0x00, 0x00, 0x45),
                ),
            )
        }
        queue = RaceCommandQueue(transport)

        val answer = queue.execute(
            RaceFrame(RaceType.Request, RaceIds.TWS_GET_BATTERY, byteArrayOf(0)),
            accept = { it.payload.size >= 3 },
            acceptIndication = true,
        )

        assertEquals(RaceType.Indication, answer.type)
        assertEquals(0x45, answer.payload[2].toInt())
    }

    @Test
    fun `an indication never completes a pending request`() = runTest {
        val indications = mutableListOf<RaceFrame>()
        lateinit var queue: RaceCommandQueue
        val transport = RaceTransport {
            queue.onFrame(
                RaceFrame(
                    RaceType.Indication,
                    YfyProtocol.COMMAND_ID,
                    byteArrayOf(0x0D, 0x00, 0x64, 0x64, 0x4C, 0x85.toByte()),
                ),
            )
        }
        queue = RaceCommandQueue(transport, timeoutMillis = 100, maxAttempts = 1, onIndication = { indications += it })

        val failure = runCatching { queue.execute(YfyProtocol.getSettingsFrame()) }.exceptionOrNull()

        assertTrue(failure is RaceCommandTimeoutException)
        assertEquals(1, indications.size)
    }
}
