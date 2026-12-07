package me.unishield.lock

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Full-activity preview of the block screen, used by the app's "Preview" button
 * and by the automated tests. The real blocking path draws BlockOverlay straight
 * on top of WhatsApp (no Activity launch — Android blocks those from background).
 */
class BanPageActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.setBackgroundDrawableResource(android.R.color.black)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.parseColor("#202C33")
        window.navigationBarColor = Color.parseColor("#111B21")
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            window.navigationBarDividerColor = Color.parseColor("#111B21")
        }

        // The overlay component builds its own view tree — reuse it verbatim so the
        // preview is pixel-identical to what appears over WhatsApp.
        val overlay = BlockOverlay(this)
        overlay.onClose = {
            handler.postDelayed({ finish() }, 120)
        }
        val content = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#111B21"))
            addView(overlay.buildStandaloneView())
        }
        setContentView(content)
        overlay.styleSystemBars(content)
        overlay.startTimerForPreview()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
