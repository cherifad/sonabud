package com.airbuds.companion.data.ble

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RaceDeviceActionsTest {

    @Test
    fun `rename writes the classic name nvkey`() = runTest {
        val executor = RecordingExecutor { request ->
            assertEquals(RaceIds.NVKEY_WRITE, request.commandId)
            assertEquals("03 F2 53 6F 6E 61 62 75 64", request.payload.toHex())
            okResponse(RaceIds.NVKEY_WRITE)
        }

        RaceDeviceActions(executor).rename("  Sonabud  ")

        assertEquals(1, executor.calls)
    }

    @Test
    fun `rename rejects an empty or oversized name`() {
        assertThrows(IllegalArgumentException::class.java) {
            RaceDeviceActions.renamePayload("   ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            RaceDeviceActions.renamePayload("a".repeat(RaceDeviceActions.MAX_NAME_BYTES + 1))
        }
    }

    @Test
    fun `rename counts utf8 bytes not characters`() {
        // 15 two-byte characters fit in 30 bytes; 16 do not.
        val ok = "é".repeat(15)
        assertEquals(30, RaceDeviceActions.renamePayload(ok).size - 2)
        assertThrows(IllegalArgumentException::class.java) {
            RaceDeviceActions.renamePayload("é".repeat(16))
        }
    }

    @Test
    fun `rename relays the name to the partner`() = runTest {
        val calls = mutableListOf<RaceFrame>()
        val executor = RecordingExecutor { request ->
            calls += request
            if (request.commandId == RaceIds.RELAY_PASS_TO_DST) {
                val inner = RaceCodec.encode(okResponse(RaceIds.NVKEY_WRITE))
                RaceFrame(
                    RaceType.Response,
                    RaceIds.RELAY_PASS_TO_DST,
                    byteArrayOf(RaceIds.DESTINATION_TYPE_AWSPEER.toByte(), 7) + inner,
                )
            } else {
                okResponse(RaceIds.NVKEY_WRITE)
            }
        }

        RaceDeviceActions(executor).rename("Sonabud", peerId = 7)

        assertEquals(2, calls.size)
        val relay = calls[1]
        assertEquals(RaceIds.RELAY_PASS_TO_DST, relay.commandId)
        assertEquals(5, relay.payload[0].toInt())
        assertEquals(7, relay.payload[1].toInt())
        val inner = RaceCodec.decode(relay.payload.copyOfRange(2, relay.payload.size))
        assertEquals(RaceIds.NVKEY_WRITE, inner.commandId)
        assertArrayEquals(
            RaceDeviceActions.renamePayload("Sonabud"),
            inner.payload,
        )
    }

    @Test
    fun `find me rings both earbuds with the led`() = runTest {
        val executor = RecordingExecutor { request ->
            assertEquals(RaceIds.FIND_ME, request.commandId)
            assertEquals("01 01 02", request.payload.toHex())
            okResponse(RaceIds.FIND_ME)
        }

        RaceDeviceActions(executor).findMe(FindMeTarget.Both)

        assertEquals(1, executor.calls)
    }

    @Test
    fun `stop clears both flags`() = runTest {
        val executor = RecordingExecutor { request ->
            assertEquals("00 00 02", request.payload.toHex())
            okResponse(RaceIds.FIND_ME)
        }

        RaceDeviceActions(executor).stopFindMe()
    }

    @Test
    fun `a rejected rename surfaces the status`() = runTest {
        val executor = RecordingExecutor {
            RaceFrame(RaceType.Response, RaceIds.NVKEY_WRITE, byteArrayOf(0x02))
        }

        val failure = runCatching { RaceDeviceActions(executor).rename("Sonabud") }
            .exceptionOrNull()

        assertTrue(failure is RaceActionException)
        assertEquals("Rename failed (status 2)", failure?.message)
    }

    @Test
    fun `read name parses the nvkey reply`() = runTest {
        val name = "Sonabud Pro".toByteArray()
        val executor = RecordingExecutor { request ->
            assertEquals(RaceIds.NVKEY_READ, request.commandId)
            assertEquals("03 F2 E8 03", request.payload.toHex())
            RaceFrame(
                RaceType.Response,
                RaceIds.NVKEY_READ,
                byteArrayOf(name.size.toByte(), 0x00) + name,
            )
        }

        assertEquals("Sonabud Pro", RaceDeviceActions(executor).readName())
    }

    @Test
    fun `read name ignores binary noise`() = runTest {
        val executor = RecordingExecutor {
            RaceFrame(
                RaceType.Response,
                RaceIds.NVKEY_READ,
                byteArrayOf(0x03, 0x00, 0x01, 0x02, 0x03),
            )
        }

        assertNull(RaceDeviceActions(executor).readName())
    }

    private fun okResponse(commandId: Int) =
        RaceFrame(RaceType.Response, commandId, byteArrayOf(0x00))

    private class RecordingExecutor(
        private val answer: suspend (RaceFrame) -> RaceFrame,
    ) : RaceCommandExecutor {
        var calls = 0

        override suspend fun execute(request: RaceFrame): RaceFrame {
            calls++
            return answer(request)
        }

        override suspend fun execute(
            request: RaceFrame,
            accept: (RaceFrame) -> Boolean,
        ): RaceFrame {
            calls++
            return answer(request)
        }
    }
}
