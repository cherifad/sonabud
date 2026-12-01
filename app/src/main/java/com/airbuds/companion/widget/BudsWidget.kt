package com.airbuds.companion.widget

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.airbuds.companion.MainActivity
import com.airbuds.companion.R
import com.airbuds.companion.model.AncMode
import com.airbuds.companion.overlay.BudsStateHolder
import com.airbuds.companion.session.BudsController
import com.airbuds.companion.ui.BudsUiState
import com.airbuds.companion.ui.labelRes

/** Action key carrying the target ANC mode from a widget segment. */
val ANC_MODE_KEY = ActionParameters.Key<String>("anc_mode")

/** Applies a mode chosen from the widget. */
class AncActionCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val mode = parameters[ANC_MODE_KEY]
            ?.let { runCatching { AncMode.valueOf(it) }.getOrNull() }
            ?: return
        val application = context.applicationContext as? Application ?: return
        // Only act on a live session; a stale widget must not wake a dead one.
        if (!BudsStateHolder.state.value.connected) return
        BudsController.get(application).setAnc(mode)
    }
}

/**
 * Home-screen card in the app's editorial style: cream surface, outline,
 * serif title, status pill and the same segmented control as the app.
 *
 * The widget is pushed from the controller's state flow and observes it with
 * collectAsState, so it recomposes without waiting for a new remote session.
 */
class BudsWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val labels = AncMode.entries.associateWith { context.getString(it.labelRes()) }
        val appName = context.getString(R.string.app_name)
        val openLabel = context.getString(R.string.widget_open)
        val connectedLabel = context.getString(R.string.status_connected)
        val notConnectedLabel = context.getString(R.string.status_not_connected)
        val leftLabel = context.getString(R.string.battery_left_short)
        val rightLabel = context.getString(R.string.battery_right_short)
        val caseLabel = context.getString(R.string.battery_case)
        val openIntent = Intent(context, MainActivity::class.java)
        provideContent {
            val state by BudsStateHolder.state.collectAsState()
            WidgetContent(
                state = state,
                labels = labels,
                appName = appName,
                openLabel = openLabel,
                connectedLabel = connectedLabel,
                notConnectedLabel = notConnectedLabel,
                leftLabel = leftLabel,
                rightLabel = rightLabel,
                caseLabel = caseLabel,
                openIntent = openIntent,
            )
        }
    }
}

class BudsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BudsWidget()
}

