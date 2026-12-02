package com.airbuds.companion.overlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.airbuds.companion.MainActivity
import com.airbuds.companion.data.preferences.AppLocales
import com.airbuds.companion.R
import com.airbuds.companion.data.preferences.AppPreferences
import com.airbuds.companion.data.preferences.ThemeMode
import com.airbuds.companion.domain.model.BudsBattery
import com.airbuds.companion.domain.model.BudsConnection
import com.airbuds.companion.model.AncMode
import com.airbuds.companion.ui.BudsUiState
import com.airbuds.companion.ui.OverlayPopupContent
import com.airbuds.companion.ui.labelRes
import com.airbuds.companion.session.BudsController
import com.airbuds.companion.ui.theme.BudsTheme

/**
 * Foreground service that hosts the earbud card over other apps.
 *
 * It is also the process anchor for the BLE session: Android refuses to start a
 * foreground service from the background, so the app starts this one while it
 * is in front and keeps it alive afterwards.
 */
class BudsOverlayService : Service() {

    // The card and the notification are localized with the rest of the app.
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocales.wrap(newBase))
    }

    /**
     * Keeps the session alive for the whole process.
     *
     * Android refuses to start a foreground service from the background, so
     * this one is started while the app is in front and must be the owner that
     * lets the session outlive the activity.
     */
    private val controller by lazy { BudsController.get(application) }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    private val windowManager: WindowManager
        get() = requireNotNull(getSystemService(WindowManager::class.java)) {
            "WindowManager is not available"
        }

    private var overlayView: ComposeView? = null
    private var slidingOut = false
    private var pendingRemove: Runnable? = null

    /** Drives the Compose slide; false also means the card is on its way out. */
    private val cardShown = MutableStateFlow(false)
    private var sessionJob: Job? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var foregroundStarted = false
    private var lastNotificationKey: String? = null
    private var lowBatteryAlerted = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        // Touching the controller is what starts the background session.
        controller
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregroundStarted) {
            val state = BudsStateHolder.state.value
            try {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    buildNotification(state),
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                    } else {
                        0
                    },
                )
                foregroundStarted = true
                lastNotificationKey = notificationKey(state)
            } catch (error: SecurityException) {
                // Android 14 requires the connected-device FGS prerequisites.
                Log.e(TAG, "Foreground service could not start", error)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        // Stay alive as long as the session is up: from here on the window can
        // be shown from the background, which starting the service could not.
        // Without the draw permission the service still keeps the session alive.
        observeSession()
        when (intent?.action) {
            ACTION_SHOW -> if (OverlayPermission.canDraw(this)) showOverlay()
            ACTION_HIDE -> hideOverlay()
            ACTION_SET_ANC -> {
                val mode = intent.getStringExtra(EXTRA_ANC)?.let {
                    runCatching { AncMode.valueOf(it) }.getOrNull()
                }
                if (mode != null) BudsStateHolder.onAncSelected?.invoke(mode)
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Shows the card whenever the session asks for it, and dies with the session. */
    private fun observeSession() {
        sessionJob?.cancel()
        sessionJob = CoroutineScope(Dispatchers.Main).launch {
            // Keep running while the app exists: Android refuses to start a
            // foreground service from the background, so this one is started
            // from the foreground and must survive a disconnect to be able to
            // show the card when the earbuds come back.
            BudsStateHolder.state.collect { state ->
                if (!state.connected) hideOverlay()
                updateNotification(state)
                maybeLowBatteryAlert(state)
            }
        }
    }

    override fun onDestroy() {
        sessionJob?.cancel()
        removeOverlayNow()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun showOverlay(): Boolean {
        if (overlayView != null) {
            // A show can arrive while the previous card is still sliding out.
            if (slidingOut) {
                slidingOut = false
                pendingRemove?.let { handler.removeCallbacks(it) }
                pendingRemove = null
                cardShown.value = true
            }
            return true
        }
        Log.i(TAG, "adding overlay window")

        val owner = OverlayLifecycleOwner()
        val view = ComposeView(this).apply {
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed,
            )
            setContent {
                val themeMode = remember { AppPreferences(this@BudsOverlayService).themeMode }
                val darkTheme = when (themeMode) {
                    ThemeMode.System -> isSystemInDarkTheme()
                    ThemeMode.Light -> false
                    ThemeMode.Dark -> true
                }
                BudsTheme(darkTheme = darkTheme) {
                    val state by BudsStateHolder.state.collectAsState()
                    val shown by cardShown.collectAsState()
                    val density = LocalDensity.current
                    val distance = remember(density) {
                        with(density) { SLIDE_DISTANCE_DP.dp.toPx() }
                    }
                    // Starts below the card's own window surface, so the first
                    // frame is invisible and the card rises from the bottom.
                    val offset = remember { Animatable(distance) }
                    // A window created in the background needs a moment before
                    // its first frame is actually on screen. Starting the slide
                    // at composition time made it finish before the card was
                    // visible, which is why it still looked like a pop outside
                    // the app.
                    var drawn by remember { mutableStateOf(false) }
                    LaunchedEffect(shown, drawn) {
                        if (!drawn) return@LaunchedEffect
                        offset.animateTo(
                            targetValue = if (shown) 0f else distance,
                            animationSpec = tween(
                                durationMillis = (if (shown) SLIDE_IN_MS else SLIDE_OUT_MS).toInt(),
                                easing = FastOutSlowInEasing,
                            ),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer { translationY = offset.value }
                            .drawWithContent {
                                if (!drawn) drawn = true
                                drawContent()
                            },
                    ) {
                        OverlayPopupContent(
                            state = state,
                            onAncChange = { mode -> BudsStateHolder.onAncSelected?.invoke(mode) },
                            onDismiss = { hideOverlay() },
                        )
                    }
                }
            }
        }

        view.setViewTreeLifecycleOwner(owner)
        view.setViewTreeViewModelStoreOwner(owner)
        view.setViewTreeSavedStateRegistryOwner(owner)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        }

        try {
            windowManager.addView(view, params)
        } catch (error: WindowManager.BadTokenException) {
            Log.e(TAG, "Overlay token was rejected", error)
            owner.destroy()
            return false
        } catch (error: SecurityException) {
            Log.e(TAG, "Overlay permission was revoked", error)
            owner.destroy()
            return false
        }

        owner.create()
        owner.start()
        owner.resume()
        overlayView = view
        lifecycleOwner = owner
        cardShown.value = true
        return true
    }

    /** Slides the card out, then removes it; the service keeps running. */
    private fun hideOverlay() {
        if (overlayView == null || slidingOut) return
        slidingOut = true
        cardShown.value = false
        val remove = Runnable { if (slidingOut) removeOverlayNow() }
        pendingRemove = remove
        handler.postDelayed(remove, SLIDE_OUT_MS + 40L)
    }

    private fun removeOverlayNow() {
        pendingRemove?.let { handler.removeCallbacks(it) }
        pendingRemove = null
        cardShown.value = false
        val view = overlayView
        if (view != null && view.isAttachedToWindow) {
            runCatching { windowManager.removeView(view) }
        }
        lifecycleOwner?.destroy()
        overlayView = null
        lifecycleOwner = null
        slidingOut = false
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.overlay_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
        manager.createNotificationChannel(
            NotificationChannel(
                ALERT_CHANNEL_ID,
                getString(R.string.battery_low_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                setShowBadge(true)
            },
        )
    }

    private fun buildNotification(state: BudsUiState?): Notification {
        val title = state?.deviceName ?: getString(R.string.app_name)
        val text = if (state != null) sessionSummary(state) else getString(R.string.overlay_notification_text)
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_buds)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(launchIntent())
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setOngoing(true)

        if (state?.connected == true && state.ancAvailable) {
            builder.addAction(ancAction(AncMode.NoiseCancelling))
            builder.addAction(ancAction(AncMode.Transparency))
            builder.addAction(ancAction(AncMode.Off))
        }
        return builder.build()
    }

    private fun notificationKey(state: BudsUiState): String =
        listOf(
            state.deviceName,
            state.connected,
            state.ancAvailable,
            state.anc,
            state.battery.displayLeftPercent,
            state.battery.displayRightPercent,
            state.battery.casePercent,
        ).joinToString("|")

    private fun sessionSummary(state: BudsUiState): String {
        val parts = buildList {
            val battery = batterySummary(state)
            if (battery.isNotEmpty()) add(battery)
            if (state.ancAvailable) add(getString(state.anc.labelRes()))
            if (!state.connected) add(getString(R.string.status_not_connected))
        }
        return parts.joinToString(" · ").ifEmpty { getString(R.string.overlay_notification_text) }
    }

    private fun batterySummary(state: BudsUiState): String = buildList {
        state.battery.displayLeftPercent?.let {
            add("${getString(R.string.battery_left_short)} $it%")
        }
        state.battery.displayRightPercent?.let {
            add("${getString(R.string.battery_right_short)} $it%")
        }
        state.battery.casePercent?.let {
            add("${getString(R.string.battery_case)} $it%")
        }
    }.joinToString(" · ")

    @SuppressLint("MissingPermission")
    private fun updateNotification(state: BudsUiState) {
        if (!foregroundStarted) return
        val key = notificationKey(state)
        if (key == lastNotificationKey) return
        lastNotificationKey = key
        runCatching {
            NotificationManagerCompat.from(this)
                .notify(NOTIFICATION_ID, buildNotification(state))
        }.onFailure { Log.w(TAG, "Cannot update the session notification", it) }
    }

    @SuppressLint("MissingPermission")
    private fun maybeLowBatteryAlert(state: BudsUiState) {
        if (!state.connected) {
            lowBatteryAlerted = false
            return
        }
        val levels = listOfNotNull(
            state.battery.displayLeftPercent,
            state.battery.displayRightPercent,
            state.battery.casePercent,
        )
        if (levels.isEmpty()) return
        val lowest = levels.min()
        if (lowest > LOW_BATTERY_RESET) {
            lowBatteryAlerted = false
            return
        }
        if (lowest > LOW_BATTERY_THRESHOLD || lowBatteryAlerted) return
        lowBatteryAlerted = true

        val text = batterySummary(state)
        val notification = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_buds)
            .setContentTitle(getString(R.string.battery_low_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(launchIntent())
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching {
            NotificationManagerCompat.from(this).notify(ALERT_NOTIFICATION_ID, notification)
        }.onFailure { Log.w(TAG, "Cannot post the low-battery alert", it) }
    }

    private fun ancAction(mode: AncMode): NotificationCompat.Action {
        val intent = Intent(this, BudsOverlayService::class.java)
            .setAction(ACTION_SET_ANC)
            .putExtra(EXTRA_ANC, mode.name)
        val pending = PendingIntent.getService(
            this,
            mode.ordinal + ACTION_REQUEST_OFFSET,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Action(0, getString(mode.labelRes()), pending)
    }

    private fun launchIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val TAG = "BudsOverlayService"
        private const val CHANNEL_ID = "buds_overlay"
        private const val ALERT_CHANNEL_ID = "buds_alerts"
        private const val SLIDE_IN_MS = 320L
        private const val SLIDE_OUT_MS = 220L

        /** Initial translation; larger than the card, so it starts hidden. */
        private const val SLIDE_DISTANCE_DP = 700f
        private const val ACTION_SHOW = "com.airbuds.companion.action.SHOW_OVERLAY"
        private const val ACTION_HIDE = "com.airbuds.companion.action.HIDE_OVERLAY"
        private const val ACTION_SET_ANC = "com.airbuds.companion.action.SET_ANC"
        private const val EXTRA_ANC = "anc_mode"
        private const val NOTIFICATION_ID = 41
        private const val ALERT_NOTIFICATION_ID = 42
        private const val ACTION_REQUEST_OFFSET = 100
        private const val LOW_BATTERY_THRESHOLD = 20
        private const val LOW_BATTERY_RESET = 25

        /** Ensures the service is running (call from the foreground). */
        fun start(context: Context) {
            val intent = Intent(context, BudsOverlayService::class.java)
            runCatching { context.startForegroundService(intent) }
                .onFailure { Log.w(TAG, "Overlay service refused to start", it) }
        }

        /** Asks the already-running service to show the card. */
        fun show(context: Context) {
            val intent = Intent(context, BudsOverlayService::class.java).setAction(ACTION_SHOW)
            // An existing foreground service accepts startService; rewriting it
            // as startForegroundService would count as a background start.
            runCatching { context.startService(intent) }
                .onFailure {
                    Log.w(TAG, "Overlay show refused, retrying as foreground start", it)
                    runCatching { context.startForegroundService(intent) }
                        .onFailure { error ->
                            Log.w(TAG, "Overlay service refused to show", error)
                        }
                }
        }

        /** Hides the card without stopping the service (app came to the front). */
        fun hide(context: Context) {
            val intent = Intent(context, BudsOverlayService::class.java)
                .setAction(ACTION_HIDE)
            // Called while the app is in the foreground, so starting or
            // touching its own foreground service is allowed.
            runCatching { context.startService(intent) }
                .onFailure { Log.w(TAG, "Overlay hide refused", it) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, BudsOverlayService::class.java)
            context.stopService(intent)
        }
    }
}
