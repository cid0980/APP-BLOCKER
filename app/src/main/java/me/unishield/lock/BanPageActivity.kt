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
 * - "Close WhatsApp" closes the page and sends the device home, leaving WhatsApp.
 * - Styled in WhatsApp's own dark palette (green bar, #0B141A body, #005C4B button)
 *   with a red danger sign, so it reads as WhatsApp blocking this phone.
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
        window.statusBarColor = Color.parseColor("#1F2C33")
        window.navigationBarColor = Color.parseColor("#0B141A")
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        setContentView(buildPage())

        // Status bar stays visible: a real in-app notice, not a full takeover.
        // White icons on WhatsApp's dark top bar.
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                window.insetsController?.setSystemBarsAppearance(
                    0,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                )
            } else if (Build.VERSION.SDK_INT >= 23) {
                @Suppress("DEPRECATION")
                val vis = window.decorView.systemUiVisibility
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility =
                    vis and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            }
        } catch (t: Throwable) {
            android.util.Log.w("uniShield", "status bar styling skipped", t)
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

        // Ask the guard to leave the app (HOME intent) after we close.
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
        // WhatsApp's real palette (dark mode) so the notice reads as WhatsApp's own.
        val colBg = Color.parseColor("#0B141A")      // WhatsApp chat background
        val colTop = Color.parseColor("#1F2C33")     // WhatsApp top bar
        val colCard = Color.parseColor("#111B21")    // WhatsApp cards
        val colDivider = Color.parseColor("#2A3942") // WhatsApp dividers
        val colText = Color.parseColor("#E9EDEF")    // WhatsApp primary text
        val colDim = Color.parseColor("#A3B1BA")     // WhatsApp secondary text, lightened for legibility
        val colGreen = Color.parseColor("#00A884")   // WhatsApp brand green
        val colDanger = Color.parseColor("#F15C5C")  // warning red

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colBg)
        }

        // --- WhatsApp-style top bar
        val appBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(colTop)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        appBar.addView(android.widget.ImageView(this).apply {
            setImageDrawable(GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(colGreen)
            })
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                rightMargin = dp(12)
            }
        })
        appBar.addView(textView("WhatsApp", 17f, colText, Typeface.DEFAULT_BOLD))
        root.addView(appBar)

        // --- centred message block (mobile-shaped, like the screenshot you sent)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(52), dp(28), dp(24))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        body.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.warn_triangle)
            layoutParams = LinearLayout.LayoutParams(dp(104), dp(104))
        })

        body.addView(textView(
            "WhatsApp blocked this\nphone for safety",
            24f, colText, Typeface.DEFAULT_BOLD
        ).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(2).toFloat(), 1.15f)
            setPadding(0, dp(26), 0, dp(14))
        })

        body.addView(textView(
            "Access to WhatsApp on this device has been blocked. " +
                "No messages can be sent or received on this phone.",
            15f, colDim, Typeface.DEFAULT
        ).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1.4f)
        })

        // --- info card, WhatsApp list style
        val cardView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(colCard)
                cornerRadius = dp(12).toFloat()
            }
            setPadding(dp(18), dp(8), dp(18), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(30) }
        }
        cardView.addView(infoRow("Service", "WhatsApp · WhatsApp Business"))
        cardView.addView(divider(colDivider))
        cardView.addView(infoRow("Date", todayLabel()))
        cardView.addView(divider(colDivider))
        cardView.addView(infoRow("Reason", "Safety restriction", colDanger))
        body.addView(cardView)

        // --- green pill button like WhatsApp's primary action
        body.addView(Button(this).apply {
            text = "Close WhatsApp"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#005C4B"))
                cornerRadius = dp(24).toFloat()
            }
            setOnClickListener { closeWhatsAppAndPage() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50)
            ).apply { topMargin = dp(30) }
        })

        // --- countdown, small and quiet
        val countdown = textView("", 12f, colDim, Typeface.DEFAULT).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }
        body.addView(countdown)
        root.addView(body)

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

    private fun divider(color: Int): View = View(this).apply {
        setBackgroundColor(color)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(1)
        )
    }

    private fun todayLabel(): String =
        java.text.SimpleDateFormat("d MMM yyyy · h:mm a", java.util.Locale.getDefault())
            .format(java.util.Date())

    private fun infoRow(
        label: String,
        value: String,
        valueColor: Int = Color.parseColor("#E9EDEF")
    ): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(15), 0, dp(15))
            addView(textView(label, 13f, Color.parseColor("#8696A0"), Typeface.DEFAULT).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(textView(value, 13f, valueColor, Typeface.DEFAULT_BOLD).apply {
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
