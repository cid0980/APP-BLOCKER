package me.unishield.lock

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast

/**
 * Receives Device Admin enable/disable events.
 * Device *Owner* status is granted via adb on top of this admin component.
 */
class AdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        Toast.makeText(context, "uniShield admin enabled", Toast.LENGTH_SHORT).show()
        // When the owner runs `dpm set-device-owner` this fires immediately:
        // block the apps right away and arm the guard (device-owner apps are
        // exempt from the background foreground-service start restrictions).
        if (Blocker.isDeviceOwner(context)) {
            Blocker.applyMode(context)
            try {
                val svc = Intent(context, GuardService::class.java)
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(svc)
                else context.startService(svc)
            } catch (_: Throwable) {
            }
        }
    }

    override fun onDisabled(context: Context, intent: Intent) {
        Toast.makeText(context, "uniShield admin disabled", Toast.LENGTH_SHORT).show()
    }
}
