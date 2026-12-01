package com.airbuds.companion.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.airbuds.companion.model.AncMode
import com.airbuds.companion.ui.iconRes
import com.airbuds.companion.ui.labelRes

/**
 * Font scale at which the three labels stop fitting side by side.
 *
 * "Noise Cancelling" needs about 1.2 times its normal width, and at that point
 * a segment is already narrower than the text, so the labels ellipsize.
 */
private const val STACK_ABOVE_FONT_SCALE = 1.2f

/** Four modes are laid out as a 2x2 grid instead of one crowded row. */
private const val SEGMENTS_PER_ROW = 2

/**
 * Picks the noise-control mode.
 *
 * [selected] is null while no mode is known — disconnected, or a firmware that
 * answers nothing — so the control never claims a mode nobody reported.
 *
 * Below [STACK_ABOVE_FONT_SCALE] this is a soft segmented control: the sliding
 * pill and flat surface read closer to iOS while staying theme-driven. Above
 * it the same three choices stack into a radio list, because two-line wrapping
 * does not save a single long word such as "Transparency".
 */
@Composable
fun AncSelector(
    selected: AncMode?,
    onSelect: (AncMode) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (LocalDensity.current.fontScale >= STACK_ABOVE_FONT_SCALE) {
        AncSelectorList(
            selected = selected,
            onSelect = onSelect,
            modifier = modifier,
            enabled = enabled,
        )
    } else {
        AncSelectorSegments(
            selected = selected,
            onSelect = onSelect,
            modifier = modifier,
            enabled = enabled,
        )
    }
}

@Composable
private fun AncSelectorSegments(
    selected: AncMode?,
    onSelect: (AncMode) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceVariant.copy(alpha = if (enabled) 0.55f else 0.3f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp)
                .selectableGroup(),
        ) {
            AncMode.entries.chunked(SEGMENTS_PER_ROW).forEachIndexed { rowIndex, modes ->
                if (rowIndex > 0) Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                ) {
                    modes.forEach { mode ->
                        AncSegment(
                            mode = mode,
                            selected = selected,
                            enabled = enabled,
                            onSelect = onSelect,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (modes.size < SEGMENTS_PER_ROW) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun AncSegment(
    mode: AncMode,
    selected: AncMode?,
    enabled: Boolean,
    onSelect: (AncMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val selectedContainer = if (scheme.surface.luminance() < 0.5f) {
        scheme.surfaceVariant
    } else {
        scheme.surface
    }
    val active = mode == selected
    val container by animateColorAsState(
        targetValue = if (active) selectedContainer else Color.Transparent,
        animationSpec = tween(200),
        label = "ancContainer",
    )
    val content by animateColorAsState(
        targetValue = if (active) scheme.onSurface else scheme.onSurfaceVariant,
        animationSpec = tween(200),
        label = "ancContent",
    )
    Box(
        modifier = modifier
            .fillMaxHeight()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(container)
            .selectable(
                selected = active,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = { onSelect(mode) },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                painter = painterResource(mode.iconRes()),
                contentDescription = null,
                tint = content.copy(alpha = if (enabled) 1f else 0.5f),
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(mode.labelRes()),
                color = content.copy(alpha = if (enabled) 1f else 0.5f),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AncSelectorList(
    selected: AncMode?,
    onSelect: (AncMode) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
    ) {
        AncMode.entries.forEachIndexed { index, mode ->
            val active = mode == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .selectable(
                        selected = active,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onSelect(mode) },
                    )
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = active, onClick = null, enabled = enabled)
                Spacer(Modifier.width(10.dp))
                Icon(
                    painter = painterResource(mode.iconRes()),
                    contentDescription = null,
                    tint = if (active) scheme.onSurface else scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(mode.labelRes()),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                    color = when {
                        !enabled -> scheme.onSurface.copy(alpha = 0.5f)
                        active -> scheme.onSurface
                        else -> scheme.onSurfaceVariant
                    },
                    maxLines = 2,
                )
            }
            if (index != AncMode.entries.lastIndex) {
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))
            }
        }
    }
}
