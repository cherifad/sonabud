package com.airbuds.companion.ui

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.airbuds.companion.BuildConfig
import com.airbuds.companion.data.preferences.AppPreferences
import com.airbuds.companion.overlay.OverlayPermission
import com.airbuds.companion.data.preferences.OnboardingPreferences
import kotlinx.coroutines.delay

@Composable
fun BudsApp() {
    val budsViewModel: BudsViewModel = viewModel()
    val state by budsViewModel.uiState.collectAsStateWithLifecycle()

    // Re-open the control link when the app comes back to the foreground.
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        budsViewModel.onScreenVisible()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        budsViewModel.onScreenHidden()
    }

    var popupVisible by rememberSaveable { mutableStateOf(false) }
    var autoShown by rememberSaveable { mutableStateOf(false) }
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }

    val updateViewModel: UpdateViewModel = viewModel()
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()

    val enableBluetooth = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        budsViewModel.refreshBluetooth()
    }

    val context = LocalContext.current
    val debuggable = remember(context) {
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    val bluetoothReceiver = remember {
        object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                    ?: return
                when (intent.action) {
                    BluetoothDevice.ACTION_ACL_CONNECTED ->
                        budsViewModel.onDeviceConnected(device.address)
                    BluetoothDevice.ACTION_ACL_DISCONNECTED ->
                        budsViewModel.onDeviceDisconnected(device.address)
                }
            }
        }
    }

    DisposableEffect(context) {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        ContextCompat.registerReceiver(
            context,
            bluetoothReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { runCatching { context.unregisterReceiver(bluetoothReceiver) } }
    }

    val onboardingPreferences = remember(context) { OnboardingPreferences(context) }
    val appPreferences = remember(context) { AppPreferences(context) }
    var showPopupOnConnect by rememberSaveable {
        mutableStateOf(appPreferences.showPopupOnConnect)
    }
    var onboardingDone by rememberSaveable { mutableStateOf(onboardingPreferences.completed) }

    if (debuggable && showDiagnostics) {
        DiagnosticsScreen(onBack = { showDiagnostics = false })
        return
    }

    if (!onboardingDone) {
        OnboardingScreen(
            onFinished = {
                onboardingPreferences.completed = true
                onboardingDone = true
            },
        )
        return
    }

    // Follow the system link: disconnect closes the card, reconnection shows it.
    LaunchedEffect(state.connected) {
        if (!state.connected) {
            popupVisible = false
            autoShown = false
        }
    }

    // Opening the case is the moment the card is expected, every time.
    LaunchedEffect(showPopupOnConnect) {
        budsViewModel.popupRequests.collect {
            if (showPopupOnConnect && state.connected) popupVisible = true
        }
    }

    // Play the "case just opened" moment once, when the earbuds are ready.
    LaunchedEffect(state.connected, showPopupOnConnect) {
        if (state.connected && !autoShown && showPopupOnConnect) {
            delay(400)
            popupVisible = true
            autoShown = true
        }
    }

    LaunchedEffect(Unit) {
        if (!BuildConfig.DEBUG) {
            updateViewModel.check()
        }
    }

    BackHandler(enabled = popupVisible) {
        popupVisible = false
    }

    val blurRadius by animateDpAsState(
        targetValue = if (popupVisible) 8.dp else 0.dp,
        animationSpec = tween(260),
        label = "backdropBlur",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        HomeScreen(
            state = state,
            onPrimaryAction = {
                if (state.connected) {
                    popupVisible = true
                } else {
                    budsViewModel.showConnectSheet()
                }
            },
            onAncChange = budsViewModel::setAnc,
            onGameModeChange = budsViewModel::setGameMode,
            onWindNoiseChange = budsViewModel::setWindNoiseReduction,
            onInEarDetectionChange = budsViewModel::setInEarDetection,
            onEqPresetChange = budsViewModel::setEqPreset,
            onDisconnect = {
                popupVisible = false
                budsViewModel.disconnect()
            },
            onRefresh = budsViewModel::refresh,
            onRetry = budsViewModel::retry,
            onOpenDiagnostics = if (debuggable) {
                { showDiagnostics = true }
            } else {
                null
            },
            onOpenSettings = { showSettings = true },
            modifier = Modifier.blur(blurRadius),
        )
        BudsPopup(
            visible = popupVisible,
            state = state,
            onAncChange = budsViewModel::setAnc,
            onDismiss = { popupVisible = false },
        )
        SettingsSheet(
            visible = showSettings,
            showPopupOnConnect = showPopupOnConnect,
            overlayGranted = remember(showSettings) { OverlayPermission.canDraw(context) },
            onOpenOverlaySettings = { OverlayPermission.openSettings(context) },
            deviceName = state.deviceName,
            connected = state.connected,
            onShowPopupChange = { enabled ->
                showPopupOnConnect = enabled
                appPreferences.showPopupOnConnect = enabled
            },
            onForgetDevice = {
                showSettings = false
                popupVisible = false
                autoShown = false
                budsViewModel.forgetDevice()
            },
            onOpenDiagnostics = {
                showSettings = false
                if (debuggable) {
                    showDiagnostics = true
                }
            },
            onDismiss = { showSettings = false },
        )
        ConnectSheet(
            visible = state.connectSheetVisible,
            state = state,
            onDismiss = budsViewModel::hideConnectSheet,
            onScan = budsViewModel::scan,
            onConnect = { device -> budsViewModel.connect(device.device) },
            onEnableBluetooth = {
                enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            },
        )
        UpdateDialog(
            state = updateState,
            onDownload = updateViewModel::download,
            onInstall = updateViewModel::install,
            onRetry = updateViewModel::retry,
            onDismiss = updateViewModel::dismiss,
        )
    }
}
