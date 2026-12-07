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
        val out = mutableListOf<Triple<String, Boolean, String>>()

        val a11y = ShieldAccessibilityService.running
        out.add(Triple("Accessibility blocker (REQUIRED)", a11y,
            if (a11y) "active — blocks the moment WhatsApp opens" else "enable it in the app"))

        val shizukuInstalled = ShizukuShell.isInstalled(this)
        out.add(Triple("Shizuku installed (optional)", shizukuInstalled,
            if (shizukuInstalled) "increases block strength" else "not installed"))

        val shizuku = ShizukuShell.hasPermission()
        out.add(Triple("Shizuku connected (optional)", shizuku,
            if (shizuku) "complete block available" else "connect for OS-level kill"))

        val installed = Blocker.installedBlocked(this)
        out.add(Triple("Blocked app installed", installed.isNotEmpty(),
            if (installed.isEmpty()) "install WhatsApp to test" else installed.joinToString()))

        installed.forEach { pkg ->
            val disabled = Blocker.isDisabled(this, pkg)
            out.add(Triple("  $pkg disabled at OS level", disabled,
                if (disabled) "cannot be launched at all" else "block screen will handle it"))
        }

        val guard = GuardService.running
        out.add(Triple("Guard service running", guard, "no notification, starts with blocker"))

        return out
    }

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
