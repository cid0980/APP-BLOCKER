package me.unishield.lock

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log

/**
 * Optional escalation via the Shizuku helper app.
 *
 * IMPORTANT: Shizuku 13.1.5's shell-exec entry point is package-private, so a
 * normal app cannot spawn commands through it anymore. Instead of pretending, we:
 *   - detect Shizuku and offer to connect (for future use / user-managed flows),
 *   - expose a documented no-op fallback so the app runs perfectly without it.
 *
 * Real OS-level disable (`pm disable-user`) can still be done by the owner from
 * a computer, or reached by any tool that holds the Shizuku permission.
 */
object ShizukuShell {

    private const val TAG = "uniShield"
    const val SHIZUKU_PKG = "moe.shizuku.privileged.api"

    fun isInstalled(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(SHIZUKU_PKG, 0)
        true
    } catch (_: Throwable) {
        false
    }

    /** Always false in v1.2: shell exec is not available to normal apps. */
    fun hasPermission(): Boolean = false

    fun forceStop(pkg: String): Boolean {
        Log.i(TAG, "shizuku force-stop unavailable for $pkg (accessibility blocker handles it)")
        return false
    }

    fun disableUser(pkg: String): Boolean = false

    fun enableUser(pkg: String): Boolean = false
}
