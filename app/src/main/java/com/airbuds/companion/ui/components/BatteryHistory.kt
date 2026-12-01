package com.airbuds.companion.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.airbuds.companion.R
import com.airbuds.companion.data.history.BatterySample
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val WINDOW_MS = 24 * 60 * 60 * 1000L
private const val MINUTE_MS = 60 * 1000f
private const val HOUR_MS = 60 * 60 * 1000f
private const val MAX_CHART_SAMPLES = 2_000

/** The plotted band never collapses to fewer than this many points. */
private const val MIN_BAND = 10

/**
 * The last 24 h of earbud levels as two thin lines.
 *
 * The case is deliberately left out: it only reports when the buds talk to it,
 * and its 100 → 20 sweep would squash the earbuds' slower decline into a flat
 * line. The panel above already shows the case and its age.
 *
 * The vertical band follows the readings instead of a fixed 0–100, rounded to
 * 5 % and never narrower than [MIN_BAND], so a two-point drop does not look
 * like a cliff.
 */
@Composable
fun BatteryHistoryChart(
    samples: List<BatterySample>,
    modifier: Modifier = Modifier,
) {
    val window = samples.takeLast(MAX_CHART_SAMPLES)
    if (window.size < 2) return
    val now = System.currentTimeMillis()
    val start = max(now - WINDOW_MS, window.first().at)
    val end = max(window.last().at, now)
    val span = end - start
    if (span <= 0L) return

    val levels = window.flatMap { listOfNotNull(it.left, it.right) }
    if (levels.isEmpty()) return
    var low = levels.min() - 2
    var high = levels.max() + 2
    // Keep a minimum band so a one-point dip does not fill the whole chart.
    if (high - low < MIN_BAND) {
        val extra = MIN_BAND - (high - low)
        low -= extra / 2
        high += extra - extra / 2
    }
    val bandLow = (floor(low / 5f) * 5).coerceIn(0f, 100f).toInt()
    val bandHigh = (ceil(high / 5f) * 5).coerceIn(0f, 100f).toInt()
    val bandSpan = (bandHigh - bandLow).coerceAtLeast(1)

    val scheme = MaterialTheme.colorScheme
    val leftColor = scheme.primary
    val rightColor = scheme.secondary
    // A young history is minutes old; saying "Last 1 h" would overstate it.
    val inMinutes = span < HOUR_MS
    val magnitude = if (inMinutes) {
        (span / MINUTE_MS).roundToInt().coerceAtLeast(1)
    } else {
        (span / HOUR_MS).roundToInt().coerceAtLeast(1)
    }
    val windowLabel = stringResource(
        if (inMinutes) R.string.battery_history_window_minutes else R.string.battery_history_window,
        magnitude,
    )
    val description = stringResource(
        if (inMinutes) {
            R.string.battery_history_description_minutes
        } else {
            R.string.battery_history_description
        },
        magnitude,
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = description },
        shape = RoundedCornerShape(20.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.battery_history_title),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                )
                Text(
                    text = windowLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row {
                Column(
                    modifier = Modifier
                        .width(30.dp)
                        .height(86.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    AxisLabel(bandHigh)
                    AxisLabel(bandLow)
                }
                Spacer(Modifier.width(8.dp))
                Canvas(
                    Modifier
                        .weight(1f)
                        .height(86.dp),
                ) {
                    val topInset = 4.dp.toPx()
                    val bottomInset = 4.dp.toPx()
                    val plotHeight = size.height - topInset - bottomInset
                    val width = size.width

                    drawLine(
                        color = scheme.outlineVariant,
                        start = Offset(0f, size.height - bottomInset),
                        end = Offset(width, size.height - bottomInset),
                        strokeWidth = 1.dp.toPx(),
                    )

                    val stroke = 2.dp.toPx()
                    seriesPath(window, start, span, width, topInset, plotHeight, bandLow, bandSpan) {
                        it.left
                    }?.let {
                        drawPath(
                            path = it,
                            color = leftColor,
                            style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                    seriesPath(window, start, span, width, topInset, plotHeight, bandLow, bandSpan) {
                        it.right
                    }?.let {
                        drawPath(
                            path = it,
                            color = rightColor,
                            style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.padding(start = 38.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LegendDot(leftColor, stringResource(R.string.battery_left_short))
                LegendDot(rightColor, stringResource(R.string.battery_right_short))
            }
        }
    }
}

@Composable
private fun AxisLabel(level: Int) {
    Text(
        text = stringResource(R.string.battery_percent, level),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Builds one path per run of non-null readings.
 *
 * A missing level breaks the line instead of drawing through it: an unknown
 * earbud must not look like a value.
 */
private fun seriesPath(
    samples: List<BatterySample>,
    start: Long,
    span: Long,
    width: Float,
    topInset: Float,
    plotHeight: Float,
    bandLow: Int,
    bandSpan: Int,
    selector: (BatterySample) -> Int?,
): Path? {
    val path = Path()
    var drawing = false
    samples.forEach { sample ->
        val level = selector(sample)
        if (level == null) {
            drawing = false
        } else {
            val x = ((sample.at - start).toFloat() / span) * width
            val fraction = ((level - bandLow).toFloat() / bandSpan).coerceIn(0f, 1f)
            val y = topInset + plotHeight * (1f - fraction)
            if (drawing) path.lineTo(x, y) else path.moveTo(x, y)
            drawing = true
        }
    }
    return if (drawing) path else null
}
