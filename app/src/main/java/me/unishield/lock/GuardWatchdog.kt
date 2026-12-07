package me.unishield.lock

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log

/**
 * Restarts the guard after a reboot, an app update, or if Android reclaimed the
 * process. Plain broadcast receiver — no notifications, no overlays.
 */
class GuardWatchdog : BroadcastReceiver() {

    companion object {
        private const val TAG = "uniShield"
        private const val ALARM_CODE = 4211
        private const val EVERY_MS = 15 * 60 * 1000L

        fun schedule(context: Context) {
            try {
                val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val pi = pending(context)
                am.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + EVERY_MS,
                    pi
                )
            } catch (t: Throwable) {
                Log.w(TAG, "watchdog schedule failed", t)
            }
        }

        private fun pending(context: Context): PendingIntent =
            PendingIntent.getBroadcast(
                context, ALARM_CODE,
                Intent(context, GuardWatchdog::class.java).setAction("me.unishield.lock.WATCHDOG"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
    }

    override fun onReceive(context: Context, intent: Intent) {
        try {
            if (!GuardService.running && armed(context)) {
                context.startService(Intent(context, GuardService::class.java))
            }
        } catch (t: Throwable) {
            Log.w(TAG, "watchdog restart skipped", t)
        }
        schedule(context)
    }

    private fun armed(context: Context): Boolean = try {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
        val mode = if (android.os.Build.VERSION.SDK_INT >= 29)
            appOps.unsafeCheckOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), context.packageName
            )
        else @Suppress("DEPRECATION") appOps.checkOpNoThrow(
            android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(), context.packageName
        )
        mode == android.app.AppOpsManager.MODE_ALLOWED && android.provider.Settings.canDrawOverlays(context)
    } catch (_: Throwable) {
        false
    }
}
