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
        if (hasUsageAccess() && Settings.canDrawOverlays(this)) {
            startService(Intent(this, GuardService::class.java))
            GuardWatchdog.schedule(this)
        }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (hasUsageAccess() && Settings.canDrawOverlays(this) && !GuardService.running) {
            startService(Intent(this, GuardService::class.java))
        }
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

        // ---- actions
        root.addView(sectionLabel("TEST"))
        root.addView(actionButton("Test block now (real overlay)", cardColor, accent) {
            if (!GuardService.running) {
                startService(Intent(this, GuardService::class.java))
                toast("Guard started — trying again in a moment")
                window.decorView.postDelayed({
                    sendBroadcast(Intent(GuardService.ACTION_TEST_BAN).setPackage(packageName))
                }, 800)
            } else {
                sendBroadcast(Intent(GuardService.ACTION_TEST_BAN).setPackage(packageName))
            }
        })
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

        val usage = hasUsageAccess()
        val overlay = Settings.canDrawOverlays(this)
        val guard = GuardService.running
        val armed = usage && overlay && guard
        val whatsappInstalled = Blocker.installedBlocked(this).isNotEmpty()

        statusBox.addView(statusLine(
            if (armed) "BLOCKING ACTIVE"
            else "NOT ARMED — enable the 2 permissions below",
            if (armed) accent else danger, 16f, Typeface.BOLD
        ))
        statusBox.addView(statusLine(
            if (armed) "WhatsApp is covered the moment it opens."
            else "uniShield needs Usage access and Display over apps.",
            dimColor
        ))
        statusBox.addView(statusLine(
            "No accessibility used · UPI payments unaffected",
            accent
        ))
        statusBox.addView(statusLine(
            "WhatsApp installed: " + if (whatsappInstalled) "yes (being blocked)" else "no",
            dimColor
        ))

        permRow(
            "Usage access",
            "REQUIRED · tells uniShield when WhatsApp opens",
            usage
        ) { openUsageAccess() }

        permRow(
            "Display over other apps",
            "REQUIRED · shows the block page and leaves the app",
            overlay
        ) { openOverlay() }

        permRow(
            "Guard service",
            if (guard) "RUNNING · tap to stop" else "STOPPED · tap to start",
            guard
        ) {
            if (GuardService.running) stopService(Intent(this, GuardService::class.java))
            else startService(Intent(this, GuardService::class.java))
            refresh()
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

    private fun hasUsageAccess(): Boolean = try {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29)
            appOps.unsafeCheckOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), packageName
            )
        else @Suppress("DEPRECATION") appOps.checkOpNoThrow(
            android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(), packageName
        )
        mode == android.app.AppOpsManager.MODE_ALLOWED
    } catch (_: Throwable) {
        false
    }

    /** Opens the Usage access page; tries package-scoped first, then OEM paths. */
    private fun openUsageAccess() {
        val attempts = listOf(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
            Intent().setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.permissions.PermissionsEditorActivity"
            ).putExtra("extra_pkgname", packageName)
        )
        openWithFallback(
            attempts,
            "Find uniShield in the list and turn \"Permit usage access\" ON"
        )
    }

    /** Opens the Display-over-apps page for uniShield directly. */
    private fun openOverlay() {
        val attempts = listOf(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        )
        openWithFallback(
            attempts,
            "Turn ON \"Display over other apps\" (Allow display over other apps)"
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
        toast("Open Settings → Apps → Special access → uniShield")
    }

    // ------------------------------------------------------------------ shizuku

    private fun confirmRemoveProtection() {
        AlertDialog.Builder(this)
            .setTitle("Remove protection?")
            .setMessage("Stops the guard so WhatsApp opens normally again.")
            .setPositiveButton("Remove") { _, _ ->
                try {
                    stopService(Intent(this, GuardService::class.java))
                    toast("Protection removed — you can uninstall uniShield")
                } catch (_: Throwable) {
                    toast("Removed")
                }
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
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
