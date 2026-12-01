package com.airbuds.companion.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.airbuds.companion.R
import com.airbuds.companion.data.ble.BlePermissions
import com.airbuds.companion.data.ble.ScannedDevice
import com.airbuds.companion.data.preferences.RememberedDevice

/**
 * Bottom sheet that requests Bluetooth permissions, scans for Airoha devices
 * and connects to the selected one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectSheet(
    visible: Boolean,
    state: BudsUiState,
    onDismiss: () -> Unit,
    onScan: () -> Unit,
    onConnect: (ScannedDevice) -> Unit,
    onConnectRemembered: (String) -> Unit,
    onEnableBluetooth: () -> Unit,
) {
    if (!visible) return

    val context = LocalContext.current
    var permissionsGranted by remember {
        mutableStateOf(BlePermissions.hasScanPermissions(context))
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        permissionsGranted = BlePermissions.hasScanPermissions(context)
        if (permissionsGranted) onScan()
    }

    LaunchedEffect(permissionsGranted) {
        if (permissionsGranted && state.devices.isEmpty() && !state.scanning) {
            onScan()
        }
    }

    val connected = state.connectedDevices
    val connectedAddresses = connected.map { it.device.address }.toSet()
    val remembered = state.rememberedDevices.filterNot { it.address in connectedAddresses }
    val paired = state.pairedDevices.filterNot { device ->
        device.device.address in connectedAddresses ||
            remembered.any { it.address == device.device.address }
    }
    val nearby = state.devices.filterNot { device ->
        device.device.address in connectedAddresses ||
            paired.any { it.device.address == device.device.address } ||
            remembered.any { it.address == device.device.address }
    }
    val empty = connected.isEmpty() && remembered.isEmpty() &&
        paired.isEmpty() && nearby.isEmpty()

    // A lazy list: a busy scan can return dozens of rows and the sheet should
    // not compose them all at once.
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .padding(bottom = 28.dp),
        ) {
            item(key = "intro") {
                Column {
                    Text(
                        text = stringResource(R.string.connect_title),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.connect_support_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }

            if (!state.bluetoothEnabled) {
                item(key = "bluetooth-off") {
                    Column {
                        Text(
                            text = stringResource(R.string.bluetooth_off),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = onEnableBluetooth) {
                            Text(stringResource(R.string.bluetooth_enable))
                        }
                    }
                }
            } else if (!permissionsGranted) {
                item(key = "permission") {
                    Column {
                        Text(
                            text = stringResource(R.string.connect_rationale),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = { permissionLauncher.launch(BlePermissions.scan) }) {
                            Text(stringResource(R.string.connect_grant))
                        }
                    }
                }
            } else {
                item(key = "actions") {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = onScan,
                                enabled = !state.scanning,
                                modifier = Modifier.weight(1f),
                            ) {
                                if (state.scanning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = LocalContentColor.current,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(
                                    stringResource(
                                        if (state.scanning) {
                                            R.string.connect_scanning
                                        } else {
                                            R.string.connect_scan
                                        },
                                    ),
                                )
                            }
                            TextButton(onClick = onDismiss) {
                                Text(stringResource(R.string.update_later))
                            }
                        }

                        if (state.busy) {
                            Spacer(Modifier.height(14.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.connect_connecting),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }

                        state.visibleError?.let { error ->
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = error.userMessage(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                    }
                }

                if (empty && !state.scanning) {
                    item(key = "empty") {
                        Text(
                            text = stringResource(R.string.connect_no_devices),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (connected.isNotEmpty()) {
                    item(key = "label-connected") {
                        SectionLabel(stringResource(R.string.connect_connected))
                    }
                    items(connected, key = { "connected-${it.device.address}" }) { device ->
                        DeviceRow(
                            device = device,
                            badge = stringResource(R.string.connect_connected_badge),
                            onConnect = { onConnect(device) },
                        )
                    }
                }
                if (remembered.isNotEmpty()) {
                    item(key = "label-remembered") {
                        SectionLabel(stringResource(R.string.connect_remembered))
                    }
                    items(remembered, key = { "remembered-${it.address}" }) { device ->
                        RememberedRow(
                            device = device,
                            badge = stringResource(R.string.connect_remembered_badge),
                            onConnect = { onConnectRemembered(device.address) },
                        )
                    }
                }
                if (paired.isNotEmpty()) {
                    item(key = "label-paired") {
                        SectionLabel(stringResource(R.string.connect_paired))
                    }
                    items(paired, key = { "paired-${it.device.address}" }) { device ->
                        DeviceRow(
                            device = device,
                            badge = stringResource(R.string.connect_paired_label),
                            onConnect = { onConnect(device) },
                        )
                    }
                }
                if (nearby.isNotEmpty()) {
                    item(key = "label-nearby") {
                        SectionLabel(stringResource(R.string.connect_nearby))
                    }
                    items(nearby, key = { "nearby-${it.device.address}" }) { device ->
                        DeviceRow(
                            device = device,
                            badge = "${device.rssi} dBm",
                            onConnect = { onConnect(device) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun DeviceRow(device: ScannedDevice, badge: String, onConnect: () -> Unit) {
    OutlinedButton(
        onClick = onConnect,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = device.name ?: stringResource(R.string.diagnostics_unknown_device),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = device.device.address,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = badge,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun RememberedRow(
    device: RememberedDevice,
    badge: String,
    onConnect: () -> Unit,
) {
    OutlinedButton(
        onClick = onConnect,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = device.name ?: stringResource(R.string.diagnostics_unknown_device),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = device.address,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = badge,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
