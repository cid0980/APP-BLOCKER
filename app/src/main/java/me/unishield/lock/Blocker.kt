package me.unishield.lock

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.util.Log

/**
 * Single place where the block-mode logic lives so the service, the install
 * receiver and the UI all behave the same way.
 *
 * Mode "suspend" (default): greyed-out icon, system dialog "paused by admin",
 *                           real force-stop of the app.
 * Mode "hide":              the app disappears from the launcher entirely.
 */
object Blocker {

    const val PREFS = "unishield"
    const val KEY_MODE = "mode"
    const val MODE_SUSPEND = "suspend"
    const val MODE_HIDE = "hide"

    val BLOCKED = arrayOf("com.whatsapp", "com.whatsapp.w4b")

    fun mode(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MODE, MODE_SUSPEND) ?: MODE_SUSPEND

    fun setMode(ctx: Context, mode: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_MODE, mode).apply()
    }

    fun isDeviceOwner(ctx: Context): Boolean = try {
        val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        dpm.isDeviceOwnerApp(ctx.packageName)
    } catch (_: Throwable) {
        false
    }

    private fun admin(ctx: Context) = ComponentName(ctx, AdminReceiver::class.java)

    fun applyMode(ctx: Context) {
        if (mode(ctx) == MODE_HIDE) hide(ctx, BLOCKED) else suspend(ctx, BLOCKED)
        blockUnknownSources(ctx)
    }

    /**
     * Belt & braces on top of suppression: as device owner we can forbid
     * installing apps from unknown sources entirely. This stops a *fresh*
     * WhatsApp download from installing at all on Android 8+ with Play
     * Protect eligible. Restriction is user-scoped and reversible.
     */
    fun blockUnknownSources(ctx: Context) {
        try {
            val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            if (!dpm.isDeviceOwnerApp(ctx.packageName)) return
            dpm.addUserRestriction(admin(ctx), "no_install_unknown_sources")
        } catch (t: Throwable) {
            Log.w("uniShield", "unknown-source restriction failed", t)
        }
    }

    fun suspend(ctx: Context, pkgs: Array<String>) {
        try {
            val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val owner = dpm.isDeviceOwnerApp(ctx.packageName)
            Log.i("uniShield", "suspend request owner=$owner pkgs=${pkgs.joinToString()}")
            if (!owner) return
            val failed = dpm.setPackagesSuspended(admin(ctx), pkgs, true)
            Log.i("uniShield", "suspend result: failed=${failed.joinToString()} for ${pkgs.joinToString()}")
        } catch (t: Throwable) {
            Log.e("uniShield", "suspend threw: ${t.javaClass.simpleName}: ${t.message}", t)
        }
    }

    fun hide(ctx: Context, pkgs: Array<String>) {
        try {
            val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val owner = dpm.isDeviceOwnerApp(ctx.packageName)
            Log.i("uniShield", "hide request owner=$owner pkgs=${pkgs.joinToString()}")
            if (!owner) return
            pkgs.forEach {
                val hidden = dpm.setApplicationHidden(admin(ctx), it, true)
                Log.i("uniShield", "hide $it -> $hidden")
            }
        } catch (t: Throwable) {
            Log.e("uniShield", "hide threw: ${t.javaClass.simpleName}: ${t.message}", t)
        }
    }

    fun setBlocked(ctx: Context, pkgs: Array<String>, blocked: Boolean) {
        try {
            val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            if (!dpm.isDeviceOwnerApp(ctx.packageName)) return
            if (mode(ctx) == MODE_HIDE) {
                pkgs.forEach { dpm.setApplicationHidden(admin(ctx), it, !blocked) }
            } else {
                dpm.setPackagesSuspended(admin(ctx), pkgs, blocked)
            }
        } catch (t: Throwable) {
            Log.w("uniShield", "setBlocked failed", t)
        }
    }

    fun isBlocked(ctx: Context, pkg: String): Boolean = try {
        val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val a = admin(ctx)
        val s = try { dpm.isPackageSuspended(a, pkg) } catch (_: Throwable) { false }
        val h = try { dpm.isApplicationHidden(a, pkg) } catch (_: Throwable) { false }
        s || h
    } catch (_: Throwable) {
        false
    }

    fun isInstalled(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: Throwable) {
        false
    }

    fun installedBlocked(ctx: Context): List<String> = BLOCKED.filter { isInstalled(ctx, it) }

    /**
     * True  = every installed blocked app is suspended/hidden
     * False = at least one installed blocked app is currently NOT blocked
     * Null  = no device-owner power, or no blocked app installed at all
     */
    fun blockedState(ctx: Context): Boolean? = try {
        val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (dpm.isDeviceOwnerApp(ctx.packageName)) {
            val a = admin(ctx)
            val installed = installedBlocked(ctx)
            if (installed.isEmpty()) {
                null
            } else {
                installed.all { p ->
                    val s = try { dpm.isPackageSuspended(a, p) } catch (_: Throwable) { false }
                    val h = try { dpm.isApplicationHidden(a, p) } catch (_: Throwable) { false }
                    s || h
                }
            }
        } else null
    } catch (_: Throwable) {
        null
    }
}
