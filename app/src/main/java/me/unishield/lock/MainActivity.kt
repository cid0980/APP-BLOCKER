package me.unishield.lock

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var statusBox: LinearLayout
    private lateinit var permsBox: LinearLayout

    private val bgColor = "#0B0F14"
    private val cardColor = "#131A22"
    private val textColor = "#E7ECF2"
    private val dimColor = "#8A97A5"
    private val accent = "#2EE6A8"
    private val danger = "#FF5A5F"
    private val blue = "#4C8DFF"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        askNotificationPermission()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    // ------------------------------------------------------------------ UI

    private fun buildUi(): View {
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor(bgColor)) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(40))
        }
        scroll.addView(root)

        root.addView(title("uniShield"))
        root.addView(dim("WhatsApp + WhatsApp Business blocker · works without a computer"))

        // ---- status
        root.addView(sectionLabel("STATUS"))
        statusBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = card()
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        root.addView(statusBox)

        // ---- required permissions
        root.addView(sectionLabel("REQUIRED — tap each to open the exact page"))
        permsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(permsBox)

        // ---- optional: shizuku
        root.addView(sectionLabel("OPTIONAL — complete block (Shizuku)"))
        root.addView(dim(
            "Without Shizuku, the block screen appears the instant WhatsApp opens and WhatsApp is sent " +
            "to the home screen (Android does not let a normal app kill another app).\n\n" +
            "For a truly dead app — even reopened from Recents — connect Shizuku (free app, 2-minute " +
            "setup on the phone itself, no computer, no adb):"
        ))
        root.addView(actionButton("1 · Get Shizuku", cardColor, textColor) { openShizuku() })
        root.addView(actionButton("2 · Start Shizuku & allow uniShield", cardColor, textColor) {
            startShizuku()
        })
        root.addView(actionButton("3 · Hard-block now (needs Shizuku)", cardColor, accent) {
            hardBlock()
        })

        // ---- actions
        root.addView(sectionLabel("TEST"))
        root.addView(actionButton("Preview block screen", cardColor, textColor) {
            startActivity(Intent(this, BanPageActivity::class.java))
        })
        root.addView(actionButton("Open self-test report", cardColor, textColor) {
            startActivity(Intent(this, TestResultActivity::class.java))
        })
        root.addView(actionButton("Remove protection (before uninstall)", cardColor, danger) {
            confirmRemoveProtection()
        })

        return scroll
    }

    // ------------------------------------------------------------------ refresh

    private fun refresh() {
        if (!::statusBox.isInitialized) return
        statusBox.removeAllViews()
        permsBox.removeAllViews()

        val a11y = isAccessibilityEnabled()
        val shizukuReady = ShizukuShell.hasPermission()
        val shizukuInstalled = ShizukuShell.isInstalled(this)
        val whatsappInstalled = Blocker.installedBlocked(this).isNotEmpty()

        statusBox.addView(statusLine(
            if (a11y) "BLOCKING ACTIVE" else "NOT ARMED — enable Accessibility for uniShield",
            if (a11y) accent else danger, 16f, Typeface.BOLD
        ))
        statusBox.addView(statusLine(
            if (a11y) "WhatsApp is blocked the moment it opens."
            else "Tap the Accessibility row below to turn it on.",
            dimColor
        ))
        statusBox.addView(statusLine(
            "Shizuku complete-block: " + if (shizukuReady) "CONNECTED" else "not connected",
            if (shizukuReady) accent else dimColor
        ))
        statusBox.addView(statusLine(
            "WhatsApp installed: " + if (whatsappInstalled) "yes (being blocked)" else "no",
            dimColor
        ))

        // ---- permission rows (tap = exact page)
        permRow(
            "Accessibility service",
            "REQUIRED · detects WhatsApp instantly and closes it",
            a11y
        ) { openAccessibilitySettings() }

        permRow(
            if (shizukuInstalled) "Shizuku permission" else "Shizuku (not installed)",
            "OPTIONAL · complete block, survives Recents",
            shizukuReady
        ) {
            if (!shizukuInstalled) openShizuku()
            else startShizuku()
        }
    }

    private fun permRow(title: String, subtitle: String, ok: Boolean, onClick: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = card()
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            isClickable = true
            setOnClickListener { onClick() }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(this).apply {
            text = title
            setTextColor(Color.parseColor(textColor))
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            text = subtitle
            setTextColor(Color.parseColor(dimColor))
            textSize = 11f
            setPadding(0, dp(3), 0, 0)
        })
        row.addView(col)
        row.addView(TextView(this).apply {
            text = if (ok) "✓ ON" else "TAP →"
            setTextColor(Color.parseColor(if (ok) accent else danger))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
        })
        permsBox.addView(row)
    }

    // ------------------------------------------------------------------ settings intents (exact pages)

    private fun isAccessibilityEnabled(): Boolean {
        if (ShieldAccessibilityService.running) return true
        return try {
            val expected = ComponentName(this, ShieldAccessibilityService::class.java).flattenToString()
            (Settings.Secure.getString(
                contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: "").split(":").any { it.equals(expected, ignoreCase = true) }
        } catch (_: Throwable) {
            false
        }
    }

    /** Opens the accessibility page; OEMs hide the toggle deep inside, so hint clearly. */
    private fun openAccessibilitySettings() {
        val attempts = listOf(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            // MIUI / HyperOS accessibility lives under Security Center
            Intent().setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.accessibility.accessibilityscreen.AccessibilityActivity"
            ),
            Intent().setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.accessibility.AccessibilityActivity"
            )
        )
        openWithFallback(
            attempts,
            "Turn ON uniShield under \"Installed services\" / \"Downloaded apps\""
        )
    }

    private fun openWithFallback(attempts: List<Intent>, hint: String) {
        for (intent in attempts) {
            try {
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                toast(hint)
                return
            } catch (_: ActivityNotFoundException) {
                // next
            } catch (_: SecurityException) {
                // next
            }
        }
        toast("Open Settings → Accessibility → uniShield")
    }

    // ------------------------------------------------------------------ shizuku

    private fun openShizuku() {
        val isInstalled = ShizukuShell.isInstalled(this)
        if (isInstalled) {
            try {
                startActivity(packageManager.getLaunchIntentForPackage(ShizukuShell.SHIZUKU_PKG))
                toast("Start Shizuku (Wireless debugging → Start), then come back")
                return
            } catch (_: Throwable) {
            }
        }
        // Official download page
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
        } catch (_: Throwable) {
            toast("Open https://shizuku.rikka.app/download/")
        }
    }

    private fun startShizuku() {
        if (!ShizukuShell.isInstalled(this)) {
            openShizuku()
            return
        }
        if (!ShizukuShell.isBinderAlive()) {
            // Shizuku app is installed but not started; opening it lets the user press Start.
            try {
                startActivity(packageManager.getLaunchIntentForPackage(ShizukuShell.SHIZUKU_PKG))
            } catch (_: Throwable) {
            }
            toast("Press \"Start\" in Shizuku, then return here and tap again")
            return
        }
        if (!ShizukuShell.hasPermission()) {
            ShizukuShell.requestPermission()
            toast("Allow the Shizuku prompt, then tap again")
        } else {
            toast("Shizuku already connected ✓")
        }
        refresh()
    }

    private fun hardBlock() {
        if (!ShizukuShell.hasPermission()) {
            toast("Connect Shizuku first (steps 1–2 above)")
            return
        }
        val okAll = Blocker.BLOCKED.all { ShizukuShell.disableUser(it) }
        toast(if (okAll) "WhatsApp disabled at OS level ✓" else "Some packages were not installed")
    }

    private fun confirmRemoveProtection() {
        AlertDialog.Builder(this)
            .setTitle("Remove protection?")
            .setMessage("Re-enables WhatsApp, turns off the Accessibility blocker and the guard.")
            .setPositiveButton("Remove") { _, _ ->
                try {
                    Blocker.BLOCKED.forEach {
                        ShizukuShell.enableUser(it)
                        ShizukuShell.forceStop(it)
                    }
                    startService(
                        Intent(this, GuardService::class.java).setAction(GuardService.ACTION_CLOSE_APP)
                    )
                    toast("Protection removed")
                } catch (_: Throwable) {
                    toast("Removed")
                }
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun title(s: String) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
        setTextColor(Color.parseColor(accent))
        setTypeface(null, Typeface.BOLD)
    }

    private fun dim(s: String) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(Color.parseColor(dimColor))
        setLineSpacing(0f, 1.2f)
        setPadding(0, dp(6), 0, dp(10))
    }

    private fun sectionLabel(s: String) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        setTextColor(Color.parseColor(dimColor))
        letterSpacing = 0.2f
        setPadding(0, dp(18), 0, dp(6))
    }

    private fun card() = GradientDrawable().apply {
        setColor(Color.parseColor(cardColor))
        cornerRadius = dp(14).toFloat()
    }

    private fun actionButton(label: String, fill: String, fg: String, onClick: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.parseColor(fg))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(fill))
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54)
            ).apply { topMargin = dp(10) }
        }

    private fun statusLine(s: String, color: String, sp: Float = 13f, style: Int = Typeface.NORMAL) =
        TextView(this).apply {
            text = s
            setTextColor(Color.parseColor(color))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTypeface(null, style)
            setPadding(0, dp(4), 0, 0)
        }
}
