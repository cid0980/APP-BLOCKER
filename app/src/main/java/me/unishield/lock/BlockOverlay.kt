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
    private val colBg = Color.parseColor("#111B21")       // main app background / canvas
    private val colTop = Color.parseColor("#202C33")      // top app bar, incoming bubbles
    private val colCard = Color.parseColor("#202C33")     // surfaces
    private val colDivider = Color.parseColor("#222D34")  // hairline separators
    private val colText = Color.parseColor("#E9EDEF")     // primary text
    private val colDim = Color.parseColor("#8696A0")      // secondary text
    private val colGreen = Color.parseColor("#25D366")    // brand green (logo dot / FAB)
    private val colBtn = Color.parseColor("#00A884")      // primary action teal-green
    private val colLink = Color.parseColor("#53BDEB")     // links
    private val colDanger = Color.parseColor("#F15C5C")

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
        // WhatsApp's welcome/onboarding screen, which is what a real "this app cannot
        // run here" notice looks like: NO app bar, plain background, one headline,
        // small grey body copy, thin language row, and one short green pill button.
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colBg)
            isClickable = true          // swallow every touch: nothing underneath
            isFocusable = true
        }

        // status-bar strip: plain page background, never the launcher's
        root.addView(View(context).apply {
            setBackgroundColor(colBg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, statusBarHeight()
            )
        })

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(30), dp(56), dp(30), dp(24))
        }

        // small ⋮ in the corner, exactly like the real screen
        body.addView(android.widget.ImageView(context).apply {
            setImageResource(R.drawable.ic_more)
            alpha = 0.85f
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                gravity = Gravity.END
            }
        })

        // --- illustration: WhatsApp-green rounded square with a lock + warning dot
        body.addView(buildIllustration().apply {
            layoutParams = LinearLayout.LayoutParams(dp(132), dp(132)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(34)
            }
        })

        // --- headline: white, NOT bold, normal size (real screen is not a banner)
        body.addView(textView(
            "Welcome to WhatsApp",
            22f, colText, Typeface.DEFAULT
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(34), 0, dp(14))
        })

        // --- small grey body copy, tight leading, ~55% of the visual weight
        body.addView(textView(
            "Read our Privacy Policy. This phone is restricted by device safety " +
                "settings, so WhatsApp cannot run here. Tap \"Continue\" to check again.",
            13f, colDim, Typeface.DEFAULT
        ).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(2).toFloat(), 1.25f)
        })

        // --- language style row (thin, small, centred) for authenticity
        body.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(28), 0, dp(26))
            addView(textView("\uD83C\uDF10", 13f, colText, Typeface.DEFAULT))
            addView(textView("English", 14f, colText, Typeface.DEFAULT).apply {
                setPadding(dp(8), 0, dp(6), 0)
            })
            addView(textView("\u02C5", 12f, colDim, Typeface.DEFAULT))
        })

        // --- short, bright green pill button (WhatsApp's own proportions)
        body.addView(android.widget.Button(context).apply {
            text = "Continue"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Color.parseColor("#0B141A"))
            typeface = Typeface.DEFAULT_BOLD
            stateListAnimator = null
            background = GradientDrawable().apply {
                setColor(colBtn)
                cornerRadius = dp(24).toFloat()
            }
            setOnClickListener { close() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46)
            ).apply { leftMargin = dp(26); rightMargin = dp(26) }
        })

        scroll.addView(body)

        // secondary detail, kept small and quiet underneath the primary action
        val detail = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(30), 0, dp(30), dp(10))
        }
        detail.addView(textView(
            "Blocked on this phone · today ${todayTime()}",
            11f, colDim, Typeface.DEFAULT
        ).apply { gravity = Gravity.CENTER })

        countdownText = textView("", 11f, colDim, Typeface.DEFAULT).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(8))
        }
        detail.addView(countdownText)

        root.addView(scroll)
        root.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0f
            )
        })
        root.addView(detail)
        root.addView(View(context).apply {
            setBackgroundColor(colBg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                if (navigationBarHeight() > 0) navigationBarHeight() else dp(24)
            )
        })
        return root
    }

    /** Simple WhatsApp-flavoured mark: green rounded square, white lock, red dot. */
    private fun buildIllustration(): View {
        val square = android.widget.FrameLayout(context).apply {
            background = GradientDrawable().apply {
                setColor(colGreen)
                cornerRadius = dp(30).toFloat()
            }
        }
        square.addView(android.widget.ImageView(context).apply {
            setImageDrawable(android.graphics.drawable.GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
            })
            layoutParams = android.widget.FrameLayout.LayoutParams(dp(56), dp(56)).apply {
                gravity = Gravity.CENTER
            }
        })
        square.addView(android.widget.ImageView(context).apply {
            setImageResource(R.drawable.ic_lock)
            setColorFilter(Color.parseColor("#0B141A"))
            layoutParams = android.widget.FrameLayout.LayoutParams(dp(30), dp(30)).apply {
                gravity = Gravity.CENTER
            }
        })
        square.addView(android.widget.ImageView(context).apply {
            setImageResource(R.drawable.warn_triangle)
            layoutParams = android.widget.FrameLayout.LayoutParams(dp(34), dp(34)).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = dp(-6)
                rightMargin = dp(-6)
            }
        })
        return square
    }

    private fun todayTime(): String =
        java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(java.util.Date())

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
