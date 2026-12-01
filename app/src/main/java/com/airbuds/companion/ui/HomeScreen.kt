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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airbuds.companion.R
import com.airbuds.companion.model.AncMode
import com.airbuds.companion.ui.components.AncSelector
import com.airbuds.companion.ui.components.BudsIllustration
import com.airbuds.companion.ui.components.BatteryHistoryChart
import com.airbuds.companion.ui.components.caseLastSeenNote
import com.airbuds.companion.ui.components.rememberMinuteNow
import com.airbuds.companion.ui.theme.Amber
import com.airbuds.companion.ui.theme.BatteryFigure
import com.airbuds.companion.ui.theme.InstrumentSerif
import com.airbuds.companion.ui.theme.Success

/**
 * Editorial home screen: warm canvas, one product hero, battery numerals and a
 * single dominant noise-control block. Cards are avoided; sections separate
 * themselves with type and spacing.
 */
@Composable
fun HomeScreen(
    state: BudsUiState,
    onPrimaryAction: () -> Unit,
    onAncChange: (AncMode) -> Unit,
    onGameModeChange: (Boolean) -> Unit = {},
    onWindNoiseChange: (Boolean) -> Unit = {},
    onInEarDetectionChange: (Boolean) -> Unit = {},
    onAncFilterChange: (Int) -> Unit = {},
    onHeadTrackingChange: (Int) -> Unit = {},
    onConversationAwarenessChange: (Boolean) -> Unit = {},
    onEqPresetChange: (Int) -> Unit = {},
    onRenameDevice: (String) -> Unit = {},
    onFindMeToggle: () -> Unit = {},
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
            // Insets sit outside the scroll: text must never run under the
            // status bar or the navigation bar while the page moves.
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp),
    ) {
        Spacer(Modifier.height(16.dp))
        HomeHeader(
            state = state,
            onOpenSettings = onOpenSettings,
        )
        Spacer(Modifier.height(22.dp))
        HeroPanel(state = state, onPrimaryAction = onPrimaryAction)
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
        Spacer(Modifier.height(30.dp))
        SectionHeader(stringResource(R.string.section_battery))
        Spacer(Modifier.height(14.dp))
        BatteryPanel(state = state, onRefresh = onRefresh)
        Spacer(Modifier.height(32.dp))
        SectionHeader(stringResource(R.string.noise_control_title))
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(
                when {
                    !state.connected -> R.string.anc_unavailable
                    !state.ancAvailable -> R.string.anc_unavailable_connected
                    else -> R.string.noise_control_subtitle
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        AncSelector(
            // No mode is shown as chosen until the earbuds report one.
            selected = state.anc.takeIf { state.ancAvailable },
            onSelect = onAncChange,
            enabled = state.connected,
        )
        if (state.ancChangeRejected) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.anc_change_rejected),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(34.dp))
        SectionHeader(stringResource(R.string.features_title))
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(
                when {
                    !state.connected -> R.string.features_unavailable_disconnected
                    state.featuresAvailable -> R.string.features_subtitle
                    else -> R.string.features_unavailable
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        FeaturesPanel(
            state = state,
            onGameModeChange = onGameModeChange,
            onWindNoiseChange = onWindNoiseChange,
            onInEarDetectionChange = onInEarDetectionChange,
            onAncFilterChange = onAncFilterChange,
            onHeadTrackingChange = onHeadTrackingChange,
            onConversationAwarenessChange = onConversationAwarenessChange,
            onEqPresetChange = onEqPresetChange,
        )
        Spacer(Modifier.height(32.dp))
        SectionHeader(stringResource(R.string.section_device))
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(
                if (state.connected) {
                    R.string.device_subtitle
                } else {
                    R.string.device_unavailable
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        DevicePanel(
            state = state,
            onRenameDevice = onRenameDevice,
            onFindMeToggle = onFindMeToggle,
        )
        Spacer(Modifier.height(30.dp))
        Button(
            onClick = onPrimaryAction,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Text(
                text = stringResource(
                    if (state.connected) R.string.see_popup else R.string.connect_cta,
                ),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (state.connected) {
            TextButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.connect_disconnect),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(26.dp))
    }
}

@Composable
private fun Wordmark() {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            text = "sonabud",
            style = MaterialTheme.typography.titleLarge.copy(
                letterSpacing = (-0.7).sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = MaterialTheme.colorScheme.onBackground,
        )
        Box(
            Modifier
                .padding(start = 3.dp, bottom = 3.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(Amber),
        )
    }
}

@Composable
private fun HomeHeader(
    state: BudsUiState,
    onOpenSettings: (() -> Unit)? = null,
) {
    // At large text the wordmark, the status label and the gear do not fit on
    // one line, so the status moves to its own row instead of squeezing them.
    val stackStatus = LocalDensity.current.fontScale >= 1.3f
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Wordmark()
            Spacer(Modifier.weight(1f))
            if (!stackStatus) {
                StatusPill(
                    connected = state.connected,
                    busy = state.busy,
                )
            }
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
        if (stackStatus) {
            Spacer(Modifier.height(8.dp))
            StatusPill(
                connected = state.connected,
                busy = state.busy,
            )
        }
    }
}

@Composable
private fun HeroPanel(state: BudsUiState, onPrimaryAction: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val actionLabel = stringResource(
        if (state.connected) R.string.see_popup else R.string.connect_cta,
    )
    Surface(
        onClick = onPrimaryAction,
        modifier = Modifier
            .fillMaxWidth()
            .height(340.dp)
            .semantics { contentDescription = actionLabel },
        shape = RoundedCornerShape(36.dp),
        color = scheme.primaryContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            scheme.primaryContainer.copy(alpha = 0.75f),
                            scheme.surface,
                        ),
                    ),
                ),
        ) {
            // Warm ambient light behind the product.
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(240.dp)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Amber.copy(alpha = 0.22f),
                                Color.Transparent,
                            ),
                        ),
                        CircleShape,
                    ),
            )
            Column(Modifier.fillMaxSize().padding(24.dp)) {
                Text(
                    text = state.deviceName ?: stringResource(R.string.app_name),
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontFamily = InstrumentSerif,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = (-0.4).sp,
                    ),
                    color = scheme.onBackground,
                )
                if (state.connected) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = (state.chipName ?: stringResource(R.string.status_connected))
                            .uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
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
                    Spacer(Modifier.weight(1f))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun BatteryPanel(state: BudsUiState, onRefresh: () -> Unit) {
    if (state.batteryLoading && !state.battery.isKnown) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.battery_reading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val battery = state.battery
    val now = rememberMinuteNow()
    val caseNote = caseLastSeenNote(state, now)
    // The audio-channel mapping is authoritative; the agent/partner pair is
    // only a fallback for firmware that cannot report the agent side.
    val sidesKnown = battery.sidesKnown
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        BatteryColumn(
            label = stringResource(
                if (sidesKnown) R.string.battery_left_short else R.string.battery_earbud_one,
            ),
            level = battery.displayLeftPercent,
            modifier = Modifier.weight(1f),
        )
        BatteryColumn(
            label = stringResource(
                if (sidesKnown) R.string.battery_right_short else R.string.battery_earbud_two,
            ),
            level = battery.displayRightPercent,
            modifier = Modifier.weight(1f),
        )
        BatteryColumn(
            label = stringResource(R.string.battery_case),
            level = battery.casePercent,
            modifier = Modifier.weight(1f),
            note = caseNote,
        )
    }
    if (state.connected && !battery.isKnown) {
        TextButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.battery_unavailable),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
    if (state.connected && state.batteryHistory.size >= 2) {
        Spacer(Modifier.height(24.dp))
        BatteryHistoryChart(samples = state.batteryHistory)
    }
}

