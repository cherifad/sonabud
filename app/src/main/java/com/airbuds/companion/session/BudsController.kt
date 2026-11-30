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
import com.airbuds.companion.data.ble.ScannedDevice
import com.airbuds.companion.data.ble.SppTransport
import com.airbuds.companion.data.ble.YfyBatteryParser
import com.airbuds.companion.data.ble.YfyProtocol
import com.airbuds.companion.data.preferences.DeviceMemory
import com.airbuds.companion.data.repository.BudsRepository
import com.airbuds.companion.data.repository.toBudsError
import com.airbuds.companion.domain.model.BudsBattery
import com.airbuds.companion.domain.model.BudsConnection
import com.airbuds.companion.domain.model.BudsError
import com.airbuds.companion.model.AncMode
import com.airbuds.companion.ui.BudsUiState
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
    private var uiVisible = false

    /** One-shot events asking the UI to show the accessory card. */
    private val _popupRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val popupRequests: SharedFlow<Unit> = _popupRequests.asSharedFlow()

    @Volatile
    private var lidOpen = false

    init {
        // The overlay service runs outside this ViewModel; publish the state and
        // wire its commands back to the session.
        scope.launch {
            _uiState.collect { BudsStateHolder.state.value = it }
        }
        BudsStateHolder.onAncSelected = { mode -> setAnc(mode) }

        // The transport knows the instant a socket dies; waiting for the next
        // battery poll made the "Connected" badge linger for several seconds.
        scope.launch {
            combine(gatt.state, spp.state) { gattState, sppState ->
                if (active.delegate === spp) sppState else gattState
            }.collect { state ->
                if (state is GattState.Disconnected &&
                    _uiState.value.connected &&
                    !userDisconnected
                ) {
                    Log.i(TAG, "Transport reported the link lost")
                    repository.detach()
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
                    if (!_uiState.value.battery.isKnown) {
                        memory.cachedBattery(connection.address)?.let { (left, right, case) ->
                            _uiState.update { state ->
                                state.copy(
                                    battery = state.battery.copy(
                                        leftPercent = left ?: state.battery.leftPercent,
                                        rightPercent = right ?: state.battery.rightPercent,
                                        casePercent = case ?: state.battery.casePercent,
                                    ),
                                )
                            }
                        }
                    }
                    readAnc()
                    loadSettings()
                    startBatteryPolling()
                    ensureOverlayService()
                    showOverlayIfBackgrounded()
                    if (!_uiState.value.battery.isKnown) {
                        // Some firmware answers the first battery command late.
                        delay(500)
                        repository.refreshBattery()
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
            }
        }
    }

    fun showConnectSheet() {
        val connected = gatt.connectedDevices()
            .filterNot { memory.isUnsupported(it.device.address) }
        val paired = gatt.bondedDevices()
            .filterNot { memory.isUnsupported(it.device.address) }
        val lastAddress = memory.lastAddress
        val last = lastAddress
            ?.let { gatt.remoteDevice(it) }
            ?.let { ScannedDevice(it, memory.lastName, GattTransport.LAST_RSSI) }
            ?.takeIf { candidate ->
                connected.none { it.device.address == candidate.device.address } &&
                    paired.none { it.device.address == candidate.device.address }
            }

        _uiState.update {
            it.copy(
                connectSheetVisible = true,
                error = null,
                bluetoothEnabled = gatt.isBluetoothEnabled(),
                connectedDevices = connected,
                pairedDevices = paired,
                lastDevice = last,
            )
        }
    }

    /** Re-reads the Bluetooth state and the device lists after the user enables it. */
    fun refreshBluetooth() {
        if (!_uiState.value.connectSheetVisible) return
        showConnectSheet()
    }

    fun hideConnectSheet() {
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

    /**
     * @param silent automatic attempt: a failure returns to "Not connected"
     * instead of surfacing an error the user did not ask for.
     */
    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice, silent: Boolean) {
        stopScan()
        userDisconnected = false
        connectJob?.cancel()
        lastAttemptAddress = device.address
        _uiState.update {
            it.copy(
                deviceName = device.name ?: it.deviceName,
                connectSheetVisible = false,
                error = null,
            )
        }
        // An automatic attempt must not flash "Connecting…": the user did not
        // ask for it, and a device that went away would show it every retry.
        if (!silent) repository.markConnecting(device.address)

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
        ensureOverlayService()
        startRetryLoop()
        val state = _uiState.value
        if (state.connected || state.busy || userDisconnected) return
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
        batteryPollJob?.cancel()
        batteryPollJob = null
        retryJob?.cancel()
        retryJob = null
        userDisconnected = true
        connectJob?.cancel()
        connectJob = null
        gatt.close()
        spp.close()
        repository.detach()
        lidOpen = false
        BudsOverlayService.stop(app)
        _uiState.update {
            it.copy(
                deviceName = null,
                chipName = null,
                battery = BudsBattery.Unknown,
                ancAvailable = false,
                batteryLoading = false,
                settings = null,
                eqIndex = null,
            )
        }
    }

    fun setAnc(mode: AncMode) {
        Log.d(TAG, "setAnc($mode)")
        val previous = _uiState.value.anc
        _uiState.update { it.copy(anc = mode, error = null) }
        scope.launch {
            try {
                session.setAnc(mode)
                readAnc()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "setAnc($mode) failed", error)
                _uiState.update { it.copy(anc = previous, error = error.toBudsError()) }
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
     * The phone connected the earbuds (case opened, or the OS reconnected).
     *
     * Opening the control channel is the app's job, so react to the system
     * event instead of waiting for a poll to notice.
     */
    fun onDeviceConnected(address: String) {
        if (userDisconnected) return
        val remembered = memory.lastAddress
        // With no choice yet, try any audio device that has not refused the
        // protocol: the app must recognise compatible earbuds on its own.
        if (remembered != null) {
            if (address != remembered) return
        } else if (memory.isUnsupported(address)) {
            return
        }
        if (_uiState.value.connected || _uiState.value.busy) return
        Log.i(TAG, "System link up, attaching to $address")
        gatt.remoteDevice(address)?.let { connect(it, silent = true) }
    }

    /** The phone dropped the earbuds; drop the control channel with them. */
    fun onDeviceDisconnected(address: String) {
        if (address != memory.lastAddress) return
        if (!_uiState.value.connected && !_uiState.value.busy) return
        Log.i(TAG, "System link down for $address")
        batteryPollJob?.cancel()
        batteryPollJob = null
        gatt.close()
        spp.close()
        repository.detach()
        lidOpen = false
        BudsOverlayService.stop(app)
    }

    /** Forgets the remembered earbuds and drops the current link. */
    fun forgetDevice() {
        memory.forget(lastAttemptAddress ?: memory.lastAddress)
        disconnect()
        _uiState.update { it.copy(deviceName = null, chipName = null) }
    }

    fun hideError() {
        _uiState.update { it.copy(error = null) }
    }

    /** Re-reads battery and ANC on the current connection. */
    fun refresh() {
        if (!_uiState.value.connected) return
        scope.launch {
            repository.refreshBattery()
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
     * Shows a skeleton until the first status push arrives.
     *
     * The firmware only sends levels once it has something to say (lid, bud
     * change, periodic while active), so the card can stay empty for a moment
     * after connecting; a spinner beats a dash that looks like a failure.
     */
    /**
     * Polls the levels while connected.
     *
     * The firmware only streams status when something changes, so a periodic
     * read keeps the card accurate without waiting for a lid or bud event.
     */
    private fun startBatteryPolling() {
        batteryPollJob?.cancel()
        batteryPollJob = scope.launch {
            while (true) {
                delay(BATTERY_POLL_INTERVAL_MS)
                if (!_uiState.value.connected) break
                // The buds sleep and drop the channel when nobody talks to them;
                // polling keeps the session warm and detects a dead link instead
                // of leaving a stale "Connected" badge with frozen levels.
                val alive = runCatching { session.isLinkAlive() }.getOrDefault(false)
                if (!alive) {
                    Log.w(TAG, "Control link lost")
                    repository.detach()
                    _uiState.update { it.copy(error = BudsError.Timeout) }
                    // Do not reconnect from here: closing the case or letting
                    // the buds sleep would otherwise hammer them and keep the
                    // badge on "Connecting…". The ACL broadcast attaches as soon
                    // as the phone sees them again, and the retry loop covers a
                    // link the system still considers alive.
                    break
                }
                runCatching { repository.refreshBattery() }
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

    private suspend fun loadSettings() {
        val settings = session.readSettings() ?: return
        val eqIndex = session.readEqIndex()
        _uiState.update { it.copy(settings = settings, eqIndex = eqIndex) }
    }

    private suspend fun readAnc() {
        val state = session.readAncState()
        _uiState.update {
            it.copy(
                anc = state?.mode ?: it.anc,
                ancAvailable = state?.mode != null,
            )
        }
    }

    private fun onIndication(frame: RaceFrame) {
        // 0x2100/0x0D event 8 carries mode changes made with the earbud button.
        YfyProtocol.ancModeFromStatus(frame.payload)?.let { mode ->
            _uiState.update { it.copy(anc = mode, ancAvailable = true) }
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
            current.copy(batteryLoading = false, battery = updated)
        }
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

        /** How long the battery card shows a skeleton before falling back. */
        private const val BATTERY_LOADING_TIMEOUT_MS = 8_000L
    }
}
