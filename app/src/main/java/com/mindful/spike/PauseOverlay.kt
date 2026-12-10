package com.mindful.spike

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The pause screen, drawn as a full-screen window on top of the blocked app.
 *
 * Why a window and not an Activity? Since Android 10, apps can't freely start
 * activities from the background. An overlay window avoids that rule:
 *  - the AccessibilityService uses TYPE_ACCESSIBILITY_OVERLAY (no extra permission),
 *  - the polling service uses TYPE_APPLICATION_OVERLAY ("Display over other apps").
 *
 * @param clock the same clock the detection event's timestamp uses, so latency = clock() - eventTime.
 */
class PauseOverlay(
    private val ctx: Context,
    private val windowType: Int,
    private val clock: () -> Long,
    private val goHome: () -> Unit,
    private val onSnoozed: (pkg: String) -> Unit = {},
) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var view: View? = null

    val isShowing get() = view != null

    fun show(pkg: String, eventTime: Long, source: String) {
        if (view != null) return
        val detectedAt = clock()
        val root = buildView(pkg)
        // First pre-draw ≈ the frame the user sees. That moment minus the OS event time is our latency.
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                val drawnAt = clock()
                SpikeLog.append(
                    ctx, "pause_shown", pkg,
                    "source=$source;total_ms=${drawnAt - eventTime};detect_ms=${detectedAt - eventTime};draw_ms=${drawnAt - detectedAt}",
                )
                return true
            }
        })
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE,
        )
        try {
            wm.addView(root, lp)
            view = root
        } catch (e: Exception) {
            // Typically: overlay permission missing, or the OEM blocked it. Worth knowing during the test.
            SpikeLog.append(ctx, "pause_failed", pkg, e.javaClass.simpleName + ":" + e.message?.replace(",", ";"))
        }
    }

    fun hide(reason: String) {
        val v = view ?: return
        view = null
        runCatching { wm.removeView(v) }
        SpikeLog.append(ctx, "pause_hidden", value = reason)
    }

    private fun buildView(pkg: String): View {
        val title = TextView(ctx).apply {
            text = "Pause sebentar."
            textSize = 30f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(ctx).apply {
            text = "You opened $pkg.\nTake one breath. Still want to go in?"
            textSize = 16f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 48)
        }
        val close = Button(ctx).apply {
            text = "Close the app"
            setOnClickListener {
                SpikeLog.append(ctx, "user_closed", pkg)
                goHome()
                hide("user_closed")
            }
        }
        val proceed = Button(ctx).apply {
            text = "Continue for 1 minute"
            setOnClickListener {
                SpikeLog.append(ctx, "user_snoozed", pkg)
                Prefs(ctx).snoozeUntil = SystemClock.elapsedRealtime() + SNOOZE_MS
                hide("user_snoozed")
                onSnoozed(pkg)
            }
        }
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(64, 64, 64, 64)
            addView(title)
            addView(subtitle)
            addView(close)
            addView(proceed)
        }
        // Back button on the overlay counts as "close the app" instead of dismissing the pause.
        return object : FrameLayout(ctx) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    SpikeLog.append(ctx, "user_back", pkg)
                    goHome()
                    hide("user_back")
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setBackgroundColor(Color.rgb(18, 24, 38))
            addView(column, FrameLayout.LayoutParams(-1, -1))
            isFocusableInTouchMode = true
        }
    }

    companion object {
        /** Shared with the detectors, which re-check when the snooze runs out. */
        const val SNOOZE_MS = 60_000L
    }
}
