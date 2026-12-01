package com.airbuds.companion.data.repository

import com.airbuds.companion.data.ble.BudsSession
import com.airbuds.companion.data.ble.BudsSnapshot
import com.airbuds.companion.data.ble.GattException
import com.airbuds.companion.data.ble.RaceActionException
import com.airbuds.companion.data.ble.RaceBatteryException
import com.airbuds.companion.data.ble.RaceCommandTimeoutException
import com.airbuds.companion.data.ble.RaceInitializationException
import com.airbuds.companion.data.ble.RaceProtocolException
import com.airbuds.companion.domain.model.BudsConnection
import com.airbuds.companion.domain.model.BudsError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Product-level session state on top of [BudsSession].
 *
 * The caller owns the Android link: it connects the GATT transport, then calls
 * [attach] so the repository can run the RACE initialization and read battery.
 * [detach] is called when the link is closed.
 */
class BudsRepository(private val session: BudsSession) {

    private val _connection = MutableStateFlow<BudsConnection>(BudsConnection.Disconnected)
    val connection: StateFlow<BudsConnection> = _connection.asStateFlow()

    private val _snapshot = MutableStateFlow<BudsSnapshot?>(null)
    val snapshot: StateFlow<BudsSnapshot?> = _snapshot.asStateFlow()

    /**
     * Notes which attach the current link belongs to.
     *
     * A slow handshake or battery read can finish after the link was dropped;
     * without this check it would republish a snapshot (levels, device name)
     * for a session that no longer exists, which is how the home screen kept
     * showing a disconnected earbud.
     */
    @Volatile
    private var generation = 0L

    /** Marks the link as being established, before [attach]. */
    fun markConnecting(address: String) {
        _connection.value = BudsConnection.Connecting(address)
    }

    /**
     * Runs initialization and the first battery read on an already-connected
     * link. Failures are exposed through [connection] instead of thrown.
     */
    suspend fun attach(address: String) {
        val attempt = ++generation
        _snapshot.value = null
        _connection.value = BudsConnection.Initializing(address)
        try {
            val snapshot = session.handshake()
            if (attempt != generation) return
            _snapshot.value = snapshot
            _connection.value = BudsConnection.Ready(address)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (attempt != generation) return
            _connection.value = BudsConnection.Failed(address, error.toBudsError())
        }
    }

    /**
     * Refreshes the battery without re-running initialization.
     *
     * Returns true when at least one level came back, so the caller can tell a
     * healthy read from a firmware that stopped answering without decoding
     * "unknown" on its own.
     */
    suspend fun refreshBattery(): Boolean {
        val attempt = generation
        val current = _snapshot.value ?: return false
        val battery = session.readBattery(current.deviceInfo, current.agentIsRight)
        // The link may have gone away while the earbuds were answering.
        if (attempt != generation || _snapshot.value !== current) return false
        _snapshot.value = current.copy(battery = battery)
        return battery.isKnown
    }

    fun detach() {
        generation++
        _snapshot.value = null
        _connection.value = BudsConnection.Disconnected
    }

    /** Publishes a link-level failure before [attach] could run. */
    fun markFailed(address: String?, error: Throwable) {
        _connection.value = BudsConnection.Failed(address, error.toBudsError())
    }
}

/** Maps BLE/protocol exceptions to the product error model. */
internal fun Throwable.toBudsError(): BudsError = when (this) {
    is RaceCommandTimeoutException -> BudsError.Timeout
    is SecurityException -> BudsError.PermissionDenied
    is RaceProtocolException,
    is RaceInitializationException,
    is RaceBatteryException,
    is RaceActionException,
    -> BudsError.Protocol(message ?: javaClass.simpleName)

    is GattException -> when {
        message?.contains("disabled", ignoreCase = true) == true ->
            BudsError.BluetoothDisabled

        message?.contains("Airoha service not found", ignoreCase = true) == true ->
            BudsError.UnsupportedDevice

        else -> BudsError.Transport(message ?: "GATT failure")
    }

    else -> BudsError.Unknown(message ?: javaClass.simpleName)
}
