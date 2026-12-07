package me.unishield.lock

import android.accessibilityservice.AccessibilityService
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log

/**
 * Silent background helper — NO notification.
 *
 * When the block page asks for the blocked app to be closed, this service uses
 * the AccessibilityService global HOME action to leave the app (Android does not
 * allow ordinary apps to kill other apps; going home is the supported way to get
 * the user out, and with Shizuku connected the app is additionally hard-stopped).
 *
 * It is started by the accessibility service, not by a foreground service, so it
 * never needs an ongoing notification.
 */
class GuardService : Service() {

    companion object {
        const val ACTION_CLOSE_APP = "me.unishield.lock.CLOSE_APP"
        const val ACTION_START = "me.unishield.lock.START_GUARD"
        const val ACTION_KICK = "me.unishield.lock.KICK"
        private const val TAG = "uniShield"

        @Volatile
        var running = false
            private set
    }

    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        running = true
        Log.i(TAG, "guard service started (silent)")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CLOSE_APP) {
            close()
        }
        return START_STICKY
    }

    private fun close() {
        // 1) Hard kill if Shizuku is available.
        if (ShizukuShell.hasPermission()) {
            Blocker.BLOCKED.forEach { ShizukuShell.forceStop(it) }
        }
        handler.postDelayed({
            // 2) Always: send the device home so the blocked app is off-screen.
            try {
                val a11y = ShieldAccessibilityService.instance
                if (a11y != null) {
                    // Route through the a11y service's global action.
                    a11y.goHome()
                } else {
                    // Fallback: no a11y service. Use our overlay-free trick —
                    // start our own empty task on top; the user can just tap home.
                    startActivity(
                        Intent(this, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            } catch (t: Throwable) {
                Log.w(TAG, "close failed", t)
            }
            stopSelf()
        }, 150)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }
}
