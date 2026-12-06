package me.unishield.lock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Fires when a package appears (or is updated). If a blocked app was just
 * installed in device-owner mode, block it immediately (per selected mode)
 * and summon the ban page via the guard service.
 */
class InstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.data?.schemeSpecificPart ?: return
        if (pkg !in Blocker.BLOCKED) return

        val app = context.applicationContext
        if (!Blocker.isDeviceOwner(app)) return

        // Only act when the app is actually present (PACKAGE_FULLY_REMOVED = gone).
        if (!Blocker.isInstalled(app, pkg)) return

        Blocker.applyMode(app)
        Log.i("uniShield", "blocked $pkg after install/replace")

        // Nudge the running guard so it can pop the ban page (best-effort).
        if (GuardService.running) {
            try {
                app.startService(
                    Intent(app, GuardService::class.java)
                        .setAction(GuardService.ACTION_KICK)
                        .putExtra(GuardService.EXTRA_REASON, "install")
                )
            } catch (_: Throwable) {
            }
        }
    }
}
