package me.unishield.lock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log

/**
 * The blocker core.
 *
 * Detection: Android's own app-usage log (Usage access) — no Accessibility, which
 * is what makes UPI/Google Pay refuse payments when an app uses it.
 *
 * Response: a full-screen OVERLAY WINDOW (BlockOverlay), not an Activity. Android
 * blocks background Activity launches, which is why the Activity version silently
 * failed on real phones. An overlay window owned by us needs no activity-start
 * exemption, so it appears immediately on every device.
 *
 * Keeping alive: this runs as a foreground service with an IMPORTANCE_MIN channel.
 * Android does not turn that into a heads-up banner, it does not count as a
 * "persistent notification" in the usual sense, and it is what stops OEM ROMs from
 * freezing the detector the moment you leave the app.
 */
class GuardService : Service() {

    companion object {
        const val ACTION_CLOSE_APP = "me.unishield.lock.CLOSE_APP"
        const val ACTION_START = "me.unishield.lock.START_GUARD"
        const val ACTION_STOP = "me.unishield.lock.STOP_GUARD"
        const val ACTION_TEST_BAN = "me.unishield.lock.TEST_BAN"
        private const val TAG = "uniShield"

        private const val CHANNEL = "guard"
        private const val NOTIF_ID = 4101

        private const val POLL_MS = 300L
        // Long enough to notice an app coming forward even if the poll was busy,
        // short enough that a reopen right after the page closes is never missed.
        private const val LOOKBACK_MS = 4_000L
        // Only bridges the moment between "page closed" and WhatsApp actually going
        // to the background. An 11 s cooldown here would swallow a legitimate reopen.
        private const val BAN_COOLDOWN_MS = 2_000L
        // keep in sync with BlockOverlay.AUTO_CLOSE_MS
        private const val PAGE_LIFETIME_MS = 20_000L

        @Volatile
        var running = false
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private var screenOn = true
    private var banUntil = 0L
    private var overlay: BlockOverlay? = null

    /** Pauses polling while the screen is off, resumes on unlock. */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> screenOn = true
                Intent.ACTION_SCREEN_OFF -> screenOn = false
                ACTION_CLOSE_APP -> finishBan()
                ACTION_STOP -> stopSelf()
                ACTION_TEST_BAN -> showBan()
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
        startInForeground()
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(ACTION_CLOSE_APP)
                addAction(ACTION_STOP)
                addAction(ACTION_TEST_BAN)
            },
            if (Build.VERSION.SDK_INT >= 33) Context.RECEIVER_NOT_EXPORTED else 0
        )
        handler.post(poll)
        Log.i(TAG, "guard started (usage access + overlay, no accessibility)")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TEST_BAN -> {
                showBan()
                return START_STICKY
            }
            ACTION_CLOSE_APP -> finishBan()
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            else -> startInForeground()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        overlay?.hide()
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Foreground with the quietest possible channel: IMPORTANCE_MIN = no icon
     * banner, no sound, collapsed in the shade. Some OEMs still require it.
     */
    private fun startInForeground() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                val nm = getSystemService(NotificationManager::class.java)
                if (nm.getNotificationChannel(CHANNEL) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(CHANNEL, "App blocker", NotificationManager.IMPORTANCE_MIN)
                            .apply {
                                setShowBadge(false)
                                enableLights(false)
                                enableVibration(false)
                                lockscreenVisibility = Notification.VISIBILITY_SECRET
                            }
                    )
                }
            }
            val open = PendingIntent.getActivity(
                this, 0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = if (Build.VERSION.SDK_INT >= 26)
                Notification.Builder(this, CHANNEL)
            else @Suppress("DEPRECATION") Notification.Builder(this)
            val notif = n
                .setContentTitle("App protection active")
                .setContentText("App protection is running")
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentIntent(open)
                .setOngoing(true)
                .setPriority(Notification.PRIORITY_MIN)
                .build()
            startForeground(NOTIF_ID, notif)
        } catch (t: Throwable) {
            Log.w(TAG, "foreground start skipped", t)
        }
    }

    // ------------------------------------------------------------------ detection

    private fun tick() {
        if (!screenOn) return
        val now = System.currentTimeMillis()
        val banShowing = overlay?.isShowing == true
        if (banShowing) {
            // While the page is up, keep WhatsApp from being "re-detected" forever,
            // but do not interfere with the overlay's own countdown.
            return
        }
        if (now < banUntil) return

        if (whatsappInForeground(now)) {
            Log.i(TAG, "WhatsApp in foreground -> showing block overlay")
            showBan()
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

    private fun showBan() {
        banUntil = System.currentTimeMillis() + PAGE_LIFETIME_MS
        leaveBlockedApp(delay = 350)
        try {
            val o = overlay ?: BlockOverlay(this).also { overlay = it }
            o.onClose = { finishBan() }
            o.show()
        } catch (t: Throwable) {
            Log.w(TAG, "block overlay failed", t)
        }
    }

    private fun finishBan() {
        overlay?.hide()
        banUntil = System.currentTimeMillis() + BAN_COOLDOWN_MS
        leaveBlockedApp(delay = 120)
    }

    /**
     * Leaves the blocked app: starts the launcher (HOME intent). This is the same
     * result as pressing Home — the only mechanism Android gives a normal app for
     * getting the user out of another app without Accessibility/root.
     */
    private fun leaveBlockedApp(delay: Long) {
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
        }, delay)
    }
}
