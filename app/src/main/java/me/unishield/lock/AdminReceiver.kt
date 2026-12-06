package me.unishield.lock

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

/**
 * Receives Device Admin enable/disable events.
 * Device *Owner* status is granted via adb on top of this admin component.
 */
class AdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        Toast.makeText(context, "uniShield admin enabled", Toast.LENGTH_SHORT).show()
    }

    override fun onDisabled(context: Context, intent: Intent) {
        Toast.makeText(context, "uniShield admin disabled", Toast.LENGTH_SHORT).show()
    }
}
