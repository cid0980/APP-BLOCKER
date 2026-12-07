package me.unishield.lock

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The block screen, drawn as an OVERLAY WINDOW instead of an Activity.
 *
 * Why: Android blocks "background activity launch" — a service that is not in the
 * foreground may not pop an Activity. That is what made the Activity version fail
 * on real phones while working in the emulator. An overlay window that we own needs
 * no activity-start exemption at all: we detect WhatsApp in the usage log, then
 * place a full-screen window directly on top of it.
 *
 * It imitates WhatsApp's own "safety check" notice: WhatsApp palette, WhatsApp
 * chrome, and a "review steps / reinstall" flow, so it reads as WhatsApp refusing
 * to run on this phone rather than as a third-party blocker.
 */
class BlockOverlay(private val context: Context) {

    companion object {
        private const val TAG = "uniShield"
        const val AUTO_CLOSE_MS = 10_000L
    }

    // Real WhatsApp dark-theme tokens (WhatsApp Web / Android dark).
    // Exact tokens: WhatsApp Android Material 3, AMOLED dark.
    private val colBg = Color.parseColor("#0B141A")       // surface / canvas
    private val colText = Color.parseColor("#E9EDEF")     // onSurface (heading)
    private val colDim = Color.parseColor("#8696A0")      // onSurfaceVariant (body)
    private val colGreen = Color.parseColor("#25D366")    // primary brand green
    private val colOnGreen = Color.parseColor("#0B141A")  // onPrimary
    private val colLink = Color.parseColor("#53BDEB")     // inline links

    private var root: View? = null
    private var wm: WindowManager? = null
    private var countdownText: TextView? = null
    private var ticker: Runnable? = null
    private val handler = Handler(Looper.getMainLooper())

    var onClose: (() -> Unit)? = null
    var isShowing = false
        private set

    /** View tree for an in-activity preview (same UI as the real overlay). */
    fun buildStandaloneView(): View {
        val v = build()
        isShowing = true
        return v
    }

    /** Applies the light-icon look once the preview view is attached. */
    fun styleSystemBars(anchor: View) = lightSystemBarIcons(anchor)

    /** Starts the 10 s countdown without an attached window (preview mode). */
    fun startTimerForPreview() {
        restartTimer()
    }

