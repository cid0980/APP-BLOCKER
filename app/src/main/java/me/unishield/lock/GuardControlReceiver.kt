package me.unishield.lock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/**
 * Small control surface for the guard service.
 *
 * Exists because the service itself is intentionally NOT exported, so adb (or
 * any other app) can't start it directly — but the owner may want to arm it
 * remotely, e.g. from a computer:
 *
 *   adb shell am broadcast -a me.unishield.lock.START_GUARD -p me.unishield.lock
 *   adb shell am broadcast -a me.unishield.lock.STOP_GUARD  -p me.unishield.lock
 *
 * The service still only reacts to WhatsApp/WhatsApp Business; this receiver
 * grants no way to read data or control other apps.
 */
class GuardControlReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            "me.unishield.lock.START_GUARD" -> {
                try {
                    if (Build.VERSION.SDK_INT >= 26) {
                        app.startForegroundService(Intent(app, GuardService::class.java))
                    } else {
                        app.startService(Intent(app, GuardService::class.java))
                    }
                    Log.i("uniShield", "guard armed via broadcast")
                } catch (t: Throwable) {
                    Log.w("uniShield", "arm failed", t)
                }
            }
            "me.unishield.lock.STOP_GUARD" -> {
                try {
                    app.stopService(Intent(app, GuardService::class.java))
                    Log.i("uniShield", "guard stopped via broadcast")
                } catch (t: Throwable) {
                    Log.w("uniShield", "stop failed", t)
                }
            }
        }
    }
}
