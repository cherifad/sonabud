package com.airbuds.companion.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import android.text.format.DateUtils
import com.airbuds.companion.R
import com.airbuds.companion.ui.BudsUiState
import com.airbuds.companion.ui.theme.AccentAmber
import com.airbuds.companion.ui.theme.AccentGreen
import com.airbuds.companion.ui.theme.AccentRed
import kotlinx.coroutines.delay

/**
 * Levels are not all warnings: a healthy earbud used to be painted amber,
 * which read like a low-battery warning at 80 %. Red is critical, amber is
 * "charge soon", green is everything else.
 */
/**
 * A "now" that advances once a minute, so a "last seen 12 min ago" caption
 * does not freeze while the card stays open.
 */
@Composable
fun rememberMinuteNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            now = System.currentTimeMillis()
        }
    }
    return now
}

/**
 * Caption for a case level that is no longer live.
 *
 * The case cannot be polled: `0x0CD6` covers the earbuds only, and the case
 * value arrives in the `0x2100` status stream when the buds talk to the case.
 * After ten minutes the value is the last known one, and saying so is more
 * honest than presenting it as current.
 */
@Composable
fun caseLastSeenNote(state: BudsUiState, now: Long): String? {
    if (!state.caseIsStale(now)) return null
    val reportedAt = state.caseUpdatedAt ?: return null
    val relative = DateUtils.getRelativeTimeSpanString(
        reportedAt,
        now,
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE,
    )
    return stringResource(R.string.battery_case_last_seen, relative)
}

fun batteryColor(level: Int): Color = when {
    level <= 10 -> AccentRed
    level <= 20 -> AccentAmber
    else -> AccentGreen
}

/**
 * Vertical iOS-style battery glyph. The fill animates from empty whenever the
 * glyph enters composition, which makes the popup feel alive on every open.
 */
@Composable
fun BatteryPill(level: Int?, modifier: Modifier = Modifier) {
    val outline = MaterialTheme.colorScheme.outline
    val fillColor = level?.let { batteryColor(it) } ?: MaterialTheme.colorScheme.outlineVariant
    var target by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(level) {
        target = ((level ?: 0) / 100f).coerceIn(0f, 1f)
    }
    val fill by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(
            durationMillis = 650,
            delayMillis = 120,
            easing = FastOutSlowInEasing,
        ),
        label = "batteryFill",
    )

    Canvas(modifier.size(width = 27.dp, height = 50.dp)) {
        val capWidth = size.width * 0.36f
        val capHeight = 3.5.dp.toPx()
        val gap = 2.dp.toPx()
        val bodyTop = capHeight + gap
        val bodyHeight = size.height - bodyTop
        val radius = 5.dp.toPx()
        val strokeWidth = 1.5.dp.toPx()

        drawRoundRect(
            color = outline,
            topLeft = Offset((size.width - capWidth) / 2f, 0f),
            size = Size(capWidth, capHeight),
            cornerRadius = CornerRadius(1.5.dp.toPx()),
        )
        drawRoundRect(
            color = outline,
            topLeft = Offset(0f, bodyTop),
            size = Size(size.width, bodyHeight),
            cornerRadius = CornerRadius(radius),
            style = Stroke(width = strokeWidth),
        )

        val inset = 3.5.dp.toPx()
        val innerWidth = size.width - inset * 2f
        val innerHeight = (bodyHeight - inset * 2f) * fill
        if (innerHeight > 0.5f) {
            drawRoundRect(
                color = fillColor,
                topLeft = Offset(inset, bodyTop + bodyHeight - inset - innerHeight),
                size = Size(innerWidth, innerHeight),
                cornerRadius = CornerRadius(radius * 0.55f),
            )
        }
    }
}

@Composable
fun BatteryRow(
    label: String,
    level: Int?,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
) {
    val color = level?.let { batteryColor(it) } ?: MaterialTheme.colorScheme.outlineVariant
    val pulse by rememberInfiniteTransition(label = "batteryLoading").animateFloat(
        initialValue = 0.30f,
        targetValue = 0.70f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "batteryPulse",
    )
    val trackColor = if (loading) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = pulse)
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Box(
            modifier = Modifier
                .width(96.dp)
                .height(6.dp)
                .clip(CircleShape)
                .background(trackColor),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(if (loading) 0f else ((level ?: 0) / 100f).coerceIn(0f, 1f))
                    .clip(CircleShape)
                    .background(color),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = when {
                loading -> stringResource(R.string.battery_loading)
                level != null -> stringResource(R.string.battery_percent, level)
                else -> stringResource(R.string.battery_unknown)
            },
            modifier = Modifier.width(46.dp),
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