    fun show() {
        if (isShowing) {
            restartTimer()
            return
        }
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val view = build()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= 26)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.OPAQUE
        ).apply {
            // API 30+: do not fit content inside system-bar insets — we paint
            // every strip ourselves, otherwise the wallpaper shows through
            // the translucent navigation bar and the screen looks fake.
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    setFitInsetsTypes(0)
                } catch (t: Throwable) {
                    Log.w(TAG, "setFitInsetsTypes unsupported", t)
                }
            }
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        try {
            manager.addView(view, params)
            lightSystemBarIcons(view)
            root = view
            wm = manager
            isShowing = true
            restartTimer()
            Log.i(TAG, "block overlay shown")
        } catch (t: Throwable) {
            Log.w(TAG, "overlay addView failed", t)
        }
    }

    fun hide() {
        stopTimer()
        if (!isShowing) return
        try {
            wm?.removeView(root)
        } catch (t: Throwable) {
            Log.w(TAG, "overlay removeView failed", t)
        }
        root = null
        wm = null
        isShowing = false
        countdownText = null
        Log.i(TAG, "block overlay hidden")
    }

    private fun stopTimer() {
        ticker?.let { handler.removeCallbacks(it) }
        ticker = null
    }

    private fun restartTimer() {
        stopTimer()
        var left = (AUTO_CLOSE_MS / 1000).toInt()
        val r = object : Runnable {
            override fun run() {
                if (!isShowing) return
                countdownText?.text =
                    if (left > 0) "WhatsApp will close in $left s" else ""
                if (left > 0) {
                    left--
                    handler.postDelayed(this, 1000)
                } else {
                    if (root != null) close() else onClose?.invoke()
                }
            }
        }
        ticker = r
        handler.post(r)
    }

    private fun close() {
        hide()
        onClose?.invoke()
    }

    // ------------------------------------------------------------------ UI

    private fun build(): View {
        // Mirrors WhatsApp's onboarding screen structure:
        //   header (40dp, only the ⋮ button)
        //   logo container (flex, 76dp WhatsApp mark, vertically centred)
        //   bottom section (heading, legal text, green language pill, 42dp CTA)
        // 24dp horizontal gutters, 36dp bottom padding, NO app bar.
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colBg)
            isClickable = true          // swallow every touch: nothing underneath
            isFocusable = true
        }

        // status-bar strip: plain canvas colour (icons forced light)
        root.addView(View(context).apply {
            setBackgroundColor(colBg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, statusBarHeight()
            )
        })

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(36))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        // --- header: only the overflow button, right aligned
        content.addView(android.widget.ImageView(context).apply {
            setImageResource(R.drawable.ic_more)
            alpha = 0.6f
            setPadding(dp(6), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply {
                gravity = Gravity.END
            }
        })

        // --- logo container: takes all remaining space, centres the 76dp mark
        content.addView(android.widget.ImageView(context).apply {
            setImageResource(R.drawable.wa_logo)
            layoutParams = LinearLayout.LayoutParams(dp(76), dp(76)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(0)
            }
        })
        // spacer above and below the logo so it sits in the vertical middle
        val logoSpacerTop = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        val logoSpacerBottom = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        // re-order: header, spacer, logo, spacer, bottom section
        val header = content.getChildAt(0)
        val logo = content.getChildAt(1)
        content.removeAllViews()
        content.addView(header)
        content.addView(logoSpacerTop)
        content.addView(logo)
        content.addView(logoSpacerBottom)

        // --- bottom section
        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        bottom.addView(spannedText(
            "Welcome to WhatsApp",
            24f, colText, Typeface.DEFAULT_BOLD, 1.33f
        ).apply {
            setPadding(0, 0, 0, dp(12))
        })

        bottom.addView(spannedText(
            "Read our Privacy Policy. Tap \"Continue\" to accept our Terms of Service.",
            13f, colDim, Typeface.DEFAULT, 1.46f,
            links = listOf("Privacy Policy" to colLink, "Terms of Service" to colLink)
        ).apply {
            setPadding(0, 0, 0, dp(24))
        })

        // language selector pill: green icon, green label, green chevron, 8dp gaps
        bottom.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(android.widget.ImageView(context).apply {
                setImageResource(R.drawable.ic_globe_green)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                    rightMargin = dp(8)
                }
            })
            addView(textView("English", 14f, colGreen, Typeface.DEFAULT_BOLD))
            addView(android.widget.ImageView(context).apply {
                setImageResource(R.drawable.ic_chevron_green)
                layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply {
                    leftMargin = dp(8)
                }
            })
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(24) }
        })

        // primary CTA: full width, 42dp, stadium, brand green, dark label
        bottom.addView(android.widget.Button(context).apply {
            text = "Close WhatsApp"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(colOnGreen)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0f
            stateListAnimator = null
            background = GradientDrawable().apply {
                setColor(colGreen)
                cornerRadius = dp(21).toFloat()
            }
            setOnClickListener { close() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42)
            )
        })

        countdownText = textView("", 11f, colDim, Typeface.DEFAULT).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        }
        bottom.addView(countdownText)

        content.addView(bottom)
        root.addView(content)

        // navigation-bar strip: canvas colour, never transparent
        root.addView(View(context).apply {
            setBackgroundColor(colBg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                if (navigationBarHeight() > 0) navigationBarHeight() else dp(24)
            )
        })
        return root
    }

    private fun spannedText(
        text: String,
        sp: Float,
        color: Int,
        family: Typeface,
        lineHeight: Float,
        links: List<Pair<String, Int>> = emptyList()
    ): TextView {
        val spannable = android.text.SpannableString(text)
        links.forEach { (phrase, linkColor) ->
            val i = text.indexOf(phrase)
            if (i >= 0) {
                spannable.setSpan(
                    android.text.style.ForegroundColorSpan(linkColor),
                    i, i + phrase.length,
                    android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                spannable.setSpan(
                    android.text.style.StyleSpan(Typeface.BOLD),
                    i, i + phrase.length,
                    android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        return TextView(context).apply {
            this.text = spannable
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            this.typeface = family
            gravity = Gravity.CENTER
            setLineSpacing(0f, lineHeight)
        }
    }

    private fun textView(s: String, sp: Float, color: Int, family: Typeface): TextView =
        TextView(context).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            typeface = family
        }

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    /** Our bars are dark, so the status/nav icons must be light. */
    private fun lightSystemBarIcons(anchor: View) {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                anchor.windowInsetsController?.setSystemBarsAppearance(
                    0,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                )
            } else if (Build.VERSION.SDK_INT >= 23) {
                @Suppress("DEPRECATION")
                val vis = anchor.systemUiVisibility
                @Suppress("DEPRECATION")
                anchor.systemUiVisibility =
                    vis and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "system bar icon styling skipped", t)
        }
    }

    /** Height of the status bar, read from the system resources (no AndroidX needed). */
    private fun statusBarHeight(): Int = try {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        if (id > 0) context.resources.getDimensionPixelSize(id) else dp(24)
    } catch (_: Throwable) {
        dp(24)
    }

    private fun navigationBarHeight(): Int = try {
        val id = context.resources.getIdentifier("navigation_bar_height", "dimen", "android")
        if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    } catch (_: Throwable) {
        0
    }
}
