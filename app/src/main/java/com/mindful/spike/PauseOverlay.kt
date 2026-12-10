package com.mindful.spike

import android.content.Context
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Pause style "overlay": a full-screen window drawn on top of the blocked app.
 *
 * Finding from the first Redmi test: the app underneath is NOT paused by this, so
 * TikTok's video and sound keep going behind the window. As a mitigation we grab
 * audio focus, which well-behaved players answer by pausing. Compare with the
 * "activity" style, which makes Android pause TikTok properly.
 *
 * Window types: the AccessibilityService uses TYPE_ACCESSIBILITY_OVERLAY (no extra
 * permission); the polling service uses TYPE_APPLICATION_OVERLAY ("Display over other apps").
 */
class PauseOverlay(
    private val ctx: Context,
    private val windowType: Int,
    private val clock: () -> Long,
    private val goHome: () -> Unit,
    private val onSnoozed: (pkg: String) -> Unit,
) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
        .setOnAudioFocusChangeListener { }
        .build()
    private var view: View? = null

    val isShowing get() = view != null

    /** @param style label written to the log, so overlay-only and overlay-bridge runs can be told apart. */
    fun show(pkg: String, eventTime: Long, source: String, style: String = "overlay") {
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
                    "style=$style;source=$source;total_ms=${drawnAt - eventTime};detect_ms=${detectedAt - eventTime};draw_ms=${drawnAt - detectedAt}",
                )
                return true
            }
        })
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE,
        ).apply {
            // Cover the status bar area too, like PauseActivity does (apps targeting Android 15+
            // are edge-to-edge). Same full height = the centred text sits at the same spot in both.
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                setFitInsetsTypes(0)
            }
        }
        try {
            wm.addView(root, lp)
            view = root
            val focus = audio.requestAudioFocus(focusRequest)
            SpikeLog.append(ctx, "audio_focus", pkg, "granted=${focus == AudioManager.AUDIOFOCUS_REQUEST_GRANTED}")
        } catch (e: Exception) {
            // Typically: overlay permission missing, or the OEM blocked it. Worth knowing during the test.
            SpikeLog.append(ctx, "pause_failed", pkg, e.javaClass.simpleName + ":" + e.message?.replace(",", ";"))
        }
    }

    fun hide(reason: String) {
        val v = view ?: return
        view = null
        runCatching { wm.removeView(v) }
        audio.abandonAudioFocusRequest(focusRequest)
        SpikeLog.append(ctx, "pause_hidden", value = reason)
    }

    private fun buildView(pkg: String): View {
        val close = {
            PauseState.suppressBriefly()
            goHome()
            hide("user_closed")
        }
        val content = PauseUi.build(ctx, pkg, onClose = close, onSnooze = {
            hide("user_snoozed")
            onSnoozed(pkg)
        })
        // Back button on the overlay counts as "close the app" instead of dismissing the pause.
        return object : FrameLayout(ctx) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    SpikeLog.append(ctx, "user_back", pkg)
                    close()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            addView(content, FrameLayout.LayoutParams(-1, -1))
            isFocusableInTouchMode = true
        }
    }
}