@Composable
private fun WidgetContent(
    state: BudsUiState,
    labels: Map<AncMode, String>,
    appName: String,
    openLabel: String,
    connectedLabel: String,
    notConnectedLabel: String,
    leftLabel: String,
    rightLabel: String,
    caseLabel: String,
    openIntent: Intent,
) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ImageProvider(R.drawable.widget_background))
            .padding(12.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = state.deviceName ?: appName,
                modifier = GlanceModifier.defaultWeight(),
                style = TextStyle(
                    color = WidgetInk,
                    fontSize = 20.sp,
                    fontFamily = FontFamily("serif"),
                    fontWeight = FontWeight.Normal,
                ),
                maxLines = 1,
            )
            StatusPill(
                label = if (state.connected) connectedLabel else notConnectedLabel,
                connected = state.connected,
            )
            Spacer(GlanceModifier.width(6.dp))
            Box(
                modifier = GlanceModifier
                    .size(32.dp)
                    .background(WidgetSoft)
                    .cornerRadius(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_buds),
                    contentDescription = null,
                    modifier = GlanceModifier.size(20.dp),
                )
            }
        }

        Spacer(GlanceModifier.height(6.dp))

        if (!state.connected) {
            Spacer(GlanceModifier.height(4.dp))
            Text(
                text = openLabel,
                modifier = GlanceModifier
                    .clickable(actionStartActivity(openIntent))
                    .padding(vertical = 4.dp),
                style = TextStyle(
                    color = WidgetAccent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                ),
            )
            return@Column
        }

        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Battery(
                label = leftLabel,
                level = state.battery.displayLeftPercent,
                modifier = GlanceModifier.defaultWeight(),
            )
            Battery(
                label = rightLabel,
                level = state.battery.displayRightPercent,
                modifier = GlanceModifier.defaultWeight(),
            )
            Battery(
                label = caseLabel,
                level = state.battery.casePercent,
                modifier = GlanceModifier.defaultWeight(),
            )
        }

        Spacer(GlanceModifier.defaultWeight())

        val mode = state.anc.takeIf { state.ancAvailable }
        if (mode != null) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = labels[mode] ?: mode.name,
                    modifier = GlanceModifier.defaultWeight(),
                    style = TextStyle(
                        color = WidgetAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 2,
                )
                Row(
                    modifier = GlanceModifier
                        .background(WidgetTrack)
                        .cornerRadius(14.dp)
                        .padding(3.dp),
                ) {
                    AncMode.entries.forEach { item ->
                        ModeIcon(
                            mode = item,
                            label = labels[item] ?: item.name,
                            selected = item == mode,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(label: String, connected: Boolean) {
    Row(
        modifier = GlanceModifier
            .background(if (connected) WidgetStatusBg else WidgetTrack)
            .cornerRadius(20.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = GlanceModifier
                .size(6.dp)
                .background(if (connected) WidgetGreen else WidgetMuted)
                .cornerRadius(3.dp),
        ) {}
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = label,
            style = TextStyle(color = WidgetInk, fontSize = 10.sp),
            maxLines = 1,
        )
    }
}

@Composable
private fun Battery(label: String, level: Int?, modifier: GlanceModifier) {
    Column(modifier) {
        Text(
            text = label.uppercase(),
            style = TextStyle(color = WidgetMuted, fontSize = 9.sp),
            maxLines = 1,
        )
        Text(
            text = level?.let { "$it%" } ?: "—",
            style = TextStyle(
                color = batteryColor(level),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            ),
        )
    }
}

@Composable
private fun ModeIcon(mode: AncMode, label: String, selected: Boolean) {
    Box(
        modifier = GlanceModifier
            .size(42.dp)
            .background(if (selected) WidgetSurface else WidgetTrack)
            .cornerRadius(11.dp)
            .clickable(
                actionRunCallback<AncActionCallback>(
                    actionParametersOf(ANC_MODE_KEY to mode.name),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(mode.iconRes()),
            contentDescription = label,
            modifier = GlanceModifier.size(22.dp),
        )
    }
}

private fun AncMode.iconRes(): Int = when (this) {
    AncMode.NoiseCancelling -> R.drawable.ic_mode_anc
    AncMode.Transparency -> R.drawable.ic_mode_transparency
    AncMode.Adaptive -> R.drawable.ic_mode_adaptive
    AncMode.Off -> R.drawable.ic_mode_off
}

private fun batteryColor(level: Int?): ColorProvider = when {
    level == null -> WidgetMuted
    level <= 10 -> WidgetRed
    level <= 20 -> WidgetAmber
    else -> WidgetGreen
}

// App palette: cream surfaces, warm ink and the same accent/success colours.
private val WidgetInk = ColorProvider(Color(0xFF201B15))
private val WidgetMuted = ColorProvider(Color(0xFF6B6154))
private val WidgetAccent = ColorProvider(Color(0xFFA85E17))
private val WidgetSurface = ColorProvider(Color(0xFFFFFCF7))
private val WidgetTrack = ColorProvider(Color(0xFFEDE6DA))
private val WidgetSoft = ColorProvider(Color(0xFFF6DDBE))
private val WidgetStatusBg = ColorProvider(Color(0xFFE3E8DC))
private val WidgetGreen = ColorProvider(Color(0xFF4E7A4B))
private val WidgetAmber = ColorProvider(Color(0xFFD98324))
private val WidgetRed = ColorProvider(Color(0xFFB3412E))
