package me.unishield.lock

import android.content.Context

/**
 * The blocked-app list and simple package helpers.
 * v1.3 blocks via Usage access + overlay only (no accessibility, no adb).
 */
object Blocker {

    val BLOCKED = arrayOf("com.whatsapp", "com.whatsapp.w4b")

    fun isInstalled(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: Throwable) {
        false
    }

    fun installedBlocked(ctx: Context): List<String> = BLOCKED.filter { isInstalled(ctx, it) }

    /** True when the OS itself has the package disabled. */
    fun isDisabled(ctx: Context, pkg: String): Boolean = try {
        !ctx.packageManager.getApplicationInfo(pkg, 0).enabled
    } catch (_: Throwable) {
        false
    }
}
