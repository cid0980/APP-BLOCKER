package me.unishield.lock

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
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
 * It is a prank-style screen for your own device — it does not contact any server.
 */
class BanPageActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.parseColor("#07090C")
        window.navigationBarColor = Color.parseColor("#07090C")
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.statusBars())
                it.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }

        setContentView(buildPage())
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        goHome()
    }

    private fun buildPage(): View {
        val ref = "WS-" + Random.nextInt(100, 999) + "-" +
            Integer.toHexString(Random.nextInt(0x1000, 0xFFFF)).uppercase()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#07090C"))
            setPadding(dp(32), dp(32), dp(32), dp(32))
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

        root.addView(Button(this).apply {
            text = "OK"
            isAllCaps = false
            setTextColor(Color.parseColor("#07090C"))
            background = roundedBg("#2EE6A8", 14)
            setOnClickListener { goHome() }
            val lp = LinearLayout.LayoutParams(dp(160), dp(52))
            lp.topMargin = dp(28)
            layoutParams = lp
        })

        return root
    }

    private fun goHome() {
        try {
            val home = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(home)
        } catch (_: Throwable) {
        }
        finish()
    }

    private fun text(s: String, sp: Float, color: String, family: Typeface): TextView =
        TextView(this).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(Color.parseColor(color))
            typeface = family
        }

    private fun roundedBg(color: String, radiusDp: Int) =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.parseColor(color))
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun dp(v: Int): Int =
        (v * resources.displayMetrics.density).toInt()
}
