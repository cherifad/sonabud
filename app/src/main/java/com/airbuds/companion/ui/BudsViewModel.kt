package com.airbuds.companion.ui

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothDevice
import androidx.lifecycle.AndroidViewModel
import com.airbuds.companion.model.AncMode
import com.airbuds.companion.session.BudsController
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Thin adapter between the screens and the process-wide [BudsController].
 *
 * The session must survive the activity so the app can attach to earbuds that
 * connect while no screen exists; everything session-related therefore lives in
 * the controller, and this class only forwards the UI's calls.
 */
class BudsViewModel(application: Application) : AndroidViewModel(application) {

    private val controller = BudsController.get(application)

    val uiState: StateFlow<BudsUiState> = controller.uiState

    val popupRequests: SharedFlow<Unit> get() = controller.popupRequests

    fun showConnectSheet() = controller.showConnectSheet()

    fun hideConnectSheet() = controller.hideConnectSheet()

    fun scan() = controller.scan()

    fun refreshBluetooth() = controller.refreshBluetooth()

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) = controller.connect(device)

    fun connectRemembered(address: String) = controller.connectRemembered(address)

    fun retry() = controller.retry()

    fun disconnect() = controller.disconnect()

    fun refresh() = controller.refresh()

    fun onScreenVisible() = controller.onScreenVisible()

    fun onScreenHidden() = controller.onScreenHidden()

    fun onDeviceConnected(address: String) = controller.onDeviceConnected(address)

    fun onDeviceDisconnected(address: String) = controller.onDeviceDisconnected(address)

    fun setAnc(mode: AncMode) = controller.setAnc(mode)

    fun setGameMode(enabled: Boolean) = controller.setGameMode(enabled)

    fun setWindNoiseReduction(enabled: Boolean) = controller.setWindNoiseReduction(enabled)

    fun setInEarDetection(enabled: Boolean) = controller.setInEarDetection(enabled)

    fun setAncFilter(filter: Int) = controller.setAncFilter(filter)

    fun setHeadTracking(mode: Int) = controller.setHeadTracking(mode)

    fun setConversationAwareness(enabled: Boolean) =
        controller.setConversationAwareness(enabled)

    fun setEqPreset(index: Int) = controller.setEqPreset(index)

    fun renameDevice(name: String) = controller.renameDevice(name)

    fun refreshWidgets() = controller.refreshWidgets()

    fun toggleFindMe() = controller.toggleFindMe()

    fun stopFindMe() = controller.stopFindMe()

    fun forgetDevice() = controller.forgetDevice()

    fun hideError() = controller.hideError()
}
