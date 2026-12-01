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
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.airbuds.companion.MainActivity
import com.airbuds.companion.R
import com.airbuds.companion.model.AncMode
import com.airbuds.companion.overlay.BudsStateHolder
import com.airbuds.companion.session.BudsController
import com.airbuds.companion.ui.BudsUiState
import com.airbuds.companion.ui.labelRes

/** Action key carrying the target ANC mode from a widget chip. */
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
 * Home-screen card: device, levels, mode and direct ANC chips.
 *
 * The widget is pushed from the controller's state flow, not polled, so it
 * costs nothing between battery/mode changes.
 */
class BudsWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val labels = AncMode.entries.associateWith { context.getString(it.labelRes()) }
        val appName = context.getString(R.string.app_name)
        val openLabel = context.getString(R.string.widget_open)
        val notConnected = context.getString(R.string.status_not_connected)
        val connected = context.getString(R.string.status_connected)
        val caseLabel = context.getString(R.string.battery_case)
        val openIntent = Intent(context, MainActivity::class.java)
        provideContent {
            val state by BudsStateHolder.state.collectAsState()
            WidgetContent(
                state = state,
                labels = labels,
                appName = appName,
                openLabel = openLabel,
                notConnected = notConnected,
                connected = connected,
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
    notConnected: String,
    connected: String,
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
            Row(
                modifier = GlanceModifier.defaultWeight(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = state.deviceName ?: appName,
                    style = TextStyle(
                        color = WidgetInk,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                if (state.connected) {
                    Spacer(GlanceModifier.width(6.dp))
                    Text(
                        text = "●",
                        style = TextStyle(color = WidgetGreen, fontSize = 9.sp),
                    )
                    Spacer(GlanceModifier.width(4.dp))
                    Text(
                        text = connected,
                        style = TextStyle(color = WidgetMuted, fontSize = 11.sp),
                        maxLines = 1,
                    )
                }
            }
            Image(
                provider = ImageProvider(R.drawable.ic_widget_buds),
                contentDescription = null,
                modifier = GlanceModifier.size(28.dp),
            )
        }

        Spacer(GlanceModifier.height(6.dp))

        if (!state.connected) {
            Text(
                text = notConnected,
                style = TextStyle(color = WidgetMuted, fontSize = 13.sp),
            )
            Spacer(GlanceModifier.height(4.dp))
            Text(
                text = openLabel,
                modifier = GlanceModifier.clickable(actionStartActivity(openIntent)),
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
                label = "L",
                level = state.battery.displayLeftPercent,
                modifier = GlanceModifier.defaultWeight(),
            )
            Battery(
                label = "R",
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
                AncMode.entries.forEachIndexed { index, item ->
                    if (index > 0) Spacer(GlanceModifier.width(6.dp))
                    AncChip(
                        mode = item,
                        label = labels[item] ?: item.name,
                        selected = item == mode,
                        modifier = GlanceModifier.defaultWeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun Battery(label: String, level: Int?, modifier: GlanceModifier) {
    Column(modifier) {
        Text(
            text = label.uppercase(),
            style = TextStyle(color = WidgetMuted, fontSize = 10.sp),
        )
        Text(
            text = level?.let { "$it%" } ?: "—",
            style = TextStyle(
                color = batteryColor(level),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            ),
        )
    }
}

@Composable
private fun AncChip(
    mode: AncMode,
    label: String,
    selected: Boolean,
    modifier: GlanceModifier,
) {
    Box(
        modifier = modifier
            .background(if (selected) WidgetAccent else WidgetChip)
            .cornerRadius(12.dp)
            .clickable(
                actionRunCallback<AncActionCallback>(
                    actionParametersOf(ANC_MODE_KEY to mode.name),
                ),
            )
            .height(44.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            modifier = GlanceModifier.fillMaxWidth().padding(horizontal = 4.dp),
            style = TextStyle(
                color = if (selected) WidgetOnAccent else WidgetMuted,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            ),
            maxLines = 2,
        )
    }
}

private fun batteryColor(level: Int?): ColorProvider = when {
    level == null -> WidgetMuted
    level <= 10 -> WidgetRed
    level <= 20 -> WidgetAmber
    else -> WidgetGreen
}

// Fixed brand palette: the widget is a physical card, not a themed screen.
private val WidgetInk = ColorProvider(Color(0xFF201B15))
private val WidgetMuted = ColorProvider(Color(0xFF6B6154))
private val WidgetAccent = ColorProvider(Color(0xFFA85E17))
private val WidgetOnAccent = ColorProvider(Color(0xFFFFF8EE))
private val WidgetChip = ColorProvider(Color(0xCCFFFFFF))
private val WidgetGreen = ColorProvider(Color(0xFF4E7A4B))
private val WidgetAmber = ColorProvider(Color(0xFFD98324))
private val WidgetRed = ColorProvider(Color(0xFFB3412E))
