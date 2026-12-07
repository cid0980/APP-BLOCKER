package me.unishield.lock

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.random.Random

/**
 * Full-screen "your number and IP are banned" page.
 *
 * - Opaque, focusable, touchable: NOTHING on WhatsApp underneath is reachable.
 * - Auto-closes after AUTO_CLOSE_MS together with the blocked app (which the
 *   guard also force-stops) unless the user taps OK first.
 * - Purely local prank screen for your own device — it never contacts a server.
 */
class BanPageActivity : Activity() {

    companion object {
        /** Auto-dismiss the error screen (and the blocked app) after this long. */
        const val AUTO_CLOSE_MS = 10_000L
    }

    private var finished = false
    private val handler = Handler(Looper.getMainLooper())

    private val autoClose = Runnable { dismissAndCloseApp() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Make the window fully opaque so the tapped-through bug can't happen.
        window.setBackgroundDrawableResource(android.R.color.black)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setDimAmount(1f)
        window.statusBarColor = Color.parseColor("#07090C")
        window.navigationBarColor = Color.parseColor("#07090C")
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        setContentView(buildPage())

        if (Build.VERSION.SDK_INT >= 30) {
            try {
                window.insetsController?.let {
                    it.hide(WindowInsets.Type.statusBars())
                    it.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } catch (t: Throwable) {
                android.util.Log.w("uniShield", "insets unavailable", t)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        handler.removeCallbacks(autoClose)
        handler.postDelayed(autoClose, AUTO_CLOSE_MS)
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(autoClose)
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoClose)
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Back = dismiss the error and close the blocked app too.
        dismissAndCloseApp()
    }

    /** Closes this page AND force-stops the blocked app so it can't stay behind. */
    private fun dismissAndCloseApp() {
        if (finished) return
        finished = true

        forceStopBlockedApps()

        try {
            startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Throwable) {
        }
        finish()
    }

    /** Device-owner apps may force-stop other packages. Stops WhatsApp cold. */
    private fun forceStopBlockedApps() {
        try {
            val dpm = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
            if (!dpm.isDeviceOwnerApp(packageName)) return
            val owner = ComponentName(this, AdminReceiver::class.java)
            Blocker.BLOCKED.forEach { pkg ->
                try {
                    dpm.forceStopPackage(owner, pkg)
                } catch (t: Throwable) {
                    android.util.Log.w("uniShield", "forceStop $pkg failed: ${t.message}")
                }
            }
        } catch (t: Throwable) {
            android.util.Log.w("uniShield", "forceStop unavailable", t)
        }
    }

    private fun buildPage(): View {
        val ref = "WS-" + Random.nextInt(100, 999) + "-" +
            Integer.toHexString(Random.nextInt(0x1000, 0xFFFF)).uppercase()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#07090C"))
            setPadding(dp(32), dp(32), dp(32), dp(32))
            // Absorb every touch so nothing falls through to the app underneath.
            isClickable = true
            isFocusable = true
            setOnClickListener { /* swallow */ }
        }

        root.addView(text("ACCESS · REVOKED", 12f, "#FF5A5F", Typeface.DEFAULT_BOLD).apply {
            letterSpacing = 0.25f
            gravity = Gravity.CENTER
        })

        root.addView(text("\nAccount banned", 30f, "#FFFFFF", Typeface.DEFAULT_BOLD).apply {
            gravity = Gravity.CENTER
        })

        val body = "This number and network address (IP) have been flagged " +
            "for violating the WhatsApp Terms of Service.\n\n" +
            "WhatsApp can no longer be used on this device. Removing and reinstalling the app " +
            "will not lift this restriction."
        root.addView(text("\n$body", 15f, "#B9C0CC", Typeface.DEFAULT).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.25f)
        })

        root.addView(text("\nReference: $ref", 12f, "#5A6572", Typeface.MONOSPACE).apply {
            gravity = Gravity.CENTER
        })

        val countdown = text("", 12f, "#8A97A5", Typeface.DEFAULT).apply {
            gravity = Gravity.CENTER
        }
        root.addView(countdown.apply { setPadding(0, dp(14), 0, 0) })

        root.addView(Button(this).apply {
            text = "OK"
            isAllCaps = false
            setTextColor(Color.parseColor("#07090C"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2EE6A8"))
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener { dismissAndCloseApp() }
            val lp = LinearLayout.LayoutParams(dp(160), dp(52))
            lp.topMargin = dp(18)
            layoutParams = lp
        })

        // Live countdown text ("closing in 10…")
        val ticker = object : Runnable {
            var left = AUTO_CLOSE_MS / 1000
            override fun run() {
                if (finished) return
                countdown.text = if (left > 0) "Closing automatically in ${left}s" else ""
                if (left > 0) {
                    left--
                    handler.postDelayed(this, 1000)
                }
            }
        }
        handler.post(ticker)

        return root
    }

    private fun text(s: String, sp: Float, color: String, family: Typeface): TextView =
        TextView(this).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(Color.parseColor(color))
            typeface = family
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
