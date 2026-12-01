package com.airbuds.companion.widget

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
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
import androidx.glance.ColorFilter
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
import com.airbuds.companion.data.preferences.AppPreferences
import com.airbuds.companion.data.preferences.ThemeMode
import com.airbuds.companion.model.AncMode
import com.airbuds.companion.overlay.BudsStateHolder
import com.airbuds.companion.session.BudsController
import com.airbuds.companion.ui.BudsUiState
import com.airbuds.companion.ui.iconRes
import com.airbuds.companion.ui.labelRes
import com.airbuds.companion.ui.theme.Amber
import com.airbuds.companion.ui.theme.AmberInk
import com.airbuds.companion.ui.theme.AmberSoft
import com.airbuds.companion.ui.theme.Brick
import com.airbuds.companion.ui.theme.Espresso
import com.airbuds.companion.ui.theme.SchemeDark
import com.airbuds.companion.ui.theme.SchemeLight
import com.airbuds.companion.ui.theme.Success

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
 * Home-screen card in the app's editorial style: warm surface, outline, serif
 * title, status pill and the same mode icons as the app.
 *
 * The palette follows the in-app theme setting (System / Light / Dark), not just
 * the system night mode, so the card matches the app. Glance has no tintable
 * surfaces, so the card background is one of two shape drawables and the icons
 * are tinted with [ColorFilter].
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
            // Read the palette here, not in provideGlance: Glance reuses the
            // session's composable for later updates, so a value captured
            // outside would freeze the first render's theme.
            val palette = widgetPalette(context)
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
                palette = palette,
            )
        }
    }
}

class BudsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BudsWidget()
}

/**
 * Picks the card colours from the app preference, falling back to the system
 * night mode for [ThemeMode.System].
 */
private fun widgetPalette(context: Context): WidgetPalette {
    val night = context.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val dark = when (AppPreferences(context).themeMode) {
        ThemeMode.System -> night
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    return if (dark) DarkPalette else LightPalette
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
    palette: WidgetPalette,
) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ImageProvider(palette.backgroundRes))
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
                    color = palette.ink,
                    fontSize = 20.sp,
                    fontFamily = FontFamily("serif"),
                    fontWeight = FontWeight.Normal,
                ),
                maxLines = 1,
            )
            StatusPill(
                label = if (state.connected) connectedLabel else notConnectedLabel,
                connected = state.connected,
                palette = palette,
            )
            Spacer(GlanceModifier.width(6.dp))
            Box(
                modifier = GlanceModifier
                    .size(32.dp)
                    .background(palette.soft)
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
                    color = palette.accent,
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
                palette = palette,
            )
            Battery(
                label = rightLabel,
                level = state.battery.displayRightPercent,
                modifier = GlanceModifier.defaultWeight(),
                palette = palette,
            )
            Battery(
                label = caseLabel,
                level = state.battery.casePercent,
                modifier = GlanceModifier.defaultWeight(),
                palette = palette,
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
                        color = palette.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 2,
                )
                Row(
                    modifier = GlanceModifier
                        .background(palette.track)
                        .cornerRadius(14.dp)
                        .padding(3.dp),
                ) {
                    AncMode.entries.forEach { item ->
                        ModeIcon(
                            mode = item,
                            label = labels[item] ?: item.name,
                            selected = item == mode,
                            palette = palette,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(label: String, connected: Boolean, palette: WidgetPalette) {
    Row(
        modifier = GlanceModifier
            .background(if (connected) palette.statusBg else palette.track)
            .cornerRadius(20.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = GlanceModifier
                .size(6.dp)
                .background(if (connected) palette.green else palette.muted)
                .cornerRadius(3.dp),
        ) {}
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = label,
            style = TextStyle(color = palette.ink, fontSize = 10.sp),
            maxLines = 1,
        )
    }
}

@Composable
private fun Battery(
    label: String,
    level: Int?,
    modifier: GlanceModifier,
    palette: WidgetPalette,
) {
    Column(modifier) {
        Text(
            text = label.uppercase(),
            style = TextStyle(color = palette.muted, fontSize = 9.sp),
            maxLines = 1,
        )
        Text(
            text = level?.let { "$it%" } ?: "—",
            style = TextStyle(
                color = batteryColor(level, palette),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            ),
        )
    }
}

@Composable
private fun ModeIcon(
    mode: AncMode,
    label: String,
    selected: Boolean,
    palette: WidgetPalette,
) {
    Box(
        modifier = GlanceModifier
            .size(42.dp)
            .background(if (selected) palette.surface else palette.track)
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
            // The drawables are ink-coloured; tinting keeps one asset per mode.
            colorFilter = ColorFilter.tint(palette.ink),
        )
    }
}

private fun batteryColor(level: Int?, palette: WidgetPalette): ColorProvider = when {
    level == null -> palette.muted
    level <= 10 -> palette.red
    level <= 20 -> palette.amber
    else -> palette.green
}

/**
 * Colours of one card variant.
 *
 * The light values are the app's reference palette; the dark ones mirror
 * `SchemeDark`, so the card stays a warm charcoal rather than an OLED black.
 */
private data class WidgetPalette(
    val ink: ColorProvider,
    val muted: ColorProvider,
    val accent: ColorProvider,
    val surface: ColorProvider,
    val track: ColorProvider,
    val soft: ColorProvider,
    val statusBg: ColorProvider,
    val green: ColorProvider,
    val amber: ColorProvider,
    val red: ColorProvider,
    val backgroundRes: Int,
)

private val LightPalette = WidgetPalette(
    ink = ColorProvider(Espresso),
    muted = ColorProvider(SchemeLight.onSurfaceVariant),
    accent = ColorProvider(AmberInk),
    surface = ColorProvider(SchemeLight.surface),
    track = ColorProvider(SchemeLight.surfaceVariant),
    soft = ColorProvider(AmberSoft),
    statusBg = ColorProvider(SchemeLight.secondaryContainer),
    green = ColorProvider(Success),
    amber = ColorProvider(Amber),
    red = ColorProvider(Brick),
    backgroundRes = R.drawable.widget_background,
)

private val DarkPalette = WidgetPalette(
    ink = ColorProvider(SchemeDark.onSurface),
    muted = ColorProvider(SchemeDark.onSurfaceVariant),
    accent = ColorProvider(SchemeDark.primary),
    surface = ColorProvider(SchemeDark.surfaceContainerHighest),
    track = ColorProvider(SchemeDark.surfaceContainerHigh),
    soft = ColorProvider(SchemeDark.primaryContainer),
    statusBg = ColorProvider(SchemeDark.secondaryContainer),
    green = ColorProvider(SchemeDark.secondary),
    amber = ColorProvider(Amber),
    red = ColorProvider(SchemeDark.error),
    backgroundRes = R.drawable.widget_background_dark,
)
