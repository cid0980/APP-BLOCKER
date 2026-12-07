package me.unishield.lock

import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import rikka.shizuku.Shizuku

/**
 * Optional "hard kill" layer via Shizuku — an on-phone helper app that runs
 * commands with shell permissions after a 2-minute setup *on the phone*
 * (no PC, no adb cable). When connected, uniShield can really force-stop and
 * disable the blocked apps, exactly like `pm disable-user` from a computer.
 *
 * The app works fully without Shizuku (Accessibility blocker); this only adds
 * the "completely dead" guarantee.
 */
object ShizukuShell {

    private const val TAG = "uniShield"
    const val SHIZUKU_PKG = "moe.shizuku.privileged.api"

    fun isInstalled(ctx: android.content.Context): Boolean = try {
        ctx.packageManager.getPackageInfo(SHIZUKU_PKG, 0)
        true
    } catch (_: Throwable) {
        false
    }

    /** Shizuku app installed AND its service reachable (started). */
    fun isBinderAlive(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    fun hasPermission(): Boolean = try {
        isBinderAlive() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun requestPermission() {
        try {
            if (isBinderAlive()) Shizuku.requestPermission(7331)
        } catch (t: Throwable) {
            Log.w(TAG, "shizuku permission request failed", t)
        }
    }

    /** The real deal: stop the package dead (requires Shizuku permission). */
    fun forceStop(pkg: String): Boolean = run("am force-stop $pkg")

    /** Hide the app from the launcher entirely. Undo with disableUser(pkg, false). */
    fun disableUser(pkg: String): Boolean = run("pm disable-user --user 0 $pkg")

    fun enableUser(pkg: String): Boolean = run("pm enable $pkg")

    private fun run(cmd: String): Boolean {
        if (!hasPermission()) return false
        var process: Process? = null
        return try {
            @Suppress("DEPRECATION")
            val p = Shizuku.newProcess(arrayOf("sh", "-c", cmd), null, null)
            process = p
            val code = p?.waitFor() ?: -1
            Log.i(TAG, "shizuku: $cmd -> exit $code")
            code == 0
        } catch (t: Throwable) {
            Log.w(TAG, "shizuku command failed: $cmd", t)
            false
        } finally {
            try {
                process?.destroy()
            } catch (_: Throwable) {
            }
        }
    }

    /** Binder death listener so the UI can show "Shizuku stopped". */
    fun watch(onDeath: () -> Unit) {
        try {
            Shizuku.addBinderReceivedListenerSticky { }
            Shizuku.addBinderDeadListener { onDeath() }
        } catch (_: Throwable) {
        }
    }

    @Suppress("unused")
    private fun binder(): IBinder? = null
}
