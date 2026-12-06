package me.unishield.lock

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * On-device self test. Opens the app's core capability on a REAL phone and
 * shows a live PASS/FAIL report you can screenshot:
 *
 *   adb shell am start -n me.unishield.lock/.TestResultActivity
 *   adb exec-out screencap -p > selftest.png
 *
 * Checks:
 *  - uniShield is device owner
 *  - every installed blocked app reports suspended/hidden (the real system state)
 *  - unknown-source installs blocked? (state only, not modified)
 *  - usage access granted (tripwire layer live)
 *  - overlay permission granted (ban overlay live)
 *  - guard service running
 */
class TestResultActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawableResource(android.R.color.black)
        val report = runTests()
        setContentView(build(report))
    }

    private fun runTests(): List<Triple<String, Boolean, String>> {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = ComponentName(this, AdminReceiver::class.java)
        val out = mutableListOf<Triple<String, Boolean, String>>()

        val owner = try { dpm.isDeviceOwnerApp(packageName) } catch (_: Throwable) { false }
        out.add(Triple("Device owner", owner, if (owner) "enforcement available" else "run the adb command"))

        val installed = Blocker.installedBlocked(this)
        out.add(Triple(
            "Blocked app installed",
            installed.isNotEmpty(),
            if (installed.isEmpty()) "install WhatsApp to test" else installed.joinToString()
        ))

        installed.forEach { pkg ->
            val blocked = Blocker.isBlocked(this, pkg)
            out.add(Triple("  $pkg suspended", blocked, if (blocked) "system confirms" else "NOT blocked"))
        }

        val unknown = try {
            dpm.getUserRestrictions(ComponentName(this, AdminReceiver::class.java))
                .getBoolean("no_install_unknown_sources", false)
        } catch (_: Throwable) { false }
        out.add(Triple("Unknown-source installs blocked", unknown, "set-restriction no_install_unknown_sources"))

        val usage = hasUsage()
        out.add(Triple("Usage access (tripwire)", usage, if (usage) "live" else "grant it in app"))

        val overlay = Settings.canDrawOverlays(this)
        out.add(Triple("Display over apps (overlay)", overlay, if (overlay) "live" else "grant it in app"))

        val running = GuardService.running
        out.add(Triple("Guard service running", running, "auto-starts, survives reboot"))

        return out
    }

    private fun hasUsage(): Boolean = try {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
        val mode = if (android.os.Build.VERSION.SDK_INT >= 29)
            appOps.unsafeCheckOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), packageName
            )
        else @Suppress("DEPRECATION") appOps.checkOpNoThrow(
            android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(), packageName
        )
        mode == android.app.AppOpsManager.MODE_ALLOWED
    } catch (_: Throwable) { false }

    private fun build(report: List<Triple<String, Boolean, String>>): android.view.View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#07090C"))
            setPadding(dp(24), dp(32), dp(24), dp(32))
        }

        val passed = report.count { it.second }
        root.addView(TextView(this).apply {
            text = "uniShield self-test"
            setTextColor(Color.parseColor("#2EE6A8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setTypeface(null, Typeface.BOLD)
        })
        val allOk = passed == report.size
        root.addView(TextView(this).apply {
            text = if (allOk) "FULLY PROTECTED" else "INCOMPLETE"
            setTextColor(if (allOk) Color.BLACK else Color.WHITE)
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor(if (allOk) "#2EE6A8" else "#B3261E"))
                cornerRadius = dp(12).toFloat()
            }
            setPadding(0, dp(14), 0, dp(14))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(16)
            layoutParams = lp
        })
        root.addView(TextView(this).apply {
            text = "$passed / ${report.size} checks ok"
            text = if (allOk) "$passed / ${report.size} checks ok — WhatsApp is blocked on this device"
            else "$passed / ${report.size} checks ok — grant the missing items in the uniShield app"
            setTextColor(Color.parseColor("#8A97A5"))
            textSize = 13f
            setPadding(0, dp(8), 0, dp(16))
        })

        report.forEach { (name, ok, detail) ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(TextView(this).apply {
                text = if (ok) "✓" else "✗"
                setTextColor(Color.parseColor(if (ok) "#2EE6A8" else "#FF5A5F"))
                textSize = 16f
                setPadding(0, dp(6), dp(10), dp(6))
                setTypeface(null, Typeface.BOLD)
            })
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply {
                text = name
                setTextColor(Color.parseColor("#E7ECF2"))
                textSize = 15f
            })
            col.addView(TextView(this).apply {
                text = detail
                setTextColor(Color.parseColor("#5A6572"))
                textSize = 11f
            })
            row.addView(col)
            root.addView(row)
        }

        return ScrollView(this).apply { addView(root) }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
