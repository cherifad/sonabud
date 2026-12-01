package com.airbuds.companion.data.ble

import android.util.Log

/** Which earbud a Find Me alert targets. */
enum class FindMeTarget(val value: Int) {
    Left(0),
    Right(1),
    Both(2),
}

/** Raised when the firmware rejects a rename or a Find Me command. */
class RaceActionException(message: String) : Exception(message)

/**
 * Vendor actions that are not settings: rename and Find Me.
 *
 * Payloads were recovered from the FlyCC SDK (`MmiStageSetClassicDeviceName`,
 * `MmiStageFindMe`):
 *
 * - rename: `0x0A01` with NVKEY `0xF203` followed by the UTF-8 name;
 * - find me: `0x2C01` with `[blink, ring, target]`, where target is
 *   `0` left, `1` right, `2` both;
 * - stop: the same frame with both flags at `0`.
 *
 * Both commands answer with a one-byte status. The partner is renamed through
 * the same relay the battery reader uses, because each earbud stores its own
 * name in NVKEY.
 */
class RaceDeviceActions(private val executor: RaceCommandExecutor) {

    suspend fun rename(name: String, peerId: Int? = null) {
        val payload = renamePayload(name)
        val response = executor.execute(
            RaceFrame(
                type = RaceType.Request,
                commandId = RaceIds.NVKEY_WRITE,
                payload = payload,
            ),
        )
        requireSuccess(response, "Rename")

        if (peerId == null) return
        // The agent is the earbud that advertises, so a failed partner write
        // must not turn a successful rename into an error. Log it and move on.
        runCatching { relayName(peerId, payload) }
            .onFailure { Log.w(TAG, "Partner rename failed", it) }
    }

    suspend fun findMe(target: FindMeTarget, ring: Boolean = true, blink: Boolean = true) {
        val response = executor.execute(
            RaceFrame(
                type = RaceType.Request,
                commandId = RaceIds.FIND_ME,
                payload = findMePayload(blink = blink, ring = ring, target = target),
            ),
        )
        requireSuccess(response, "Find Me")
    }

    suspend fun stopFindMe() = findMe(FindMeTarget.Both, ring = false, blink = false)

    /**
     * Reads the name stored in NVKEY `0xF203`.
     *
     * Android caches the remote Bluetooth name until the device is
     * rediscovered, so this is the only way to tell a stored rename from an
     * optimistic one. Returns null when the answer is not a printable name.
     */
    suspend fun readName(): String? {
        val response = executor.execute(
            RaceFrame(
                type = RaceType.Request,
                commandId = RaceIds.NVKEY_READ,
                payload = byteArrayOf(
                    NVKEY_CLASSIC_NAME_LOW.toByte(),
                    NVKEY_CLASSIC_NAME_HIGH.toByte(),
                    (RaceIds.NVKEY_REQUESTED_BYTES and 0xFF).toByte(),
                    ((RaceIds.NVKEY_REQUESTED_BYTES shr 8) and 0xFF).toByte(),
                ),
            ),
        )
        val payload = response.payload
        if (payload.size < 3) return null
        val length = readUInt16Le(payload, 0)
        if (length <= 0 || NVKEY_PREFIX_SIZE + length > payload.size) return null
        val name = payload
            .copyOfRange(NVKEY_PREFIX_SIZE, NVKEY_PREFIX_SIZE + length)
            .toString(Charsets.UTF_8)
            .trim('\u0000', ' ')
        // A name is text; binary noise means this firmware keeps it elsewhere.
        if (name.isEmpty() || name.any { it.isISOControl() }) return null
        return name
    }

    private suspend fun relayName(peerId: Int, payload: ByteArray) {
        val inner = RaceFrame(
            type = RaceType.Request,
            commandId = RaceIds.NVKEY_WRITE,
            payload = payload,
        )
        val relayPayload = ByteArray(RELAY_ADDRESS_SIZE).apply {
            this[0] = RaceIds.DESTINATION_TYPE_AWSPEER.toByte()
            this[1] = peerId.toByte()
        } + RaceCodec.encode(inner)

        val response = executor.execute(
            RaceFrame(
                type = RaceType.Request,
                commandId = RaceIds.RELAY_PASS_TO_DST,
                payload = relayPayload,
            ),
        ) { frame ->
            // The relay answers with the address bytes followed by the inner
            // frame; the bare acknowledgement is two bytes longer.
            frame.payload.size >= RELAY_ADDRESS_SIZE + RaceFrame.MIN_FRAME_SIZE
        }
        if (response.payload.size < RELAY_ADDRESS_SIZE + RaceFrame.MIN_FRAME_SIZE) {
            throw RaceActionException("Partner rename answer is too short")
        }
        val innerFrame = RaceCodec.decode(
            response.payload.copyOfRange(RELAY_ADDRESS_SIZE, response.payload.size),
        )
        requireSuccess(innerFrame, "Partner rename")
    }

    private fun requireSuccess(response: RaceFrame, what: String) {
        val status = response.payload.firstOrNull()?.toInt()?.and(0xFF)
        if (status != 0) {
            throw RaceActionException("$what failed (status ${status ?: "missing"})")
        }
    }

    companion object {
        private const val TAG = "RaceDeviceActions"

        /** NVKEY holding the classic Bluetooth name, little-endian. */
        const val NVKEY_CLASSIC_NAME_LOW = 0x03
        const val NVKEY_CLASSIC_NAME_HIGH = 0xF2

        /** The firmware rejects names longer than 30 UTF-8 bytes. */
        const val MAX_NAME_BYTES = 30

        private const val RELAY_ADDRESS_SIZE = 2

        /** `0x0A00` answers `[length LE][data]`. */
        private const val NVKEY_PREFIX_SIZE = 2

        internal fun renamePayload(name: String): ByteArray {
            val bytes = name.trim().toByteArray(Charsets.UTF_8)
            require(bytes.isNotEmpty()) { "Device name must not be empty" }
            require(bytes.size <= MAX_NAME_BYTES) {
                "Device name is ${bytes.size} bytes, maximum is $MAX_NAME_BYTES"
            }
            return byteArrayOf(
                NVKEY_CLASSIC_NAME_LOW.toByte(),
                NVKEY_CLASSIC_NAME_HIGH.toByte(),
            ) + bytes
        }

        internal fun findMePayload(
            blink: Boolean,
            ring: Boolean,
            target: FindMeTarget,
        ): ByteArray = byteArrayOf(
            if (blink) 1 else 0,
            if (ring) 1 else 0,
            target.value.toByte(),
        )
    }
}
