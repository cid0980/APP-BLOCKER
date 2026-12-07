package me.unishield.lock

import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * The blocker core — deliberately built WITHOUT the Accessibility permission
 * (that is what makes UPI / Google Pay show "payments blocked for safety").
 *
 * Uses only:
 *   - Usage access  → Android's own app-usage log tells us the moment
 *                     WhatsApp/WhatsApp Business comes to the foreground.
 *   - Display over other apps → lets us open the block page from the
 *                     background and (after the page closes) leave the app.
 *
 * No notification: this is a plain started service, not a foreground service.
 * A 1-pixel invisible overlay keeps the process alive without any UI.
 */
class GuardService : Service() {

    companion object {
        const val ACTION_CLOSE_APP = "me.unishield.lock.CLOSE_APP"
        const val ACTION_START = "me.unishield.lock.START_GUARD"
        const val ACTION_STOP = "me.unishield.lock.STOP_GUARD"
        private const val TAG = "uniShield"

        private const val POLL_MS = 350L
        private const val LOOKBACK_MS = 2_000L
        private const val BAN_COOLDOWN_MS = 11_000L

        @Volatile
        var running = false
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private var screenOn = true
    private var blockedInForeground = false
    private var banUntil = 0L

    private var keepAliveView: View? = null

    /** Pauses polling while the screen is off (battery), resumes on unlock. */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> screenOn = true
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    blockedInForeground = false
                }
            }
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            try {
                tick()
            } catch (t: Throwable) {
                Log.w(TAG, "poll failed", t)
            }
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
        )
        addKeepAliveOverlay()
        handler.post(poll)
        Log.i(TAG, "guard started (usage-access mode, no accessibility)")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CLOSE_APP -> leaveBlockedApp()
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Throwable) {
        }
        removeKeepAliveOverlay()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ------------------------------------------------------------------ detection

    private fun tick() {
        if (!screenOn) return
        val now = System.currentTimeMillis()
        if (now < banUntil) return

        val blocked = whatsappInForeground(now)
        if (blocked) {
            blockedInForeground = true
            Log.i(TAG, "WhatsApp detected in foreground -> block page")
            triggerBan()
        } else {
            blockedInForeground = false
        }
    }

    /** Reads Android's own usage log — no accessibility needed. */
    private fun whatsappInForeground(now: Long): Boolean {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return false
        return try {
            val events = usm.queryEvents(now - LOOKBACK_MS, now)
            val e = UsageEvents.Event()
            var inFg = false
            while (events != null && events.hasNextEvent() && events.getNextEvent(e)) {
                val pkg = e.packageName ?: continue
                when (e.eventType) {
                    UsageEvents.Event.MOVE_TO_FOREGROUND ->
                        if (pkg in Blocker.BLOCKED) inFg = true
                    UsageEvents.Event.MOVE_TO_BACKGROUND ->
                        if (pkg in Blocker.BLOCKED) inFg = false
                }
            }
            inFg
        } catch (t: Throwable) {
            Log.w(TAG, "usage query failed (is Usage access granted?)", t)
            false
        }
    }

    // ------------------------------------------------------------------ actions

    private fun triggerBan() {
        banUntil = System.currentTimeMillis() + BAN_COOLDOWN_MS
        try {
            startActivity(
                Intent(this, BanPageActivity::class.java)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
            )
        } catch (t: Throwable) {
            Log.w(TAG, "block page launch failed", t)
        }
    }

    /**
     * Leaves the blocked app: starts the launcher (HOME intent). This is the
     * same result as pressing Home — the only mechanism Android gives a normal
     * app for getting the user out of another app without Accessibility/root.
     */
    private fun leaveBlockedApp() {
        handler.postDelayed({
            try {
                startActivity(
                    Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                Log.i(TAG, "sent HOME to leave blocked app")
            } catch (t: Throwable) {
                Log.w(TAG, "HOME intent failed", t)
            }
            bannedRecently = System.currentTimeMillis() + BAN_COOLDOWN_MS
        }, 120)
    }

    private var bannedRecently = 0L

    // ------------------------------------------------------------------ keep-alive

    /**
     * A 1×1 invisible overlay marks the process as "perceptible" to Android,
     * so the poller is not killed while you use other apps. No UI, no icon.
     */
    private fun addKeepAliveOverlay() {
        if (!android.provider.Settings.canDrawOverlays(this)) return
        try {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val v = View(this)
            val lp = WindowManager.LayoutParams(
                1, 1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSPARENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            wm.addView(v, lp)
            keepAliveView = v
            keepAliveManager = wm
        } catch (t: Throwable) {
            Log.w(TAG, "keep-alive overlay failed", t)
        }
    }

    private var keepAliveManager: WindowManager? = null

    private fun removeKeepAliveOverlay() {
        val v = keepAliveView ?: return
        try {
            keepAliveManager?.removeView(v)
        } catch (_: Throwable) {
        }
        keepAliveView = null
        keepAliveManager = null
    }

    // ------------------------------------------------------------------ helpers

    @Suppress("unused")
    private fun screenOff(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return !pm.isInteractive
    }
}
