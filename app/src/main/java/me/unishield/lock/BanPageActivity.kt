package me.unishield.lock

import android.app.Activity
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

/**
 * Professional full-screen block notice.
 *
 * - Outermost window: nothing underneath is visible or tappable.
 * - Stays until WhatsApp is closed; auto-closes after AUTO_CLOSE_MS.
 * - "Close WhatsApp" sends the app home and, with Shizuku connected, hard-stops it.
 * - Deliberately NO fake "banned" claim: looks like a legitimate device policy screen.
 */
class BanPageActivity : Activity() {

    companion object {
        const val AUTO_CLOSE_MS = 10_000L
    }

    private var closing = false
    private val handler = Handler(Looper.getMainLooper())
    private val autoClose = Runnable { closeWhatsAppAndPage() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.setBackgroundDrawableResource(android.R.color.black)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setDimAmount(1f)
        window.statusBarColor = Color.parseColor("#0F1419")
        window.navigationBarColor = Color.parseColor("#0F1419")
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // If the blocked app is re-detected while this page is up, restart the timer.
        handler.removeCallbacks(autoClose)
        handler.postDelayed(autoClose, AUTO_CLOSE_MS)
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
        closeWhatsAppAndPage()
    }

    /**
     * Closes WhatsApp, then always leaves the block page — so the user never
     * ends up back inside the blocked app.
     */
    private fun closeWhatsAppAndPage() {
        if (closing) return
        closing = true

        // Kill it if possible (Shizuku), otherwise send it home from the guard.
        if (ShizukuShell.hasPermission()) {
            Blocker.BLOCKED.forEach { ShizukuShell.forceStop(it) }
        }
        try {
            sendBroadcast(Intent(GuardService.ACTION_CLOSE_APP).setPackage(packageName))
        } catch (_: Throwable) {
        }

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

    private fun buildPage(): View {
        val colBg = Color.parseColor("#0F1419")
        val colCard = Color.parseColor("#171E26")
        val colText = Color.parseColor("#EAF0F6")
        val colDim = Color.parseColor("#93A1B0")
        val colAccent = Color.parseColor("#4C8DFF")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(colBg)
            setPadding(dp(28), dp(28), dp(28), dp(28))
            isClickable = true
            isFocusable = true
            setOnClickListener { }
        }

        // Shield emblem
        val shield = android.widget.ImageView(this).apply {
            setImageDrawable(android.graphics.drawable.GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(colAccent)
                setSize(dp(72), dp(72))
            })
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72)).apply {
                gravity = Gravity.CENTER
            }
        }
        root.addView(shield)
        root.addView(textView("Blocked by device policy", 20f, colText, Typeface.DEFAULT_BOLD).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, dp(10))
        })

        root.addView(textView(
            "WhatsApp and WhatsApp Business are disabled on this device. " +
                "This restriction was set by the device owner and cannot be lifted from inside the app.",
            14f, colDim, Typeface.DEFAULT
        ).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.35f)
        })

        // Info card
        val cardView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(colCard)
                cornerRadius = dp(14).toFloat()
            }
            setPadding(dp(18), dp(16), dp(18), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(26) }
        }
        cardView.addView(infoRow("Policy", "App restriction"))
        cardView.addView(infoRow("Blocked apps", "WhatsApp · WhatsApp Business"))
        cardView.addView(infoRow("Status", "Enforced on this device"))
        root.addView(cardView)

        val countdown = textView("", 12f, colDim, Typeface.DEFAULT).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(22), 0, dp(10))
        }
        root.addView(countdown)

        root.addView(Button(this).apply {
            text = "Close WhatsApp"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(colAccent)
                cornerRadius = dp(12).toFloat()
            }
            setOnClickListener { closeWhatsAppAndPage() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
            )
        })

        // countdown ticker
        val ticker = object : Runnable {
            var secondsLeft = (AUTO_CLOSE_MS / 1000).toInt()
            override fun run() {
                if (closing) return
                countdown.text = if (secondsLeft > 0) "Closing automatically in ${secondsLeft}s" else ""
                if (secondsLeft > 0) {
                    secondsLeft--
                    handler.postDelayed(this, 1000)
                }
            }
        }
        handler.post(ticker)
        return root
    }

    private fun infoRow(label: String, value: String): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(7), 0, dp(7))
            addView(textView(label, 12f, Color.parseColor("#93A1B0"), Typeface.DEFAULT).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f)
            })
            addView(textView(value, 13f, Color.parseColor("#EAF0F6"), Typeface.DEFAULT_BOLD).apply {
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.6f)
            })
        }

    private fun textView(s: String, sp: Float, color: Int, family: Typeface): TextView =
        TextView(this).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            typeface = family
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
