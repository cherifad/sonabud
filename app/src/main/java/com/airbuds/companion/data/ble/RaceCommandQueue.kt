package com.airbuds.companion.data.ble

import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/** Raised when no response arrived after every allowed attempt. */
class RaceCommandTimeoutException(
    val commandId: Int,
    val attempts: Int,
) : Exception(
    "RACE command 0x%04X timed out after %d attempt(s)".format(commandId, attempts),
)

/** Executes one serialized RACE command and returns its matching response. */
interface RaceCommandExecutor {
    suspend fun execute(request: RaceFrame): RaceFrame

    /**
     * Executes [request] and waits for the first response accepted by [accept].
     *
     * Some firmware answers with a one-byte acknowledgement before the real
     * payload (battery does this); frames the predicate rejects are delivered as
     * indications instead of completing the request.
     */
    suspend fun execute(request: RaceFrame, accept: (RaceFrame) -> Boolean): RaceFrame =
        execute(request)

    /**
     * Executes [request] and waits for the first frame accepted by [accept].
     *
     * [acceptIndication] is for firmware that answers a request with an
     * unsolicited-style indication (`0x5D`) instead of a response (`0x5B`).
     * AB157x firmware does this for the TWS battery read: the real answer to
     * `0x0CD6` arrives as an indication, so a queue that only completes on
     * responses never sees a level.
     */
    suspend fun execute(
        request: RaceFrame,
        accept: (RaceFrame) -> Boolean,
        acceptIndication: Boolean,
    ): RaceFrame = execute(request, accept)
}

/**
 * Serializes RACE commands and matches responses by command ID.
 *
 * The firmware expects one outstanding request at a time, so [execute] holds a
 * mutex for the whole write/wait cycle. Each attempt waits at most
 * [timeoutMillis]; after [maxAttempts] consecutive timeouts the command fails.
 *
 * [onFrame] is called by the transport (usually the GATT callback thread).
 * Indications are forwarded to [onIndication], except when the pending request
 * explicitly opted into being completed by one.
 */
class RaceCommandQueue(
    private val transport: RaceTransport,
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MS,
    private val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    private val onIndication: (RaceFrame) -> Unit = {},
) : RaceCommandExecutor {
    init {
        require(timeoutMillis > 0) { "timeoutMillis must be positive" }
        require(maxAttempts >= 1) { "maxAttempts must be at least 1" }
    }

    private val mutex = Mutex()
    private class Pending(
        val deferred: CompletableDeferred<RaceFrame>,
        val accept: (RaceFrame) -> Boolean,
        val acceptIndication: Boolean,
    )

    private val pending = ConcurrentHashMap<Int, Pending>()

    /** Sends [request] and returns the matching response, retrying on timeout. */
    override suspend fun execute(request: RaceFrame): RaceFrame =
        execute(request, accept = { true })

    override suspend fun execute(
        request: RaceFrame,
        accept: (RaceFrame) -> Boolean,
    ): RaceFrame = execute(request, accept, acceptIndication = false)

    override suspend fun execute(
        request: RaceFrame,
        accept: (RaceFrame) -> Boolean,
        acceptIndication: Boolean,
    ): RaceFrame {
        require(request.type == RaceType.Request) {
            "Only request frames can be executed, got ${request.type}"
        }

        return mutex.withLock {
            var attempts = 0
            while (attempts < maxAttempts) {
                attempts++
                val deferred = CompletableDeferred<RaceFrame>()
                pending[request.commandId] = Pending(deferred, accept, acceptIndication)
                try {
                    RaceTrace.tx(request)
                    transport.write(RaceCodec.encode(request))
                    return@withLock withTimeout(timeoutMillis) { deferred.await() }
                } catch (_: TimeoutCancellationException) {
                    // Retry until maxAttempts is reached.
                } finally {
                    if (pending[request.commandId]?.deferred === deferred) {
                        pending.remove(request.commandId)
                    }
                }
            }
            throw RaceCommandTimeoutException(request.commandId, attempts)
        }
    }

    /** Feeds one decoded frame coming from the transport. */
    fun onFrame(frame: RaceFrame) {
        RaceTrace.rx(frame)
        when (frame.type) {
            RaceType.Response -> {
                // YFY firmware pushes its status stream as unsolicited
                // responses (`0x2100/0x0D`), so a response is only an answer
                // when it matches a pending request and is not a status push.
                val pendingRequest = pending[frame.commandId]
                if (pendingRequest != null &&
                    !YfyProtocol.isStatusPayload(frame.payload) &&
                    pendingRequest.accept(frame)
                ) {
                    completeOrDrop(pendingRequest, frame)
                } else {
                    onIndication(frame)
                }
            }

            RaceType.Indication -> {
                // Most indications are unsolicited pushes. A few firmware
                // revisions answer a request with one (TWS battery on AB157x),
                // so only the requests that asked for it may be completed by an
                // indication.
                val pendingRequest = pending[frame.commandId]
                if (pendingRequest != null &&
                    pendingRequest.acceptIndication &&
                    !YfyProtocol.isStatusPayload(frame.payload) &&
                    pendingRequest.accept(frame)
                ) {
                    completeOrDrop(pendingRequest, frame)
                } else {
                    onIndication(frame)
                }
            }

            RaceType.Request, RaceType.CommandNoResponse -> Unit
        }
    }

    /**
     * Completes the request unless a debug fault swallowed this answer.
     *
     * A swallowed answer is delivered as an indication so the request times out
     * and retries, which is exactly what a lost firmware acknowledgement looks
     * like on the wire.
     */
    private fun completeOrDrop(pendingRequest: Pending, frame: RaceFrame) {
        if (DebugFaults.shouldDrop(frame.commandId)) {
            Log.w(
                TAG,
                "Debug fault: dropped answer for 0x%04X".format(frame.commandId),
            )
            onIndication(frame)
        } else {
            pendingRequest.deferred.complete(frame)
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 1_000L
        const val DEFAULT_MAX_ATTEMPTS = 3
        private const val TAG = "RaceCommandQueue"
    }
}