@Composable
private fun BatteryColumn(
    label: String,
    level: Int?,
    modifier: Modifier = Modifier,
    note: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val fraction = ((level ?: 0) / 100f).coerceIn(0f, 1f)
    Column(modifier) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = level?.toString() ?: "—",
                style = if (level != null) {
                    BatteryFigure.copy(fontSize = 32.sp)
                } else {
                    MaterialTheme.typography.titleLarge
                },
                color = if (level != null) {
                    scheme.onBackground
                } else {
                    scheme.onSurfaceVariant.copy(alpha = 0.55f)
                },
            )
            if (level != null) {
                Text(
                    text = "%",
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp, start = 1.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(scheme.outlineVariant),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(if (level == null) scheme.outline else Amber),
            )
        }
        if (note != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = note,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun FeaturesPanel(
    state: BudsUiState,
    onGameModeChange: (Boolean) -> Unit,
    onWindNoiseChange: (Boolean) -> Unit,
    onInEarDetectionChange: (Boolean) -> Unit,
    onAncFilterChange: (Int) -> Unit,
    onHeadTrackingChange: (Int) -> Unit,
    onConversationAwarenessChange: (Boolean) -> Unit,
    onEqPresetChange: (Int) -> Unit,
) {
    val settings = state.settings
    val enabled = state.featuresAvailable
    val presetCount = settings?.eqPresetCount
    val eqIndex = state.eqIndex
    val eqNames = stringArrayResource(R.array.eq_preset_names)
    val eqOptions = remember(presetCount, eqNames) {
        presetCount?.let { count ->
            (1..count).map { index ->
                index to (eqNames.getOrNull(index - 1) ?: "Preset $index")
            }
        }.orEmpty()
    }
    var eqDialogVisible by remember { mutableStateOf(false) }
    var filterDialogVisible by remember { mutableStateOf(false) }
    var headTrackingDialogVisible by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme

    Column(Modifier.fillMaxWidth()) {
        FeatureSwitchRow(
            label = stringResource(R.string.feature_game_mode),
            hint = stringResource(R.string.feature_game_mode_hint),
            checked = settings?.gameMode == true,
            enabled = enabled && settings != null,
            onCheckedChange = onGameModeChange,
        )
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
        FeatureSwitchRow(
            label = stringResource(R.string.feature_wind_noise),
            hint = stringResource(R.string.feature_wind_noise_hint),
            checked = settings?.windNoiseReduction == true,
            enabled = enabled && settings != null,
            onCheckedChange = onWindNoiseChange,
        )
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
        FeatureSwitchRow(
            label = stringResource(R.string.feature_in_ear),
            hint = stringResource(R.string.feature_in_ear_hint),
            checked = settings?.inEarDetection == true,
            enabled = enabled && settings != null,
            onCheckedChange = onInEarDetectionChange,
        )
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
        FeatureValueRow(
            label = stringResource(R.string.feature_anc_filter),
            value = ancFilterLabel(settings?.ancFilter),
            enabled = enabled && settings?.ancFilter != null,
            hint = stringResource(R.string.feature_anc_filter_hint),
            onClick = { filterDialogVisible = true },
        )
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
        FeatureValueRow(
            label = stringResource(R.string.feature_head_tracking),
            value = headTrackingLabel(settings?.headTracking),
            enabled = enabled && settings?.headTracking != null,
            hint = stringResource(R.string.feature_head_tracking_hint),
            onClick = { headTrackingDialogVisible = true },
        )
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
        FeatureSwitchRow(
            label = stringResource(R.string.feature_conversation_awareness),
            hint = stringResource(R.string.feature_conversation_awareness_hint),
            checked = settings?.conversationAwareness == true,
            enabled = enabled && settings != null,
            onCheckedChange = onConversationAwarenessChange,
        )
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
        FeatureValueRow(
            label = stringResource(R.string.feature_eq),
            value = eqName(eqIndex, eqNames),
            enabled = enabled && presetCount != null && presetCount > 1,
            onClick = { eqDialogVisible = true },
        )
    }

    if (filterDialogVisible) {
        FeatureChoiceDialog(
            title = stringResource(R.string.feature_anc_filter),
            options = listOf(
                1 to stringResource(R.string.anc_filter_traffic),
                2 to stringResource(R.string.anc_filter_original),
                3 to stringResource(R.string.anc_filter_meditation),
            ),
            selected = settings?.ancFilter,
            onSelect = {
                filterDialogVisible = false
                onAncFilterChange(it)
            },
            onDismiss = { filterDialogVisible = false },
        )
    }

    if (headTrackingDialogVisible) {
        FeatureChoiceDialog(
            title = stringResource(R.string.feature_head_tracking),
            options = listOf(
                1 to stringResource(R.string.head_tracking_off),
                3 to stringResource(R.string.head_tracking_fixed),
                2 to stringResource(R.string.head_tracking_tracked),
            ),
            selected = settings?.headTracking,
            onSelect = {
                headTrackingDialogVisible = false
                onHeadTrackingChange(it)
            },
            onDismiss = { headTrackingDialogVisible = false },
        )
    }

    if (eqDialogVisible && presetCount != null) {
        FeatureChoiceDialog(
            title = stringResource(R.string.feature_eq),
            options = eqOptions,
            selected = eqIndex,
            onSelect = {
                eqDialogVisible = false
                onEqPresetChange(it)
            },
            onDismiss = { eqDialogVisible = false },
        )
    }
}

@Composable
private fun ancFilterLabel(filter: Int?): String = when (filter) {
    1 -> stringResource(R.string.anc_filter_traffic)
    2 -> stringResource(R.string.anc_filter_original)
    3 -> stringResource(R.string.anc_filter_meditation)
    else -> stringResource(R.string.diagnostics_unknown)
}

@Composable
private fun headTrackingLabel(mode: Int?): String = when (mode) {
    1 -> stringResource(R.string.head_tracking_off)
    3 -> stringResource(R.string.head_tracking_fixed)
    2 -> stringResource(R.string.head_tracking_tracked)
    else -> stringResource(R.string.diagnostics_unknown)
}

@Composable
private fun eqName(index: Int?, names: Array<String>): String {
    if (index == null) return stringResource(R.string.diagnostics_unknown)
    return names.getOrNull(index - 1) ?: stringResource(R.string.eq_preset_name, index)
}

@Composable
private fun FeatureChoiceDialog(
    title: String,
    options: List<Pair<Int, String>>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (value, label) ->
                    Text(
                        text = label,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(value) }
                            .padding(vertical = 12.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (value == selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.dialog_cancel))
            }
        },
    )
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
            .padding(vertical = 12.dp),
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
private fun DevicePanel(
    state: BudsUiState,
    onRenameDevice: (String) -> Unit,
    onFindMeToggle: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var renameVisible by remember { mutableStateOf(false) }
    val connected = state.connected

    Column(Modifier.fillMaxWidth()) {
        FeatureValueRow(
            label = stringResource(R.string.device_name),
            value = state.deviceName ?: stringResource(R.string.diagnostics_unknown),
            enabled = connected,
            hint = stringResource(R.string.device_name_hint),
            onClick = { renameVisible = true },
        )
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
        FeatureValueRow(
            label = stringResource(
                if (state.findMeActive) R.string.find_my_stop else R.string.find_my_title,
            ),
            value = "",
            enabled = connected,
            hint = stringResource(
                if (state.findMeActive) R.string.find_my_stop_hint else R.string.find_my_hint,
            ),
            showChevron = false,
            onClick = onFindMeToggle,
        )
    }

    if (renameVisible) {
        RenameDeviceDialog(
            currentName = state.deviceName.orEmpty(),
            onRename = { name ->
                renameVisible = false
                onRenameDevice(name)
            },
            onDismiss = { renameVisible = false },
        )
    }
}

