package com.airbuds.companion.session

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import com.airbuds.companion.BuildConfig
import com.airbuds.companion.data.ble.ActiveRaceTransport
import com.airbuds.companion.overlay.BudsOverlayService
import com.airbuds.companion.overlay.BudsStateHolder
import com.airbuds.companion.overlay.OverlayPermission
import com.airbuds.companion.data.ble.BlePermissions
import com.airbuds.companion.data.ble.BudsSession
import com.airbuds.companion.data.ble.GattState
import com.airbuds.companion.data.ble.GattTransport
import com.airbuds.companion.data.ble.RaceCommandQueue
import com.airbuds.companion.data.ble.RaceFrame
import com.airbuds.companion.data.ble.RaceTrace
import com.airbuds.companion.data.ble.ScannedDevice
import com.airbuds.companion.data.ble.SppTransport
import com.airbuds.companion.data.ble.YfyBatteryParser
import com.airbuds.companion.data.ble.YfyProtocol
import com.airbuds.companion.data.ble.YfySettingsSnapshot
import com.airbuds.companion.data.history.BatteryHistoryStore
import com.airbuds.companion.data.history.BatterySample
import com.airbuds.companion.data.preferences.DeviceMemory
import com.airbuds.companion.data.repository.BudsRepository
import com.airbuds.companion.data.repository.toBudsError
import com.airbuds.companion.domain.model.BudsBattery
import com.airbuds.companion.domain.model.BudsConnection
import com.airbuds.companion.domain.model.BudsError
import com.airbuds.companion.model.AncMode
import com.airbuds.companion.ui.BudsUiState
import com.airbuds.companion.widget.BudsWidget
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Owns the BLE session for the whole process.
 *
 * The activity's ViewModel delegates here so the session survives the screen:
 * the overlay service holds a reference, which lets the app attach to earbuds
 * that connect while no activity exists (Android refuses to start a foreground
 * service from the background, so the service is already running).
 */
