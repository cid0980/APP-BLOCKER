package me.unishield.lock

import android.content.Context

/**
 * The blocked-app list and simple package helpers.
 * (Device-owner complexities were removed — v1.2 blocks via the Accessibility
 * service and optionally Shizuku, no computer required.)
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

    /** True when the OS itself has the package disabled (Shizuku hard-block). */
    fun isDisabled(ctx: Context, pkg: String): Boolean = try {
        !ctx.packageManager.getApplicationInfo(pkg, 0).enabled
    } catch (_: Throwable) {
        false
    }
}
