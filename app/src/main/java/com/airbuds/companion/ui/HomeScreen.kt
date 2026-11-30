package com.airbuds.companion.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.airbuds.companion.R
import com.airbuds.companion.model.AncMode
import com.airbuds.companion.ui.components.AncSelector
import com.airbuds.companion.ui.components.BatteryRow
import com.airbuds.companion.ui.components.BudsIllustration
import com.airbuds.companion.ui.theme.AccentAmber
import com.airbuds.companion.ui.theme.AccentGreen
import com.airbuds.companion.ui.theme.AccentRed

@Composable
fun HomeScreen(
    state: BudsUiState,
    onPrimaryAction: () -> Unit,
    onAncChange: (AncMode) -> Unit,
    onGameModeChange: (Boolean) -> Unit = {},
    onWindNoiseChange: (Boolean) -> Unit = {},
    onInEarDetectionChange: (Boolean) -> Unit = {},
    onEqPresetChange: (Int) -> Unit = {},
    onDisconnect: () -> Unit,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onOpenDiagnostics: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(14.dp))
        HomeHeader(
            state = state,
            onPrimaryAction = onPrimaryAction,
            onOpenSettings = onOpenSettings,
        )
        state.visibleError?.let { error ->
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = error.userMessage(),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = onRetry) {
                    Text(stringResource(R.string.retry))
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        HeroCard(state = state, onPrimaryAction = onPrimaryAction)
        Spacer(Modifier.height(28.dp))
        SectionTitle(stringResource(R.string.section_controls))
        Spacer(Modifier.height(12.dp))
        ControlsCard(state = state, onAncChange = onAncChange)
        Spacer(Modifier.height(16.dp))
        FeaturesCard(
            state = state,
            onGameModeChange = onGameModeChange,
            onWindNoiseChange = onWindNoiseChange,
            onInEarDetectionChange = onInEarDetectionChange,
            onEqPresetChange = onEqPresetChange,
        )
        Spacer(Modifier.height(28.dp))
        SectionTitle(stringResource(R.string.section_battery))
        Spacer(Modifier.height(12.dp))
        BatteryCard(state = state)
        if (state.connected && !state.battery.isKnown) {
            TextButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.battery_unavailable),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = onPrimaryAction,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
        ) {
            Text(
                text = stringResource(
                    if (state.connected) R.string.show_popup else R.string.connect_cta,
                ),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        if (state.connected) {
            TextButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.connect_disconnect),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        if (onOpenDiagnostics != null) {
            TextButton(
                onClick = onOpenDiagnostics,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.diagnostics_open),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun HomeHeader(
    state: BudsUiState,
    onPrimaryAction: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.home_title),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = state.deviceName ?: stringResource(R.string.status_not_connected),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ConnectionChip(
            connected = state.connected,
            busy = state.busy,
            onClick = onPrimaryAction,
        )
        if (onOpenSettings != null) {
            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = stringResource(R.string.settings_title),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HeroCard(state: BudsUiState, onPrimaryAction: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onPrimaryAction,
        modifier = Modifier
            .fillMaxWidth()
            .height(310.dp),
        shape = RoundedCornerShape(32.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(scheme.primary.copy(alpha = 0.10f), scheme.surface),
                    ),
                ),
        ) {
            Column(Modifier.fillMaxSize().padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = state.deviceName ?: stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = state.chipName ?: stringResource(R.string.status_not_connected),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    ConnectionChip(
                        connected = state.connected,
                        busy = state.busy,
                        onClick = onPrimaryAction,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    BudsIllustration(
                        modifier = Modifier
                            .fillMaxHeight()
                            .aspectRatio(1.25f),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(
                            if (state.connected) R.string.see_popup else R.string.connect_cta,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.primary,
                    )
                    Spacer(Modifier.weight(1f))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ControlsCard(state: BudsUiState, onAncChange: (AncMode) -> Unit) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.noise_control_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = when {
                        !state.connected -> stringResource(R.string.status_not_connected)
                        state.ancAvailable -> stringResource(state.anc.labelRes())
                        else -> stringResource(R.string.battery_unknown)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(
                    when {
                        !state.connected -> R.string.anc_unavailable
                        !state.ancAvailable -> R.string.anc_unavailable_connected
                        else -> R.string.noise_control_subtitle
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            AncSelector(
                selected = state.anc,
                onSelect = onAncChange,
                enabled = state.connected,
            )
        }
    }
}

@Composable
private fun FeaturesCard(
    state: BudsUiState,
    onGameModeChange: (Boolean) -> Unit,
    onWindNoiseChange: (Boolean) -> Unit,
    onInEarDetectionChange: (Boolean) -> Unit,
    onEqPresetChange: (Int) -> Unit,
) {
    val settings = state.settings
    val enabled = state.featuresAvailable
    val presetCount = settings?.eqPresetCount
    val eqIndex = state.eqIndex
    var eqDialogVisible by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Text(
                text = stringResource(R.string.features_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(
                    if (enabled) R.string.features_subtitle else R.string.features_unavailable,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            FeatureSwitchRow(
                label = stringResource(R.string.feature_game_mode),
                hint = stringResource(R.string.feature_game_mode_hint),
                checked = settings?.gameMode == true,
                enabled = enabled && settings != null,
                onCheckedChange = onGameModeChange,
            )
            FeatureSwitchRow(
                label = stringResource(R.string.feature_wind_noise),
                hint = stringResource(R.string.feature_wind_noise_hint),
                checked = settings?.windNoiseReduction == true,
                enabled = enabled && settings != null,
                onCheckedChange = onWindNoiseChange,
            )
            FeatureSwitchRow(
                label = stringResource(R.string.feature_in_ear),
                hint = stringResource(R.string.feature_in_ear_hint),
                checked = settings?.inEarDetection == true,
                enabled = enabled && settings != null,
                onCheckedChange = onInEarDetectionChange,
            )
            FeatureValueRow(
                label = stringResource(R.string.feature_eq),
                value = if (enabled && presetCount != null && eqIndex != null) {
                    stringResource(R.string.feature_eq_value, eqIndex, presetCount)
                } else {
                    stringResource(R.string.diagnostics_unknown)
                },
                enabled = enabled && presetCount != null && presetCount > 1,
                onClick = { eqDialogVisible = true },
            )
        }
    }

    if (eqDialogVisible && presetCount != null) {
        AlertDialog(
            onDismissRequest = { eqDialogVisible = false },
            title = { Text(stringResource(R.string.feature_eq)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    (1..presetCount).forEach { index ->
                        Text(
                            text = stringResource(R.string.eq_preset_name, index),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    eqDialogVisible = false
                                    onEqPresetChange(index)
                                }
                                .padding(vertical = 12.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (index == eqIndex) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { eqDialogVisible = false }) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            },
        )
    }
}

@Composable
private fun FeatureSwitchRow(
    label: String,
    hint: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun FeatureValueRow(
    label: String,
    value: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun BatteryCard(state: BudsUiState) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
        ),
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            if (state.batteryLoading && !state.battery.isKnown) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.battery_reading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
            val battery = state.battery
            val hasSides = battery.leftPercent != null || battery.rightPercent != null
            val hasRoles = battery.agentPercent != null || battery.partnerPercent != null
            if (hasSides || !hasRoles) {
                BatteryRow(
                    label = stringResource(R.string.battery_left),
                    level = battery.leftPercent,
                    loading = state.batteryLoading,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                BatteryRow(
                    label = stringResource(R.string.battery_right),
                    level = battery.rightPercent,
                    loading = state.batteryLoading,
                )
            } else {
                BatteryRow(
                    label = stringResource(R.string.battery_earbud_one),
                    level = battery.agentPercent,
                    loading = state.batteryLoading,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                BatteryRow(
                    label = stringResource(R.string.battery_earbud_two),
                    level = battery.partnerPercent,
                    loading = state.batteryLoading,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            BatteryRow(
                label = stringResource(R.string.battery_case),
                level = battery.casePercent,
                loading = state.batteryLoading,
            )
            }
        }
    }
}

@Composable
private fun ConnectionChip(connected: Boolean, busy: Boolean, onClick: () -> Unit) {
    val color = when {
        busy -> AccentAmber
        connected -> AccentGreen
        else -> AccentRed
    }
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = color.copy(alpha = 0.12f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Text(
                text = stringResource(
                    when {
                        busy -> R.string.status_connecting
                        connected -> R.string.status_connected
                        else -> R.string.status_not_connected
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = color,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(start = 4.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
    )
}
