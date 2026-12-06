package me.unishield.lock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/** Restarts the guard after a reboot (device-owner apps may auto-start from BOOT_COMPLETED). */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                app.startForegroundService(Intent(app, GuardService::class.java))
            } else {
                app.startService(Intent(app, GuardService::class.java))
            }
        } catch (_: Throwable) {
        }
    }
}
