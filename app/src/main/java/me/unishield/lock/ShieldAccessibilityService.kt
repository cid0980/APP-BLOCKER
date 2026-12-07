package me.unishield.lock

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * The heart of on-device blocking (no adb, no device owner needed).
 *
 * Android calls this service the instant an app comes to the foreground —
 * no polling, so the block screen appears immediately instead of seconds later.
 *
 * When WhatsApp / WhatsApp Business comes to the front:
 *   1. show the block page on TOP (outermost window = cannot be covered)
 *   2. send WhatsApp home (GLOBAL_ACTION_HOME) — it is no longer on screen
 *   3. if Shizuku is connected, hard-stop / disable the app so it cannot reopen
 */
class ShieldAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "uniShield"
        private const val REPEAT_MS = 1_200L

        @Volatile
        var running = false
            private set

        @Volatile
        var instance: ShieldAccessibilityService? = null
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private var lastBanAt = 0L

    private val reKick = object : Runnable {
        override fun run() {
            // While the banned app tries to stay/return to the foreground, keep
            // pushing it back so it never stays usable behind the page.
            kickBlocked()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        instance = this
        Log.i(TAG, "accessibility connected")
        // Start the silent helper (no notification) so the block page can close apps.
        try {
            startService(Intent(this, GuardService::class.java))
        } catch (t: Throwable) {
            Log.w(TAG, "guard start failed", t)
        }
    }

    override fun onDestroy() {
        running = false
        if (instance === this) instance = null
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) return

        // Which package is in front right now?
        val pkg = event.packageName?.toString()
        val topPkg = topPackage() ?: pkg ?: return
        if (topPkg !in Blocker.BLOCKED) return

        val now = System.currentTimeMillis()
        if (now - lastBanAt > REPEAT_MS) {
            lastBanAt = now
            Log.i(TAG, "blocked app in foreground ($topPkg) -> ban")
            kickBlocked()
        }
        handler.removeCallbacks(reKick)
        handler.postDelayed(reKick, REPEAT_MS)
    }

    /** Current foreground package from the window list (root window first). */
    private fun topPackage(): String? = try {
        windows.firstOrNull { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
            ?.root?.packageName?.toString()
            ?: rootInActiveWindow?.packageName?.toString()
    } catch (_: Throwable) {
        null
    }

    /** Send the device home — closes whatever app is in front. */
    fun goHome() {
        try {
            performGlobalAction(GLOBAL_ACTION_HOME)
        } catch (_: Throwable) {
        }
    }

    private fun kickBlocked() {
        // 1) The block page goes on top immediately.
        try {
            startActivity(
                Intent(this, BanPageActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("reason", "accessibility")
            )
        } catch (t: Throwable) {
            Log.w(TAG, "ban page launch failed", t)
        }

        // NOTE: deliberately NO home action here. The block page is the cover —
        // pressing HOME right away would instantly hide it behind the launcher
        // (the "screen flashes and vanishes" bug). HOME is sent only when the
        // block page closes (GuardService.ACTION_CLOSE_APP), so the user never
        // falls back into WhatsApp.

        // 3) With an OS-level helper connected we can make it completely dead.
        if (ShizukuShell.hasPermission()) {
            Blocker.BLOCKED.forEach { pkg ->
                ShizukuShell.forceStop(pkg)
                ShizukuShell.disableUser(pkg)
            }
        }
    }
}
