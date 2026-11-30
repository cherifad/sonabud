package com.airbuds.companion.overlay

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
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.airbuds.companion.MainActivity
import com.airbuds.companion.R
import com.airbuds.companion.domain.model.BudsBattery
import com.airbuds.companion.domain.model.BudsConnection
import com.airbuds.companion.model.AncMode
import com.airbuds.companion.ui.BudsUiState
import com.airbuds.companion.ui.OverlayPopupContent
import com.airbuds.companion.session.BudsController
import com.airbuds.companion.ui.theme.BudsTheme

/**
 * Debug foreground service that hosts the popup in a system overlay.
 *
 * This is a spike: the card uses mocked [BudsUiState] so the window, permission
 * and notification path can be validated on a real device before wiring the
 * BLE state.
 */
class BudsOverlayService : Service() {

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
    private var autoHide: Runnable? = null
    private var sessionJob: Job? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        // Touching the controller is what starts the background session.
        controller
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                } else {
                    0
                },
            )
        } catch (error: SecurityException) {
            // Android 14 requires the connected-device FGS prerequisites.
            Log.e(TAG, "Foreground service could not start", error)
            stopSelf()
            return START_NOT_STICKY
        }

        // Stay alive as long as the session is up: from here on the window can
        // be shown from the background, which starting the service could not.
        // Without the draw permission the service still keeps the session alive.
        observeSession()
        if (intent?.action == ACTION_SHOW && OverlayPermission.canDraw(this)) {
            showOverlay()
            scheduleAutoHide()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun scheduleAutoHide() {
        autoHide?.let { handler.removeCallbacks(it) }
        val runnable = Runnable { removeOverlay() }
        autoHide = runnable
        handler.postDelayed(runnable, AUTO_HIDE_MS)
    }

    /** Shows the card whenever the session asks for it, and dies with the session. */
    private fun observeSession() {
        sessionJob?.cancel()
        sessionJob = CoroutineScope(Dispatchers.Main).launch {
            // Keep running while the app exists: Android refuses to start a
            // foreground service from the background, so this one is started
            // from the foreground and must survive a disconnect to be able to
            // show the card when the earbuds come back.
            BudsStateHolder.state.collect { state ->
                if (!state.connected) removeOverlay()
            }
        }
    }

    override fun onDestroy() {
        sessionJob?.cancel()
        autoHide?.let { handler.removeCallbacks(it) }
        removeOverlay()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun showOverlay(): Boolean {
        if (overlayView != null) return true
        Log.i(TAG, "adding overlay window")

        val owner = OverlayLifecycleOwner()
        val view = ComposeView(this).apply {
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed,
            )
            setContent {
                BudsTheme {
                    val state by BudsStateHolder.state.collectAsState()
                    OverlayPopupContent(
                        state = state,
                        onAncChange = { mode -> BudsStateHolder.onAncSelected?.invoke(mode) },
                        onDismiss = { removeOverlay() },
                    )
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
        return true
    }

    private fun removeOverlay() {
        val view = overlayView
        if (view != null && view.isAttachedToWindow) {
            runCatching { windowManager.removeView(view) }
        }
        lifecycleOwner?.destroy()
        overlayView = null
        lifecycleOwner = null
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
    }

    private fun buildNotification() = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_buds)
        .setContentTitle(getString(R.string.overlay_notification_title))
        .setContentText(getString(R.string.overlay_notification_text))
        .setContentIntent(launchIntent())
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setOngoing(true)
        .build()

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
        private const val AUTO_HIDE_MS = 6_000L
        private const val ACTION_SHOW = "com.airbuds.companion.action.SHOW_OVERLAY"
        private const val NOTIFICATION_ID = 41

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

        fun stop(context: Context) {
            val intent = Intent(context, BudsOverlayService::class.java)
            context.stopService(intent)
        }
    }
}
