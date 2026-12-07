package me.unishield.lock

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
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

    private lateinit var dpm: DevicePolicyManager
    private lateinit var admin: ComponentName

    private lateinit var statusBox: LinearLayout
    private lateinit var modeButtons: LinearLayout
    private lateinit var serviceButton: Button

    private val bgColor = "#0B0F14"
    private val cardColor = "#131A22"
    private val textColor = "#E7ECF2"
    private val dimColor = "#8A97A5"
    private val accent = "#2EE6A8"
    private val danger = "#FF5A5F"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        admin = ComponentName(this, AdminReceiver::class.java)

        setContentView(buildUi())
        askNotificationPermission()
        startGuardIfNeeded()
        refresh()
        if (intent?.getBooleanExtra("preview_ban", false) == true) previewBan()
    }

    /** Opening the app arms protection — it exists to be on. */
    private fun startGuardIfNeeded() {
        if (GuardService.running) return
        try {
            startForegroundService(Intent(this, GuardService::class.java))
        } catch (_: Throwable) {
        }
    }

    private fun previewBan() {
        startActivity(
            Intent(this, BanPageActivity::class.java)
                .putExtra(GuardService.EXTRA_REASON, "preview")
        )
    }

    override fun onResume() {
        super.onResume()
        // Cheap idempotent re-apply: opening the app is how the owner (re)arms
        // after granting device-owner status.
        if (Blocker.isDeviceOwner(this)) Blocker.applyMode(this)
        startGuardIfNeeded()
        refresh()
    }

    // ------------------------------------------------------------------ UI

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(bgColor))
            setPadding(dp(20), dp(28), dp(20), dp(36))
        }

        root.addView(title("uniShield"))
        root.addView(dim("WhatsApp + WhatsApp Business blocker · device-owner mode"))

        // ---- status card
        root.addView(sectionLabel("STATUS"))
        statusBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = card()
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        root.addView(statusBox)

        // ---- mode card
        root.addView(sectionLabel("BLOCK MODE"))
        root.addView(dim("Suspend: greyed icon + 'paused by admin' dialog + real force-stop.\nHide: app vanishes from the launcher entirely."))
        modeButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 2f
        }
        root.addView(modeButtons)

        // ---- actions
        root.addView(sectionLabel("ACTIONS"))
        serviceButton = actionButton("Start guard", accent, "#07090C") { toggleService() }
        root.addView(serviceButton)
        root.addView(actionButton("Preview ban page", cardColor, textColor) { previewBan() })
        root.addView(actionButton("Suspend now ✕ test", cardColor, textColor) { suspendNow() })
        root.addView(actionButton("Temporarily suspend protection", cardColor, textColor) { unsuspendNow() })
        root.addView(actionButton("Open app permissions helper", cardColor, textColor) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        })
        root.addView(actionButton("Remove protection (needed before uninstall)", cardColor, danger) {
            confirmRemoveProtection()
        })

        // ---- setup
        root.addView(sectionLabel("ONE-TIME SETUP (computer, 10 min)"))
        root.addView(dim(
            "1. On the phone: Settings → About → tap \"Build number\" 7× to unlock Developer options.\n" +
            "2. Developer options → enable USB debugging. Connect USB, allow the computer.\n" +
            "3. On the computer run the command below (ADB from platform-tools).\n" +
            "4. Keep this app installed — then install WhatsApp to see the ban page.\n\n" +
            "⚠ set-device-owner only works on a phone with NO Google accounts added yet. " +
            "On Xiaomi/Redmi/OPPO/Vivo: remove all accounts first (Settings → Accounts), " +
            "or factory reset and skip account setup, then run the command."
        ))

        val cmd = "adb shell dpm set-device-owner me.unishield.lock/.AdminReceiver"
        root.addView(codeBlock(cmd))
        root.addView(dim("If it says \"already set\", run once:\n" +
            "adb shell pm uninstall --user 0 com.whatsapp ; adb shell pm uninstall --user 0 com.whatsapp.w4b\n" +
            "…then reinstall what you need and try the command again."))

        root.addView(dim("\nYou also need the permissions marked ✗ above: Usage access + Display over other apps. " +
            "Tap each one in Status to open its settings page."))

        val scroll = ScrollView(this).apply { addView(root) }
        return scroll
    }

    private fun refresh() {
        if (!::statusBox.isInitialized) return
        statusBox.removeAllViews()

        val owner = try { dpm.isDeviceOwnerApp(packageName) } catch (_: Throwable) { false }
        val active = try { dpm.isAdminActive(admin) } catch (_: Throwable) { false }
        val service = GuardService.running
        val usage = hasUsageAccess()
        val overlay = Settings.canDrawOverlays(this)
        val notif = notificationEnabled()
        val blockedNow = blockedState()

        statusRow("Device owner", owner)
        statusRow("Admin active", active)
        statusRow("Guard service", service)
        statusRow("Usage access", usage, "tap to grant")
        statusRow("Display over other apps", overlay, "tap to grant")

        if (Build.VERSION.SDK_INT >= 33) statusRow("Notifications", notif, "tap to grant")

        statusBox.addView(statusLine(
            "Block mode: " + if (Blocker.mode(this) == Blocker.MODE_HIDE) "Hide" else "Suspend",
            dimColor
        ))
        statusBox.addView(statusLine(
            "WhatsApp blocked right now: " + when (blockedNow) {
                null -> "n/a (no owner or not installed)"
                true -> "YES"
                false -> "not yet"
            },
            if (blockedNow == true) accent else if (blockedNow == null) danger else dimColor
        ))

        val protectionOn = service && owner
        statusBox.addView(statusLine(
            if (protectionOn) "PROTECTION: LOCKED IN" else "PROTECTION: NOT ARMED",
            if (protectionOn) accent else danger, 16f, Typeface.BOLD
        ))

        // mode buttons
        modeButtons.removeAllViews()
        val isHide = Blocker.mode(this) == Blocker.MODE_HIDE
        modeButtons.addView(modeButton("Suspend", !isHide) {
            Blocker.setMode(this, Blocker.MODE_SUSPEND)
            applyMode()
        })
        modeButtons.addView(modeButton("Hide", isHide) {
            Blocker.setMode(this, Blocker.MODE_HIDE)
            applyMode()
        })

        serviceButton.text = if (service) "Stop guard (disarm)" else "Start guard (arm)"
        serviceButton.setTextColor(
            Color.parseColor(if (service) textColor else "#07090C")
        )
    }

    private fun statusRow(label: String, ok: Boolean, hint: String = "") {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(5), 0, dp(5))
        }
        row.addView(TextView(this).apply {
            text = label
            setTextColor(Color.parseColor(textColor))
            textSize = 15f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(TextView(this).apply {
            text = if (ok) "✓ OK" else "✗ NEEDED"
            setTextColor(Color.parseColor(if (ok) accent else danger))
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
        })
        row.isClickable = true
        row.setOnClickListener { openFor(label) }
        statusBox.addView(row)
    }

    private fun openFor(label: String) {
        when {
            label == "Usage access" -> openUsageAccess()
            label == "Display over other apps" -> openOverlay()
            label == "Notifications" -> openNotifications()
            label == "Device owner" || label == "Admin active" -> showOwnerHelp()
            else -> {}
        }
    }

    /** Lands directly on uniShield's row in Usage access (falls back through OEMs). */
    private fun openUsageAccess() {
        val attempts = listOf(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
            // MIUI / HyperOS hides usage access under Security Center
            Intent().setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.permissions.PermissionsEditorActivity"
            ).putExtra("extra_pkgname", packageName),
            Intent().setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.permissions.AppPermissionsEditorActivity"
            ).putExtra("extra_pkgname", packageName)
        )
        openWithFallback(attempts, "Turn usage access ON for uniShield, then come back")
    }

    /** Lands directly on the "Display over other apps" page for uniShield. */
    private fun openOverlay() {
        val attempts = listOf(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
            // MIUI / HyperOS
            Intent().setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.permissions.PermissionsEditorActivity"
            ).putExtra("extra_pkgname", packageName),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        )
        openWithFallback(attempts, "Turn ON \"Display over other apps\" for uniShield, then come back")
    }

    private fun openNotifications() {
        val i = if (Build.VERSION.SDK_INT >= 26)
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        else
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        openWithFallback(
            listOf(i, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))),
            "Allow notifications for uniShield"
        )
    }

    /** Try each intent until one opens; show a hint Toast so the user knows what to do. */
    private fun openWithFallback(attempts: List<Intent>, hint: String) {
        for (intent in attempts) {
            try {
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                toast(hint)
                return
            } catch (_: Throwable) {
                // try the next one
            }
        }
        toast("Open Settings → Apps → uniShield and allow it there")
    }

    private fun showOwnerHelp() {
        AlertDialog.Builder(this)
            .setTitle("Make this app Device Owner")
            .setMessage(
                "This is a one-time step on a computer.\n\n" +
                "1. Install ADB (platform-tools) on the computer.\n" +
                "2. Connect the phone by USB and allow debugging.\n" +
                "3. Run:\n\n" +
                "adb shell dpm set-device-owner me.unishield.lock/.AdminReceiver\n\n" +
                "It fails if the phone has any Google account added. Remove accounts " +
                "(Settings → Accounts) or factory reset, then try again."
            )
            .setPositiveButton("Copy command") { _, _ ->
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText(
                    "cmd", "adb shell dpm set-device-owner me.unishield.lock/.AdminReceiver"
                ))
                toast("Copied")
            }
            .setNegativeButton("Close", null)
            .show()
    }

    // ------------------------------------------------------------------ actions

    private fun toggleService() {
        val i = Intent(this, GuardService::class.java)
        if (GuardService.running) {
            stopService(i)
            toast("Guard stopped — protection is off")
        } else {
            startForegroundService(i)
            applyMode()
            toast("Guard armed")
        }
        // let the service flip its own running flag before refresh
        statusBox.postDelayed({ refresh() }, 300)
    }

    private fun suspendNow() {
        val owner = try { dpm.isDeviceOwnerApp(packageName) } catch (_: Throwable) { false }
        if (!owner) {
            toast("Needs device owner (run the adb command first)")
            return
        }
        setBlocked(true)
        toast("Suspended")
        refresh()
    }

    private fun unsuspendNow() {
        val owner = try { dpm.isDeviceOwnerApp(packageName) } catch (_: Throwable) { false }
        if (!owner) return
        setBlocked(false)
        toast("Protection temporarily lifted — tap Suspend or restart guard to re-arm")
        refresh()
    }

    private fun confirmRemoveProtection() {
        AlertDialog.Builder(this)
            .setTitle("Remove protection?")
            .setMessage(
                "This un-suspends WhatsApp, stops the guard and gives up device-owner " +
                "status. Do this only if you want to uninstall uniShield or stop the block."
            )
            .setPositiveButton("Remove") { _, _ -> removeProtection() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun removeProtection() {
        try {
            if (GuardService.running) stopService(Intent(this, GuardService::class.java))
            Blocker.setBlocked(this, Blocker.BLOCKED, false)
            if (dpm.isDeviceOwnerApp(packageName)) {
                dpm.clearDeviceOwnerApp(packageName)
            }
            if (dpm.isAdminActive(admin)) dpm.removeActiveAdmin(admin)
            toast("Protection removed — you can uninstall uniShield now")
        } catch (t: Throwable) {
            toast("Could not clear: ${t.message}")
        }
        refresh()
    }

    private fun applyMode() {
        Blocker.applyMode(this)
        refresh()
    }

    private fun setBlocked(blocked: Boolean) {
        Blocker.setBlocked(this, Blocker.BLOCKED, blocked)
    }

    private fun blockedState(): Boolean? = Blocker.blockedState(this)

    private fun hasUsageAccess(): Boolean {
        return try {
            val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= 29) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Throwable) { false }
    }

    private fun notificationEnabled(): Boolean {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return nm.areNotificationsEnabled()
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun prefs() = getSharedPreferences("unishield", MODE_PRIVATE)

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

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
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54)
            )
            lp.topMargin = dp(10)
            layoutParams = lp
        }

    private fun modeButton(label: String, selected: Boolean, onClick: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.parseColor(if (selected) "#07090C" else textColor))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(if (selected) accent else cardColor))
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener { onClick() }
            val lp = LinearLayout.LayoutParams(0, dp(48), 1f)
            lp.setMargins(dp(4), dp(8), dp(4), dp(8))
            layoutParams = lp
        }

    private fun codeBlock(code: String) = TextView(this).apply {
        text = code
        typeface = Typeface.MONOSPACE
        setTextColor(Color.parseColor("#FFD166"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#0A0D11"))
            cornerRadius = dp(10).toFloat()
        }
        setPadding(dp(12), dp(12), dp(12), dp(12))
        isClickable = true
        setOnClickListener {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("cmd", code))
            toast("Copied")
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = dp(6)
        lp.bottomMargin = dp(6)
        layoutParams = lp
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
