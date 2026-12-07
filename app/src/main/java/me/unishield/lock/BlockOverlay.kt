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

    // WhatsApp dark palette
    private val colBg = Color.parseColor("#0B141A")
    private val colTop = Color.parseColor("#1F2C33")
    private val colCard = Color.parseColor("#111B21")
    private val colDivider = Color.parseColor("#2A3942")
    private val colText = Color.parseColor("#E9EDEF")
    private val colDim = Color.parseColor("#A3B1BA")
    private val colGreen = Color.parseColor("#00A884")
    private val colGreenBtn = Color.parseColor("#005C4B")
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
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            android.graphics.PixelFormat.OPAQUE
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        try {
            manager.addView(view, params)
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
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colBg)
            isClickable = true          // swallow every touch: nothing underneath
            isFocusable = true
            // Overlay windows span the full screen including the status bar, so pad
            // by the inset height — otherwise the app bar collides with the clock.
            setPadding(0, statusBarHeight(), 0, navigationBarHeight())
        }

        // --- WhatsApp top bar (green bar, search / overflow as in the real app)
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
                addView(android.widget.ImageView(context).apply {
                    setImageResource(R.drawable.warn_triangle)
                    layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                        rightMargin = dp(6)
                    }
                })
                addView(glyph("⌕", 20f))
                addView(glyph("⋮", 20f))
            }
        )

        val scroll = ScrollView(context, null, android.R.attr.scrollbarStyle).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(46), dp(28), dp(32))
        }

        body.addView(android.widget.ImageView(context).apply {
            setImageResource(R.drawable.warn_triangle)
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(96))
        })

        body.addView(textView(
            "WhatsApp blocked this phone\nfor safety",
            25f, colText, Typeface.DEFAULT_BOLD
        ).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(2).toFloat(), 1.15f)
            setPadding(0, dp(26), 0, dp(14))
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
                setPadding(dp(18), dp(4), dp(18), dp(4))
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
            setPadding(0, dp(28), 0, dp(4))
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
            setPadding(0, dp(22), 0, dp(0))
            setLineSpacing(dp(3).toFloat(), 1.35f)
        })

        // --- green pill button + countdown
        body.addView(android.widget.Button(context).apply {
            text = "Close WhatsApp"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                setColor(colGreenBtn)
                cornerRadius = dp(24).toFloat()
            }
            setOnClickListener { close() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50)
            ).apply { topMargin = dp(28) }
        })

        countdownText = textView("", 12f, colDim, Typeface.DEFAULT).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        body.addView(countdownText)

        body.addView(textView("Learn more", 13f, Color.parseColor("#53BDEB"), Typeface.DEFAULT).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, 0)
        })

        scroll.addView(body)
        root.addView(scroll)
        return root
    }

    private fun stepRow(n: Int, text: String): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(9), 0, 0)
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

    private fun glyph(s: String, sp: Float): TextView =
        textView(s, sp, colText, Typeface.DEFAULT).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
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
            setPadding(0, dp(14), 0, dp(14))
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
