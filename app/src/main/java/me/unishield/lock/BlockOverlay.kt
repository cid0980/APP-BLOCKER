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
        // Outer wrapper paints EVERY pixel (status bar and nav bar strips included)
        // with WhatsApp's surfaces. Without this the launcher wallpaper shows through
        // the transparent navigation bar, which instantly looks fake.
        val frame = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colBg)
            isClickable = true          // swallow every touch: nothing underneath
            isFocusable = true
        }

        // --- status bar strip, painted WhatsApp app-bar colour (icons stay light)
        root.addView(View(context).apply {
            setBackgroundColor(colTop)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, statusBarHeight()
            )
        })

        // --- WhatsApp top app bar (dark #202C33, #25D366 logo dot)
        root.addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(colTop)
                setPadding(dp(16), dp(12), dp(8), dp(12))
                addView(android.widget.ImageView(context).apply {
                    setImageDrawable(GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(colGreen)
                    })
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                        rightMargin = dp(12)
                    }
                })
                addView(textView("WhatsApp", 18f, colText, Typeface.DEFAULT_BOLD).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                    )
                })

                addView(icon(R.drawable.ic_camera))
                addView(icon(R.drawable.ic_search))
                addView(icon(R.drawable.ic_more))
            }
        )

        val scroll = ScrollView(context, null, android.R.attr.scrollbarStyle).apply {
            isFillViewport = true
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
            isVerticalScrollBarEnabled = false
        }

        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(24), dp(24), dp(28))
        }

        body.addView(android.widget.ImageView(context).apply {
            setImageResource(R.drawable.warn_triangle)
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(84))
        })

        body.addView(textView(
            "WhatsApp is not available\non this phone",
            23f, colText, Typeface.DEFAULT_BOLD
        ).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(2).toFloat(), 1.1f)
            setPadding(0, dp(18), 0, dp(12))
        })

        body.addView(textView(
            "To keep your chats safe, WhatsApp has stopped working on this phone. " +
                "Some apps can misuse phone permissions, so WhatsApp, WhatsApp Business and " +
                "linked devices are unavailable here.",
            15f, colDim, Typeface.DEFAULT
        ).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(4).toFloat(), 1.4f)
        })

        // --- info card, WhatsApp list style
        body.addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(colCard)
                    cornerRadius = dp(12).toFloat()
                }
                setPadding(dp(18), dp(0), dp(18), dp(0))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(26) }
            }.also { card ->
                card.addView(infoRow("Services", "WhatsApp · Business"))
                card.addView(divider())
                card.addView(infoRow("Status", "Blocked on this phone", colDanger))
                card.addView(divider())
                card.addView(infoRow("Date", todayLabel()))
            }
        )

        // --- what the user would "have to do": the reinstall trap, WhatsApp style
        body.addView(textView(
            "To use WhatsApp again you must complete these steps",
            14f, colText, Typeface.DEFAULT_BOLD
        ).apply {
            setPadding(0, dp(22), 0, dp(2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        })

        body.addView(stepRow(1, "Turn off permissions used by other apps"))
        body.addView(stepRow(2, "Uninstall apps installed from outside the app store"))
        body.addView(stepRow(3, "Restart the phone"))
        body.addView(stepRow(4, "Reinstall WhatsApp from the app store"))

        body.addView(textView(
            "Chats stay end-to-end encrypted. This restriction does not delete anything.",
            13f, colDim, Typeface.DEFAULT
        ).apply {
            setPadding(0, dp(18), 0, dp(0))
            setLineSpacing(dp(3).toFloat(), 1.35f)
        })

        scroll.addView(body)

        // FAB floats over the content, exactly like WhatsApp's new-chat button
        val contentHolder = android.widget.FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        contentHolder.addView(scroll)
        contentHolder.addView(android.widget.ImageView(context).apply {
            setImageResource(R.drawable.ic_fab_chat)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(colGreen)
            }
            setPadding(dp(13), dp(13), dp(13), dp(13))
            layoutParams = android.widget.FrameLayout.LayoutParams(dp(52), dp(52)).apply {
                gravity = Gravity.END or Gravity.BOTTOM
                rightMargin = dp(14)
                bottomMargin = dp(12)
            }
        })
        root.addView(contentHolder)

        // --- pinned footer: primary action always visible (like a real app)
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colBg)
            setPadding(dp(24), dp(4), dp(24), dp(14))
        }
        footer.addView(android.widget.Button(context).apply {
            text = "Close WhatsApp"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Color.parseColor("#111B21"))
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                setColor(colBtn)
                cornerRadius = dp(24).toFloat()
            }
            setOnClickListener { close() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50)
            )
        })
        countdownText = textView("", 12f, colDim, Typeface.DEFAULT).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        footer.addView(countdownText)
        root.addView(footer)


        // --- navigation-bar strip: painted WhatsApp background, NOT transparent
        root.addView(View(context).apply {
            setBackgroundColor(colBg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                if (navigationBarHeight() > 0) navigationBarHeight() else dp(28)
            )
        })

        frame.addView(root)
        return frame
    }

    private fun stepRow(n: Int, text: String): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(7), 0, 0)
            addView(textView("$n.", 15f, colText, Typeface.DEFAULT_BOLD).apply {
                layoutParams = LinearLayout.LayoutParams(dp(24), LinearLayout.LayoutParams.WRAP_CONTENT)
            })
            addView(textView(text, 15f, colText, Typeface.DEFAULT).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                )
                setLineSpacing(dp(2).toFloat(), 1.3f)
            })
        }

    private fun icon(res: Int, size: Int = 22, marginEnd: Int = 0): android.widget.ImageView =
        android.widget.ImageView(context).apply {
            setImageResource(res)
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply {
                rightMargin = dp(marginEnd)
                leftMargin = dp(16)
            }
        }

    private fun divider(): View = View(context).apply {
        setBackgroundColor(colDivider)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(1)
        ).apply { topMargin = dp(2); bottomMargin = dp(2) }
    }

    private fun infoRow(value: String, right: String, rightColor: Int = colText): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, dp(12))
            addView(textView(value, 14f, colDim, Typeface.DEFAULT).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(textView(right, 14f, rightColor, Typeface.DEFAULT_BOLD).apply {
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f
                )
            })
        }

    private fun todayLabel(): String =
        java.text.SimpleDateFormat("d MMM yyyy · h:mm a", java.util.Locale.getDefault())
            .format(java.util.Date())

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