class BudsController private constructor(private val app: Application) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val gatt: GattTransport = GattTransport(
        context = app,
        onFrame = { frame: RaceFrame -> queue.onFrame(frame) },
    )
    private val spp: SppTransport = SppTransport(
        context = app,
        onFrame = { frame: RaceFrame -> queue.onFrame(frame) },
    )
    private val active = ActiveRaceTransport(gatt)
    private val queue: RaceCommandQueue =
        RaceCommandQueue(active, onIndication = ::onIndication)
    private val session = BudsSession(queue)
    private val repository = BudsRepository(session)
    private val memory = DeviceMemory(app)
    private val history = BatteryHistoryStore(app)

    private val _uiState = MutableStateFlow(BudsUiState())
    val uiState: StateFlow<BudsUiState> = _uiState.asStateFlow()

    private var scanJob: Job? = null
    private var connectJob: Job? = null
    private var lastAttemptAddress: String? = null

    /** Set when the user disconnects on purpose, so resume does not fight them. */
    private var userDisconnected = false
    private var lastAutoAttemptAt = 0L
    private var batteryPollJob: Job? = null
    private var retryJob: Job? = null
    private var ancJob: Job? = null
    private var findMeJob: Job? = null
    private var tearingDown = false

    /** Last time a battery read came back, used to refresh on foreground. */
    @Volatile
    private var lastBatteryRefreshAt = 0L

    /** Last time a history sample was stored, so polls do not flood the log. */
    @Volatile
    private var lastHistorySampleAt = 0L

    /** Read from the transport callback, written from the main thread. */
    @Volatile
    private var uiVisible = false

    /** One-shot events asking the UI to show the accessory card. */
    private val _popupRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val popupRequests: SharedFlow<Unit> = _popupRequests.asSharedFlow()

    @Volatile
    private var lidOpen = false

    init {
        // Frame-level trace for on-device validation. Debug builds only; the
        // release build compiles to a disabled no-op.
        RaceTrace.enabled = BuildConfig.DEBUG
        // The overlay service runs outside this ViewModel; publish the state and
        // wire its commands back to the session.
        scope.launch {
            _uiState.collect { state ->
                BudsStateHolder.state.value = state
                // Push, do not poll: the widget is only re-rendered when the
                // state actually changes (battery, mode, connection).
                runCatching { BudsWidget().updateAll(app) }
                    .onFailure { Log.w(TAG, "Widget update failed", it) }
            }
        }
        BudsStateHolder.onAncSelected = { mode -> setAnc(mode) }

        // The transport knows the instant a socket dies; waiting for the next
        // battery poll made the "Connected" badge linger for several seconds.
        scope.launch {
            combine(gatt.state, spp.state) { gattState, sppState ->
                if (active.delegate === spp) sppState else gattState
            }.collect { state ->
                val lost = state is GattState.Disconnected || state is GattState.Failed
                if (lost && _uiState.value.connected && !userDisconnected) {
                    Log.i(TAG, "Transport reported the link lost")
                    handleLinkLost()
                }
            }
        }

        registerLinkReceiver()
        // The session is process-wide: try to attach right away and keep
        // watching, whether or not a screen exists.
        startRetryLoop()
        scope.launch { autoReconnect() }

        scope.launch {
            repository.connection.collect { connection ->
                _uiState.update { it.copy(connection = connection) }
                if (connection is BudsConnection.Ready) {
                    Log.i(TAG, "Ready: $connection")
                    startBatteryLoading()
                    memory.markSupported(connection.address, _uiState.value.deviceName)
                    // Load the stored curve before the first sample lands, and
                    // seed the throttle so a reconnect does not duplicate the
                    // last reading.
                    val storedHistory = withContext(Dispatchers.IO) {
                        history.samples(connection.address)
                    }
                    lastHistorySampleAt = storedHistory.lastOrNull()?.at ?: 0L
                    _uiState.update { it.copy(batteryHistory = storedHistory) }
                    if (!_uiState.value.battery.isKnown) {
                        memory.cachedBattery(connection.address)?.let { cached ->
                            _uiState.update { state ->
                                state.copy(
                                    battery = state.battery.copy(
                                        leftPercent = cached.left ?: state.battery.leftPercent,
                                        rightPercent = cached.right ?: state.battery.rightPercent,
                                        casePercent = cached.case ?: state.battery.casePercent,
                                    ),
                                    // Keep the real age of the cached case value
                                    // so the "last seen" caption is honest.
                                    caseUpdatedAt = if (cached.case != null) {
                                        cached.savedAt
                                    } else {
                                        state.caseUpdatedAt
                                    },
                                )
                            }
                        }
                    }
                    ensureOverlayService()
                    showOverlayIfBackgrounded()
                    // The poll reads the levels immediately; starting it first
                    // means ANC/settings reads cannot delay the battery card.
                    startBatteryPolling()
                    // Never suspend this collector: a slow command would hold
                    // back the disconnect state for several timeouts.
                    scope.launch {
                        readAnc()
                        loadSettings()
                    }
                }
            }
        }
        scope.launch {
            repository.snapshot.collect { snapshot ->
                if (snapshot == null) return@collect
                Log.i(
                    TAG,
                    "Snapshot: chip=${snapshot.deviceInfo.chipName} " +
                        "side=${snapshot.agentIsRight} battery=${snapshot.battery}",
                )
                _uiState.update { current ->
                    current.copy(
                        batteryLoading = current.batteryLoading && !snapshot.battery.isKnown,
                        battery = BudsBattery(
                            leftPercent = snapshot.battery.leftPercent
                                ?: current.battery.leftPercent,
                            rightPercent = snapshot.battery.rightPercent
                                ?: current.battery.rightPercent,
                            casePercent = snapshot.battery.casePercent
                                ?: current.battery.casePercent,
                            agentPercent = snapshot.battery.agentPercent
                                ?: current.battery.agentPercent,
                            partnerPercent = snapshot.battery.partnerPercent
                                ?: current.battery.partnerPercent,
                        ),
                        chipName = snapshot.deviceInfo.chipName,
                    )
                }
                recordBatterySample()
            }
        }
    }

    fun showConnectSheet() {
        val connected = gatt.connectedDevices()
            .filterNot { memory.isUnsupported(it.device.address) }
        val paired = gatt.bondedDevices()
            .filterNot { memory.isUnsupported(it.device.address) }

        _uiState.update {
            it.copy(
                connectSheetVisible = true,
                error = null,
                bluetoothEnabled = gatt.isBluetoothEnabled(),
                connectedDevices = connected,
                pairedDevices = paired,
                rememberedDevices = memory.rememberedDevices(),
            )
        }
    }

    /** Re-reads the Bluetooth state and the device lists after the user enables it. */
    fun refreshBluetooth() {
        if (!_uiState.value.connectSheetVisible) return
        showConnectSheet()
    }

    fun hideConnectSheet() {
        // Dismissing the sheet ends the search too: a scan that keeps running
        // behind a closed sheet only costs battery.
        stopScan()
        _uiState.update { it.copy(connectSheetVisible = false) }
    }

    fun scan() {
        scanJob?.cancel()
        val paired = runCatching { gatt.bondedDevices() }.getOrDefault(emptyList())
        _uiState.update {
            it.copy(
                scanning = true,
                devices = emptyList(),
                pairedDevices = paired,
                error = null,
            )
        }
        scanJob = scope.launch {
            try {
                gatt.scan().collect { device ->
                    _uiState.update { current ->
                        current.copy(
                            devices = (current.devices + device)
                                .distinctBy { it.device.address }
                                .sortedByDescending { it.rssi },
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update { it.copy(error = error.toBudsError(), scanning = false) }
            } finally {
                _uiState.update { it.copy(scanning = false) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) = connect(device, silent = false)

    /** Connects a device picked from the remembered list. */
    fun connectRemembered(address: String) {
        val device = gatt.remoteDevice(address) ?: return
        connect(device)
    }

    /**
     * @param silent automatic attempt: a failure returns to "Not connected"
     * instead of surfacing an error the user did not ask for.
     */
    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice, silent: Boolean) {
        // Reading the name/bond state and opening the link both need
        // BLUETOOTH_CONNECT. A broadcast can arrive after the user revoked it,
        // and a SecurityException from a receiver would kill the process.
        if (!BlePermissions.hasConnectPermissions(app)) {
            if (!silent) _uiState.update { it.copy(error = BudsError.PermissionDenied) }
            return
        }
        stopScan()
        userDisconnected = false
        connectJob?.cancel()
        lastAttemptAddress = device.address
        // A deliberate pick starts from a clean card: showing the previous
        // device's levels while another one initializes is misleading.
        if (!silent) {
            memory.enableAutoConnect()
            clearSessionState()
            _uiState.update { it.copy(batteryLoading = true) }
        }
        _uiState.update {
            it.copy(
                deviceName = device.name ?: it.deviceName,
                connectSheetVisible = false,
                error = null,
            )
        }
        // An automatic attempt must not flash "Connecting…": the user did not
        // ask for it, and a device that went away would show it every retry.
        if (!silent) {
            repository.markConnecting(device.address)
            // Started from the foreground so the session survives the screen
            // while this device initializes.
            ensureOverlayService()
        }

        connectJob = scope.launch {
            val sppDevice = if (device.bondState == BluetoothDevice.BOND_BONDED) {
                device
            } else {
                gatt.pairedAudioDevice(device.name) ?: gatt.currentAudioDevice()
            }
            var gattUnsupported = false

            /**
             * Bonded classic earbuds answer on SPP immediately while their GATT
             * link takes the full connect timeout (and often never completes
             * because FlyCC firmware only exposes the control channel on
             * RFCOMM). Try SPP first for them, GATT for everything else.
             */
            val preferSpp = device.bondState == BluetoothDevice.BOND_BONDED &&
                device.type != BluetoothDevice.DEVICE_TYPE_LE &&
                sppDevice != null

            try {
                if (preferSpp) {
                    try {
                        active.delegate = spp
                        spp.connect(sppDevice!!)
                        Log.i(TAG, "Connected via SPP to ${sppDevice.address}")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (sppError: Exception) {
                        Log.i(TAG, "SPP failed, falling back to GATT on ${device.address}", sppError)
                        active.delegate = gatt
                        gatt.connect(device)
                        Log.i(TAG, "Connected via GATT to ${device.address}")
                    }
                } else {
                    active.delegate = gatt
                    try {
                        gatt.connect(device)
                        Log.i(TAG, "Connected via GATT to ${device.address}")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (gattError: Exception) {
                        gattUnsupported =
                            gattError.toBudsError() is BudsError.UnsupportedDevice
                        if (sppDevice == null) throw gattError
                        Log.i(
                            TAG,
                            "GATT failed, falling back to SPP on ${sppDevice.address}",
                            gattError,
                        )
                        active.delegate = spp
                        spp.connect(sppDevice)
                        Log.i(TAG, "Connected via SPP to ${sppDevice.address}")
                    }
                }
                repository.attach(device.address)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Connection to ${device.address} failed", error)
                if (gattUnsupported || error.toBudsError() is BudsError.UnsupportedDevice) {
                    memory.markUnsupported(device.address)
                }
                clearSessionState()
                if (silent) {
                    repository.detach()
                } else {
                    repository.markFailed(device.address, error)
                }
            }
        }
    }

    /**
     * Re-establishes the control link when the screen comes back.
     *
     * The phone's Bluetooth connection and the app's SPP channel are different
     * links: leaving the app can drop the channel (or the process) while the
     * earbuds stay connected to Android. Without this the user had to walk
     * through the connect sheet every time.
     */
    fun onScreenVisible() {
        uiVisible = true
        val state = _uiState.value
        // The floating card belongs to the background: do not leave it over
        // the app when the user comes back.
        if (state.connected) BudsOverlayService.hide(app)
        // Do not resurrect the foreground service just because a screen opened:
        // it would keep a "floating popup is active" notification on a fresh
        // install, or after the user deliberately disconnected.
        if (!userDisconnected &&
            (state.connected || state.busy || memory.lastAddress != null)
        ) {
            ensureOverlayService()
        }
        startRetryLoop()
        if (state.connected) {
            // The card may have been open on another app for a while: pull the
            // levels again instead of showing whatever was there before.
            val stale = System.currentTimeMillis() - lastBatteryRefreshAt > FOREGROUND_REFRESH_MS
            if (stale) refresh()
            return
        }
        if (state.busy || userDisconnected) return
        scope.launch { autoReconnect() }
    }

    /**
     * Only records that no screen is watching.
     *
     * The retry loop deliberately keeps running: the service keeps the process
     * alive so the app can attach to earbuds that connect while it is in the
     * background, which is the whole point of the foreground service.
     */
    fun onScreenHidden() {
        uiVisible = false
    }

    /**
     * Keeps the overlay service alive while connected.
     *
     * Android 12+ refuses to start a foreground service from the background, so
     * it is started here, from the foreground, and only asked to show the window
     * later.
     */
    private fun ensureOverlayService() {
        // The service is the session anchor, not just the overlay host: start it
        // even without the draw permission so the app keeps working in the
        // background.
        BudsOverlayService.start(app)
    }

    /** Shows the system overlay when the activity is not in front. */
    private fun showOverlayIfBackgrounded() {
        Log.i(TAG, "overlay request: uiVisible=$uiVisible connected=${_uiState.value.connected}")
        if (uiVisible) return
        if (!OverlayPermission.canDraw(app)) return
        // The service is already running, so this only asks for the window; a
        // plain start is allowed for an existing foreground service and avoids
        // the background-start restriction.
        BudsOverlayService.show(app)
    }

    /**
     * Keeps trying to attach while the screen is visible.
     *
     * The earbuds sleep whenever they feel like it and wake on their own (case
     * opened, audio resumed), so a single attempt at start-up is not enough:
     * the app must notice the link coming back without the user retrying.
     */
    private fun startRetryLoop() {
        if (retryJob?.isActive == true) return
        retryJob = scope.launch {
            while (true) {
                delay(RETRY_INTERVAL_MS)
                val state = _uiState.value
                if (state.connected || state.busy || userDisconnected) continue
                if (System.currentTimeMillis() - lastAutoAttemptAt < RETRY_INTERVAL_MS) continue
                autoReconnect()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun autoReconnect() {
        // "Forget" must survive a restart: do not rediscover a device the user
        // deliberately forgot until they pick one again.
        if (!memory.autoConnectEnabled) return
        // A silent attach does not publish "busy", so the profile broadcasts
        // and the retry loop could start a second one and cancel the first
        // mid-handshake. One attempt at a time.
        if (connectJob?.isActive == true) return
        val context = app
        if (!BlePermissions.hasConnectPermissions(context)) return
        val now = System.currentTimeMillis()
        if (now - lastAutoAttemptAt < AUTO_RECONNECT_COOLDOWN_MS) return
        lastAutoAttemptAt = now

        // The phone only reports a live link while the earbuds are awake. An
        // absent device must stay quiet instead of flashing "Connecting…".
        // The A2DP/HFP proxies only return audio devices; filtering again on
        // BluetoothClass dropped them when the class was not cached (null).
        val connected = gatt.connectedAudioDevices()
        Log.v(TAG, "Connected audio candidates: " +
            connected.joinToString { "${it.address}/${it.bluetoothClass?.majorDeviceClass}" })
        if (connected.isEmpty()) {
            Log.d(TAG, "No connected audio device, waiting for the system")
            return
        }

        val remembered = memory.lastAddress
        val target = when {
            // The user picked one: never fall back to another device, that
            // would undo a deliberate "forget".
            remembered != null ->
                connected.firstOrNull { it.address == remembered }
            // No choice yet: attach to a connected audio device that has not
            // already refused to speak the protocol.
            else -> connected.firstOrNull { !memory.isUnsupported(it.address) }
        }
        if (target == null) {
            Log.d(TAG, "Connected audio devices are not supported, waiting")
            return
        }
        Log.i(TAG, "Auto-reconnect to ${target.address}")
        connect(target, silent = true)
    }

    /**
     * Watches the system Bluetooth link.
     *
     * The ViewModel used to own this receiver, so the app stopped following the
     * link as soon as the activity went away. The controller lives with the
     * process and the overlay service keeps it there.
     */
    private fun registerLinkReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                val device = intent.getParcelableExtra<BluetoothDevice>(
                    BluetoothDevice.EXTRA_DEVICE,
                ) ?: return
                when (intent.action) {
                    BluetoothDevice.ACTION_ACL_CONNECTED -> onDeviceConnected(device.address)
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> onDeviceDisconnected(device.address)
                    // ACL broadcasts are not reliably delivered for automatic
                    // reconnects on every OEM; the audio profile transitions are.
                    BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                    BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                    -> {
                        val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                        if (state == BluetoothProfile.STATE_CONNECTED) {
                            onDeviceConnected(device.address)
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        }
        runCatching {
            // EXPORTED is required: ACL and audio-profile broadcasts are sent by
            // the Bluetooth stack process, not the system UID, so a NOT_EXPORTED
            // receiver never sees them. The actions are protected system
            // broadcasts, so no other app can spoof them.
            ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        }.onFailure { Log.w(TAG, "Cannot watch the system Bluetooth link", it) }
    }

    /** Retries the last address after a failed connection. */
    fun retry() {
        val address = lastAttemptAddress ?: return
        val device = gatt.remoteDevice(address) ?: return
        connect(device)
    }

    fun disconnect() {
        stopScan()
        retryJob?.cancel()
        retryJob = null
        userDisconnected = true
        connectJob?.cancel()
        connectJob = null
        teardownSession()
        _uiState.update { it.copy(error = null) }
    }

    /**
     * Applies a listening mode with the last tap winning.
     *
     * Each change used to run in its own coroutine and read the state back as
     * soon as the write was acknowledged. On firmware that refreshes its
     * settings array a moment later, that read returned the previous mode and
     * the selector visibly snapped back, or a slower earlier request
     * overwrote a newer choice.
     */
    fun setAnc(mode: AncMode) {
        if (!_uiState.value.connected) return
        Log.d(TAG, "setAnc($mode)")
        val previous = _uiState.value.anc
        ancJob?.cancel()
        _uiState.update {
            it.copy(anc = mode, error = null, ancChangeRejected = false)
        }
        ancJob = scope.launch {
            try {
                session.setAnc(mode)
                // Give the firmware a moment to publish the change: reading
                // the settings array immediately can still return the old
                // value, which made the selection look ignored.
                delay(ANC_SETTLE_MS)
                var actual = session.readAncState()?.mode
                if (actual != null && actual != mode) {
                    Log.i(TAG, "Read back $actual after writing $mode, writing again")
                    session.setAnc(mode)
                    delay(ANC_SETTLE_MS)
                    actual = session.readAncState()?.mode
                }
                val rejected = actual != null && actual != mode
                _uiState.update {
                    it.copy(
                        anc = actual ?: mode,
                        ancAvailable = true,
                        ancChangeRejected = rejected,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "setAnc($mode) failed", error)
                _uiState.update { it.copy(anc = previous, error = error.toBudsError()) }
                // Then correct it with what the firmware really has, without
                // leaving the selection on a mode that was never applied.
                val actual = session.readAncState()?.mode
                if (actual != null) {
                    _uiState.update { it.copy(anc = actual, ancAvailable = true) }
                }
            }
        }
    }

    fun setGameMode(enabled: Boolean) = updateSetting(
        optimistic = { state -> state.copy(settings = state.settings?.copy(gameMode = enabled)) },
        action = { session.setGameMode(enabled) },
    )

    fun setWindNoiseReduction(enabled: Boolean) = updateSetting(
        optimistic = { state ->
            state.copy(settings = state.settings?.copy(windNoiseReduction = enabled))
        },
        action = { session.setWindNoiseReduction(enabled) },
    )

    fun setInEarDetection(enabled: Boolean) = updateSetting(
        optimistic = { state ->
            state.copy(settings = state.settings?.copy(inEarDetection = enabled))
        },
        action = { session.setInEarDetection(enabled) },
    )

    fun setAncFilter(filter: Int) = updateSetting(
        optimistic = { state ->
            state.copy(settings = state.settings?.copy(ancFilter = filter))
        },
        action = { session.setAncFilter(filter) },
    )

    fun setHeadTracking(mode: Int) = updateSetting(
        optimistic = { state ->
            state.copy(settings = state.settings?.copy(headTracking = mode))
        },
        action = { session.setHeadTracking(mode) },
    )

    fun setConversationAwareness(enabled: Boolean) = updateSetting(
        optimistic = { state ->
            state.copy(settings = state.settings?.copy(conversationAwareness = enabled))
        },
        action = { session.setConversationAwareness(enabled) },
    )

    fun setEqPreset(index: Int) {
        val before = _uiState.value.eqIndex
        _uiState.update { it.copy(eqIndex = index, error = null) }
        scope.launch {
            try {
                session.setEqIndex(index)
                _uiState.update { it.copy(eqIndex = session.readEqIndex() ?: index) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update { it.copy(eqIndex = before, error = error.toBudsError()) }
            }
        }
    }

    /**
     * Renames the earbuds and mirrors the name in the app.
     *
     * The firmware stores the classic name in NVKEY `0xF203`; the partner is
     * renamed through the relay when a peer exists. Android keeps its own
     * cached Bluetooth name until the pair reconnects, so the UI uses the value
     * written here instead of asking the adapter.
     */
    fun renameDevice(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val peerId = repository.snapshot.value?.deviceInfo?.peerId
        _uiState.update { it.copy(error = null) }
        scope.launch {
            try {
                session.renameDevice(trimmed, peerId)
                // Android keeps its cached Bluetooth name, so show what the
                // firmware actually stored rather than what was typed.
                val stored = runCatching { session.readDeviceName() }.getOrNull()
                if (stored != null && stored != trimmed) {
                    Log.w(TAG, "Firmware kept the name '$stored' after rename")
                }
                val applied = stored ?: trimmed
                val address = (repository.connection.value as? BudsConnection.Ready)?.address
                    ?: memory.lastAddress
                if (address != null) memory.markSupported(address, applied)
                _uiState.update {
                    it.copy(
                        deviceName = applied,
                        // Keep the remembered list in sync with the new name.
                        rememberedDevices = memory.rememberedDevices(),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Rename failed", error)
                _uiState.update { it.copy(error = error.toBudsError()) }
            }
        }
    }

    /** Rings both earbuds, or stops them when they are already ringing. */
    fun toggleFindMe() {
        if (_uiState.value.findMeActive) {
            stopFindMe()
        } else {
            startFindMe()
        }
    }

    fun stopFindMe() {
        findMeJob?.cancel()
        findMeJob = null
        if (!_uiState.value.connected) {
            _uiState.update { it.copy(findMeActive = false) }
            return
        }
        _uiState.update { it.copy(findMeActive = false) }
        scope.launch {
            try {
                session.setFindMe(ring = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Stop Find Me failed", error)
            }
        }
    }

    private fun startFindMe() {
        if (!_uiState.value.connected) return
        _uiState.update { it.copy(findMeActive = true, error = null) }
        scope.launch {
            try {
                session.setFindMe(ring = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Find Me failed", error)
                _uiState.update {
                    it.copy(findMeActive = false, error = error.toBudsError())
                }
            }
        }
        // The firmware rings until told to stop; a forgotten alert would drain
        // the buds, so the app silences them after a minute on its own.
        findMeJob?.cancel()
        findMeJob = scope.launch {
            delay(FIND_ME_TIMEOUT_MS)
            stopFindMe()
        }
    }

    /**
     * The phone connected the earbuds (case opened, or the OS reconnected).
     *
     * Opening the control channel is the app's job, so react to the system
     * event instead of waiting for a poll to notice.
     */
    fun onDeviceConnected(address: String) {
        if (userDisconnected) return
        if (!memory.autoConnectEnabled) return
        val remembered = memory.lastAddress
        // With no choice yet, try any audio device that has not refused the
        // protocol: the app must recognise compatible earbuds on its own.
        if (remembered != null) {
            if (address != remembered) return
        } else if (memory.isUnsupported(address)) {
            return
        }
        if (_uiState.value.connected || _uiState.value.busy) return
        // ACL, A2DP and HFP each report the same connection: coalesce them into
        // one attach instead of cancelling and restarting the SPP handshake.
        if (connectJob?.isActive == true) return
        Log.i(TAG, "System link up, attaching to $address")
        gatt.remoteDevice(address)?.let { connect(it, silent = true) }
    }

    /** The phone dropped the earbuds; drop the control channel with them. */
    fun onDeviceDisconnected(address: String) {
        // Match the attached device as well as the remembered one: a session
        // that was established before the device was remembered must not keep
        // showing "Connected" and its old levels.
        if (address != memory.lastAddress && address != lastAttemptAddress) return
        if (!_uiState.value.connected && !_uiState.value.busy) return
        Log.i(TAG, "System link down for $address")
        connectJob?.cancel()
        connectJob = null
        teardownSession()
    }

    /**
     * Drops everything that belonged to the session.
     *
     * Every way of losing the link (user disconnect, system broadcast, dead
     * transport, battery poll) goes through here so the home screen, the popup
     * and the overlay never keep the previous device's name, levels, noise mode
     * or feature switches.
     *
     * @param stopOverlay stops the foreground service too. A user disconnect or
     * a system link loss does; a transport hiccup keeps the service because it
     * is what lets the app attach again in the background.
     */
    private fun teardownSession(stopOverlay: Boolean = true) {
        // Closing a transport publishes Disconnected, which can re-enter here
        // before the connection flow has processed the detach.
        if (tearingDown) return
        tearingDown = true
        try {
            batteryPollJob?.cancel()
            batteryPollJob = null
            ancJob?.cancel()
            ancJob = null
            findMeJob?.cancel()
            findMeJob = null
            lastBatteryRefreshAt = 0L
            // Detach first: closing the transports publishes Disconnected and
            // the transport collector must see that the session is gone.
            repository.detach()
            gatt.close()
            spp.close()
            lidOpen = false
            clearSessionState()
            if (stopOverlay) BudsOverlayService.stop(app)
        } finally {
            tearingDown = false
        }
    }

    /** Resets the per-device fields without touching the connection state. */
    private fun clearSessionState() {
        _uiState.update {
            it.copy(
                deviceName = null,
                chipName = null,
                battery = BudsBattery.Unknown,
                batteryLoading = false,
                batteryHistory = emptyList(),
                findMeActive = false,
                caseUpdatedAt = null,
                ancAvailable = false,
                ancChangeRejected = false,
                settings = null,
                eqIndex = null,
            )
        }
    }

    /** A transport or poll reported that the control link is gone. */
    private fun handleLinkLost() {
        if (userDisconnected) return
        if (!_uiState.value.connected && !_uiState.value.busy) return
        Log.i(TAG, "Session link lost")
        teardownSession(stopOverlay = false)
    }

    /** Forgets the remembered earbuds and drops the current link. */
    fun forgetDevice() {
        val address = lastAttemptAddress ?: memory.lastAddress
        memory.forget(address)
        if (address != null) {
            scope.launch(Dispatchers.IO) { history.clear(address) }
        }
        disconnect()
        _uiState.update { it.copy(deviceName = null, chipName = null) }
    }

    fun hideError() {
        _uiState.update { it.copy(error = null) }
    }

    /**
     * Debug-only: publishes a plausible connected session.
     *
     * Used by the preview broadcast and the README screenshots so the popup,
     * overlay, notification and widget can be rendered on an emulator without
     * earbuds. The guard keeps it inert in release builds.
     */
    fun applyDemoSession() {
        if (!BuildConfig.DEBUG) return
        _uiState.value = BudsUiState(
            connection = BudsConnection.Ready(DEMO_ADDRESS),
            deviceName = DEMO_DEVICE_NAME,
            chipName = "AB1571AM_EARBUDS",
            battery = BudsBattery(
                leftPercent = 82,
                rightPercent = 79,
                casePercent = 64,
                agentPercent = 82,
                partnerPercent = 79,
            ),
            caseUpdatedAt = System.currentTimeMillis(),
            anc = AncMode.Off,
            ancAvailable = true,
            settings = YfySettingsSnapshot(
                inEarDetection = true,
                voiceCommand = false,
                gameMode = false,
                windNoiseReduction = true,
                ancMode = AncMode.Off,
                ancFilter = 2,
                eqPresetCount = 10,
                headTracking = 3,
                conversationAwareness = true,
            ),
            eqIndex = 3,
        )
    }

    /** Debug-only: drops the preview session again. */
    fun clearDemoSession() {
        if (!BuildConfig.DEBUG) return
        _uiState.value = BudsUiState()
    }

    /**
     * Re-renders the home-screen widgets.
     *
     * The card palette follows the in-app theme, and a preference change does
     * not touch the session state that normally drives the widget.
     */
    fun refreshWidgets() {
        scope.launch {
            runCatching { BudsWidget().updateAll(app) }
                .onFailure { Log.w(TAG, "Widget refresh failed", it) }
        }
    }

    /** Re-reads battery and ANC on the current connection. */
    fun refresh() {
        if (!_uiState.value.connected) return
        scope.launch {
            val known = try {
                repository.refreshBattery()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Battery refresh failed", error)
                false
            }
            if (known) lastBatteryRefreshAt = System.currentTimeMillis()
            readAnc()
        }
    }

    /**
     * Applies a setting optimistically, then re-reads the firmware state so the
     * UI never keeps a value the device refused.
     */
    private fun updateSetting(
        optimistic: (BudsUiState) -> BudsUiState,
        action: suspend () -> Unit,
    ) {
        val previous = _uiState.value.settings
        _uiState.update { state -> optimistic(state).copy(error = null) }
        scope.launch {
            try {
                action()
                loadSettings()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Setting update failed", error)
                _uiState.update { it.copy(settings = previous, error = error.toBudsError()) }
            }
        }
    }

    /**
     * Polls the levels while connected.
     *
     * The firmware only streams status when something changes, so a periodic
     * read keeps the card accurate without waiting for a lid or bud event. The
     * first read runs immediately instead of after a full interval, and the
     * battery itself is the liveness probe: a firmware that does not implement
     * `0x0CD6` must not be mistaken for a dead link.
     */
    private fun startBatteryPolling() {
        batteryPollJob?.cancel()
        batteryPollJob = scope.launch {
            var consecutiveFailures = 0
            var everKnown = false
            while (_uiState.value.connected) {
                val known = try {
                    repository.refreshBattery()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w(TAG, "Battery poll failed", error)
                    false
                }
                if (known) {
                    consecutiveFailures = 0
                    everKnown = true
                    lastBatteryRefreshAt = System.currentTimeMillis()
                    recordBatterySample()
                } else {
                    consecutiveFailures++
                    // A level that used to work and now times out repeatedly
                    // means the link is gone. A firmware that never reported a
                    // battery (no 0x0CD6) simply stops polling after a while.
                    if (consecutiveFailures >= MAX_BATTERY_FAILURES) {
                        Log.w(TAG, "Control link stopped answering battery reads")
                        if (everKnown) handleLinkLost() else break
                    }
                }
                delay(BATTERY_POLL_INTERVAL_MS)
            }
        }
    }

    private fun startBatteryLoading() {
        _uiState.update { it.copy(batteryLoading = !it.battery.isKnown) }
        scope.launch {
            delay(BATTERY_LOADING_TIMEOUT_MS)
            // Always settle: leaving the flag on would keep the placeholder up
            // even after a poll delivered values.
            _uiState.update { it.copy(batteryLoading = false) }
        }
    }

    /**
     * Stores a history point at most once a minute.
     *
     * The poll runs every five seconds and status events are frequent, so the
     * throttle is what keeps the curve readable and the file small. The write
     * is serialised off the main thread; the chart updates from the window the
     * store returns.
     */
    private fun recordBatterySample() {
        val state = _uiState.value
        val ready = state.connection as? BudsConnection.Ready ?: return
        val battery = state.battery
        if (!battery.isKnown) return
        val now = System.currentTimeMillis()
        if (now - lastHistorySampleAt < HISTORY_SAMPLE_INTERVAL_MS) return
        lastHistorySampleAt = now
        val address = ready.address
        val sample = BatterySample(
            at = now,
            left = battery.leftPercent,
            right = battery.rightPercent,
            case = battery.casePercent,
        )
        scope.launch(Dispatchers.IO) {
            val stored = runCatching { history.add(address, sample) }
                .onFailure { Log.w(TAG, "Battery history write failed", it) }
                .getOrElse { return@launch }
            _uiState.update { current ->
                val stillConnected =
                    (current.connection as? BudsConnection.Ready)?.address == address
                if (stillConnected) current.copy(batteryHistory = stored) else current
            }
        }
    }

    private suspend fun loadSettings() {
        val settings = session.readSettings() ?: return
        val eqIndex = session.readEqIndex()
        _uiState.update { it.copy(settings = settings, eqIndex = eqIndex) }
    }

    private suspend fun readAnc() {
        // A tap owns the selection until its write is verified: a read that
        // started before it would show the old mode and look like the tap was
        // ignored.
        if (ancJob?.isActive == true) return
        val mode = session.readAncState()?.mode ?: return
        if (ancJob?.isActive == true) return
        _uiState.update { it.copy(anc = mode, ancAvailable = true) }
    }

    private fun onIndication(frame: RaceFrame) {
        // 0x2100/0x0D event 8 carries mode changes made with the earbud button.
        YfyProtocol.ancModeFromStatus(frame.payload)?.let { mode ->
            _uiState.update {
                it.copy(anc = mode, ancAvailable = true, ancChangeRejected = false)
            }
        }
        // Opening the case is the moment the card is expected.
        YfyProtocol.lidOpenFromStatus(frame.payload)?.let { open ->
            if (open && !lidOpen) {
                _popupRequests.tryEmit(Unit)
                showOverlayIfBackgrounded()
            }
            lidOpen = open
        }
        // Event 7 is the game-mode switch, also when pressed on the earbud.
        YfyProtocol.gameModeFromStatus(frame.payload)?.let { enabled ->
            _uiState.update { state ->
                state.copy(settings = state.settings?.copy(gameMode = enabled))
            }
        }
        val status = YfyBatteryParser.parse(frame) ?: return
        Log.d(
            TAG,
            "YFY status event=${status.event} flags=0x%02X right=%s left=%s case=%s".format(
                status.flags,
                status.right.percent,
                status.left.percent,
                status.case.percent,
            ),
        )
        _uiState.update { current ->
            val updated = current.battery.copy(
                leftPercent = status.left.percent ?: current.battery.leftPercent,
                rightPercent = status.right.percent ?: current.battery.rightPercent,
                casePercent = status.case.percent ?: current.battery.casePercent,
            )
            (current.connection as? BudsConnection.Ready)?.let { ready ->
                memory.saveBattery(
                    ready.address,
                    updated.leftPercent,
                    updated.rightPercent,
                    updated.casePercent,
                )
            }
            val caseAt = if (status.case.percent != null) {
                System.currentTimeMillis()
            } else {
                current.caseUpdatedAt
            }
            current.copy(
                batteryLoading = false,
                battery = updated,
                caseUpdatedAt = caseAt,
            )
        }
        recordBatterySample()
    }

    private fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        _uiState.update { it.copy(scanning = false) }
    }

    /** Releases the transports when the process really has to let go. */
    fun shutdown() {
        gatt.close()
        spp.close()
        scope.cancel()
    }

    companion object {
        @Volatile
        private var instance: BudsController? = null

        /** Process-wide controller; safe to call from the service. */
        fun get(application: Application): BudsController =
            instance ?: synchronized(this) {
                instance ?: BudsController(application).also { instance = it }
            }

        private const val TAG = "BudsController"

        /** Do not retry an automatic reconnect more often than this. */
        private const val AUTO_RECONNECT_COOLDOWN_MS = 2_000L

        /** How often an unattached screen retries the control link. */
        private const val RETRY_INTERVAL_MS = 4_000L

        /** How often the levels are polled while connected. */
        private const val BATTERY_POLL_INTERVAL_MS = 5_000L

        /** Consecutive empty reads before the poll treats the link as gone. */
        private const val MAX_BATTERY_FAILURES = 3

        /** One history point per minute: 24 h fits in 1 440 readings. */
        private const val HISTORY_SAMPLE_INTERVAL_MS = 60_000L

        /** How long the battery card shows a skeleton before falling back. */
        private const val BATTERY_LOADING_TIMEOUT_MS = 8_000L

        /** How long the firmware needs before a mode read reflects a write. */
        private const val ANC_SETTLE_MS = 300L

        /** Foregrounding the app refreshes levels older than this. */
        private const val FOREGROUND_REFRESH_MS = 2_000L

        /** A Find Me alert stops itself after a minute. */
        private const val FIND_ME_TIMEOUT_MS = 60_000L

        /** Fake identity used by the debug preview session. */
        const val DEMO_ADDRESS = "00:11:22:33:44:55"
        const val DEMO_DEVICE_NAME = "Sonabud Buds"
    }
}
