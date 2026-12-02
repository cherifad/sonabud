package com.airbuds.companion.ui

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import android.content.pm.ApplicationInfo
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import com.airbuds.companion.data.preferences.AppLocales
import com.airbuds.companion.data.preferences.AppPreferences
import com.airbuds.companion.data.preferences.LocaleMode
import com.airbuds.companion.data.preferences.ThemeMode
import com.airbuds.companion.overlay.OverlayPermission
import com.airbuds.companion.ui.theme.BudsTheme
import com.airbuds.companion.data.preferences.OnboardingPreferences
import kotlinx.coroutines.delay

@Composable
fun BudsApp() {
    val context = LocalContext.current
    val preferences = remember(context) { AppPreferences(context) }
    var themeMode by rememberSaveable { mutableStateOf(preferences.themeMode) }
    val darkTheme = when (themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    BudsTheme(darkTheme = darkTheme) {
        BudsContent(
            themeMode = themeMode,
            onThemeModeChange = {
                themeMode = it
                preferences.themeMode = it
            },
        )
    }
}

@Composable
private fun BudsContent(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
) {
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

    val onboardingPreferences = remember(context) { OnboardingPreferences(context) }
    val appPreferences = remember(context) { AppPreferences(context) }
    var showPopupOnConnect by rememberSaveable {
        mutableStateOf(appPreferences.showPopupOnConnect)
    }
    var onboardingDone by rememberSaveable { mutableStateOf(onboardingPreferences.completed) }
    var localeMode by rememberSaveable { mutableStateOf(AppLocales.current(context)) }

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

    // Opening the case is the moment the card is expected, every time. The
    // effect is keyed on the preference only, so the connection flag has to be
    // read through a holder; capturing `state` would freeze it at the value it
    // had when the preference last changed.
    val connectedNow = rememberUpdatedState(state.connected)
    LaunchedEffect(showPopupOnConnect) {
        budsViewModel.popupRequests.collect {
            if (showPopupOnConnect && connectedNow.value) popupVisible = true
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

    // Launcher shortcut / taskbar: open the card, the noise control or the
    // connect sheet. Wait briefly for the automatic attach before asking the
    // user to connect a device that is already coming up.
    val shortcut = remember {
        (context as? Activity)?.intent?.getStringExtra("shortcut")
    }
    var shortcutHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(shortcut, onboardingDone) {
        if (shortcut == null || shortcutHandled) return@LaunchedEffect
        shortcutHandled = true
        when (shortcut) {
            "connect" -> budsViewModel.showConnectSheet()
            "card", "noise" -> {
                if (connectedNow.value) {
                    popupVisible = true
                } else {
                    delay(1_200)
                    if (connectedNow.value) popupVisible = true
                    else budsViewModel.showConnectSheet()
                }
            }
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
            onAncFilterChange = budsViewModel::setAncFilter,
            onHeadTrackingChange = budsViewModel::setHeadTracking,
            onConversationAwarenessChange = budsViewModel::setConversationAwareness,
            onEqPresetChange = budsViewModel::setEqPreset,
            onRenameDevice = budsViewModel::renameDevice,
            onFindMeToggle = budsViewModel::toggleFindMe,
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
            localeMode = localeMode,
            onLocaleChange = { mode ->
                localeMode = mode
                AppLocales.set(context, mode)
                budsViewModel.refreshWidgets()
                // Android 13+ recreates the activity itself when the per-app
                // locale changes; older releases have to do it here.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    (context as? Activity)?.recreate()
                }
            },
            themeMode = themeMode,
            onThemeModeChange = { mode ->
                onThemeModeChange(mode)
                budsViewModel.refreshWidgets()
            },
            showPopupOnConnect = showPopupOnConnect,
            overlayGranted = remember(showSettings) { OverlayPermission.canDraw(context) },
            onOpenOverlaySettings = { OverlayPermission.openSettings(context) },
            onOpenBluetoothSettings = {
                // A third-party app cannot drop A2DP/HFP itself; send the user
                // to the system page where the device can be disconnected.
                showSettings = false
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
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
            onOpenDiagnostics = if (debuggable) {
                {
                    showSettings = false
                    showDiagnostics = true
                }
            } else {
                null
            },
            onDismiss = { showSettings = false },
        )
        ConnectSheet(
            visible = state.connectSheetVisible,
            state = state,
            onDismiss = budsViewModel::hideConnectSheet,
            onScan = budsViewModel::scan,
            onConnect = { device -> budsViewModel.connect(device.device) },
            onConnectRemembered = budsViewModel::connectRemembered,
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