/**
 * Asks for a new classic Bluetooth name.
 *
 * The firmware counts UTF-8 bytes, not characters, so the dialog validates the
 * encoded length and blocks names the earbuds would reject.
 */
@Composable
private fun RenameDeviceDialog(
    currentName: String,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    val trimmed = name.trim()
    val bytes = trimmed.toByteArray(Charsets.UTF_8).size
    val valid = bytes in 1..MAX_DEVICE_NAME_BYTES

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.rename_label)) },
                    singleLine = true,
                    isError = !valid,
                    // The firmware limit is 30 bytes; stop the input there
                    // instead of letting the user type a name that will fail.
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    supportingText = {
                        Text(
                            text = if (valid) {
                                stringResource(R.string.rename_supporting)
                            } else {
                                stringResource(R.string.rename_invalid)
                            },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onRename(trimmed) },
                enabled = valid,
            ) {
                Text(stringResource(R.string.rename_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.dialog_cancel))
            }
        },
    )
}

private const val MAX_DEVICE_NAME_BYTES = 30

@Composable
private fun FeatureValueRow(
    label: String,
    value: String,
    enabled: Boolean,
    onClick: () -> Unit,
    hint: String? = null,
    showChevron: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (hint != null) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun StatusPill(connected: Boolean, busy: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val color = when {
        busy -> Amber
        connected -> Success
        else -> scheme.onSurfaceVariant
    }
    // The green stays on the dot only: as text on a 10 % tint of itself it
    // lands at 3.9:1, under the 4.5:1 floor.
    val labelColor = if (busy || connected) scheme.onSurface else scheme.onSurfaceVariant
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.10f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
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
                color = labelColor,
            )
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall.copy(letterSpacing = 0.sp),
        color = MaterialTheme.colorScheme.onSurface,
    )
}
