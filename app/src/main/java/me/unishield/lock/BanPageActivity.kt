package me.unishield.lock

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
 * It is a prank-style screen for your own device — it never contacts a server.
 *
 * The activity starts with a transparent window (see BanTheme) so Android 12+
 * treats the launch as user-visible-intent (allowed from the guard service),
 * then switches to an opaque black window in onStart.
 */
class BanPageActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Once visible, make the window fully opaque.
        window.setBackgroundDrawableResource(android.R.color.black)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.parseColor("#07090C")
        window.navigationBarColor = Color.parseColor("#07090C")
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        setContentView(buildPage())

        // Insets controller only exists once the content view is attached —
        // touching it earlier throws on some API levels.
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
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2EE6A8"))
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener { goHome() }
            val lp = LinearLayout.LayoutParams(dp(160), dp(52))
            lp.topMargin = dp(28)
            layoutParams = lp
        })

        return root
    }

    private fun goHome() {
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

    private fun text(s: String, sp: Float, color: String, family: Typeface): TextView =
        TextView(this).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(Color.parseColor(color))
            typeface = family
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
