package me.unishield.lock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/**
 * Foreground service that watches for WhatsApp / WhatsApp Business coming to the
 * foreground and slams the "banned" page over it, then blocks the app via
 * device-owner powers. Designed to survive reboots (START_STICKY + BootReceiver).
 */
class GuardService : Service() {

    companion object {
        const val ACTION_KICK = "me.unishield.lock.KICK"
        const val EXTRA_REASON = "reason"
        const val ACTION_START = "me.unishield.lock.START"

        private const val TAG = "uniShield"
        private const val CHANNEL_ID = "guard"
        private const val NOTIF_ID = 1
        private const val BAN_COOLDOWN_MS = 12_000L
        private const val USAGE_THROTTLE_MS = 2_500L
        private const val POLL_MS = 400L

        @Volatile
        var running = false
            private set
    }

    private val handler = Handler(Looper.getMainLooper())

    private var banUntil = 0L
    private var lastUsageCheck = 0L
    private var blockedInForeground = false
    private var tickCount = 0L

    private var overlayView: TextView? = null
    private var overlayManager: WindowManager? = null

    private val pulse = object : Runnable {
        override fun run() {
            try {
                tick()
            } catch (t: Throwable) {
                Log.w(TAG, "tick failed", t)
            }
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "service onCreate pid=${android.os.Process.myPid()}")
        try {
            startForeground(NOTIF_ID, buildNotification())
        } catch (t: Throwable) {
            // Never let the guard die over notification plumbing.
            Log.e(TAG, "startForeground failed: ${t.javaClass.simpleName}: ${t.message}", t)
        }
        running = true
        // If this service was started by the system (e.g. restart), make sure
        // the apps are still blocked per the selected mode.
        if (Blocker.isDeviceOwner(this)) Blocker.applyMode(this)
        handler.post(pulse)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_KICK) {
            val reason = intent.getStringExtra(EXTRA_REASON) ?: "activity"
            handler.post { triggerBan(reason) }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        removeOverlay()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ loop

    private fun tick() {
        tickCount++
        val now = System.currentTimeMillis()

        // Self-heal: every ~10 s re-apply the block. Catches missed broadcasts
        // (app updated while phone idle), service restarts and factory-app wiggle.
        if (tickCount % 25 == 0L && Blocker.isDeviceOwner(this)) {
            if (Blocker.installedBlocked(this).any { !Blocker.isBlocked(this, it) }) {
                Blocker.applyMode(this)
            }
        }

        // If device-owner mode already has the apps suspended, nothing can open
        // them — no need to run the usage-events tripwire (and no stale events).
        if (Blocker.isDeviceOwner(this) &&
            Blocker.installedBlocked(this).isNotEmpty() &&
            Blocker.installedBlocked(this).all { Blocker.isBlocked(this, it) }
        ) {
            removeOverlay()
            return
        }

        if (now < banUntil) return
        if (!windowFocusedOnBlocked()) {
            if (blockedInForeground) Log.i(TAG, "blocked app left foreground")
            removeOverlay()
            return
        }
        Log.i(TAG, "blocked app detected in foreground -> ban")
        triggerBan("activity")
    }

    private fun windowFocusedOnBlocked(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastUsageCheck < USAGE_THROTTLE_MS) return blockedInForeground
        lastUsageCheck = now

        val usage = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return blockedInForeground
        var inFg = false
        try {
            val events = usage.queryEvents(now - 8_000, now)
            val e = UsageEvents.Event()
            while (events != null && events.hasNextEvent() && events.getNextEvent(e)) {
                when (e.eventType) {
                    UsageEvents.Event.MOVE_TO_FOREGROUND -> inFg = e.packageName in Blocker.BLOCKED
                    UsageEvents.Event.MOVE_TO_BACKGROUND ->
                        if (e.packageName in Blocker.BLOCKED) inFg = false
                }
            }
            Log.d(TAG, "usage scan: blockedInForeground=$inFg")
        } catch (t: Throwable) {
            Log.w(TAG, "usage query failed", t)
            return blockedInForeground
        }
        blockedInForeground = inFg
        return inFg
    }

    // ------------------------------------------------------------------ ban

    private fun triggerBan(reason: String) {
        val app = applicationContext
        banUntil = System.currentTimeMillis() + BAN_COOLDOWN_MS
        showOverlay()

        // 1) Full-screen "banned" page over whatever is showing.
        //    Background-activity-launch is permitted because we hold SYSTEM_ALERT_WINDOW
        //    (and in full mode also device-owner).
        try {
            val i = Intent(app, BanPageActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
            i.putExtra(EXTRA_REASON, reason)
            app.startActivity(i)
            Log.i(TAG, "ban page startActivity() issued")
        } catch (t: Throwable) {
            Log.w(TAG, "ban page launch failed", t)
        }

        // 2) Kill the app right away if we can, so it isn't sitting behind the page.
        forceStopBlocked(app)

        // 3) Device-owner block: suspend (force-stop + greyed icon) or hide, per mode.
        Blocker.applyMode(app)
        lastUsageCheck = 0
        blockedInForeground = false
    }

    /** Device-owner only: stop WhatsApp immediately. */
    private fun forceStopBlocked(app: android.content.Context) {
        try {
            val dpm = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
            if (!dpm.isDeviceOwnerApp(packageName)) return
            val admin = android.content.ComponentName(this, AdminReceiver::class.java)
            Blocker.BLOCKED.forEach { pkg ->
                try {
                    dpm.forceStopPackage(admin, pkg)
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------------ overlay

    private fun showOverlay() {
        if (overlayView != null) return
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val tv = TextView(this).apply {
            text = "THIS NUMBER AND IP ARE BANNED\nWhatsApp cannot be used on this device.\n\n(tap to dismiss)"
            setTextColor(Color.parseColor("#FF5A5F"))
            setBackgroundColor(Color.parseColor("#FF07090C"))
            textSize = 20f
            gravity = Gravity.CENTER
            // Never trap the user: tapping the shield overlay removes it.
            setOnClickListener { removeOverlay() }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // NOTE: must be touchable+focusable, otherwise taps fall through to
            // WhatsApp underneath (the exact bug reported on device).
            0,
            PixelFormat.OPAQUE
        )
        try {
            wm.addView(tv, lp)
            overlayView = tv
            overlayManager = wm
            // Also auto-remove after the same 10 s window as the ban page.
            handler.postDelayed({ removeOverlay() }, 10_000L)
        } catch (t: Throwable) {
            // Overlay permission missing — the activity path still handles it.
            Log.w(TAG, "overlay failed", t)
        }
    }

    private fun removeOverlay() {
        val v = overlayView ?: return
        try {
            overlayManager?.removeView(v)
        } catch (_: Throwable) {
        }
        overlayView = null
        overlayManager = null
    }

    // ------------------------------------------------------------------ notification

    private fun buildNotification(): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        // IMPORTANCE_MIN: no sound, no vibration, hidden from lock screen, and the
        // notification can be swiped away. (Android always requires SOME notification
        // for a long-running background guard — this is the quietest possible.)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Guard status", NotificationManager.IMPORTANCE_MIN).apply {
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            }
        )
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("uniShield")
            .setContentText("Guard running")
            .setContentIntent(pi)
            .setOngoing(false)      // user can dismiss
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .build()
    }
}
