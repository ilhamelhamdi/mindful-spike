package com.mindful.spike

import android.app.Service
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Picks the pause style the user chose in settings and shows it. Both detectors use this,
 * so they differ only in *how they notice* TikTok opened.
 */
class Pauser(
    private val service: Service,
    windowType: Int,
    private val wallClock: Boolean,
    private val goHome: () -> Unit,
    onSnoozed: (pkg: String) -> Unit,
) {
    private val prefs = Prefs(service)
    private val handler = Handler(Looper.getMainLooper())
    private val overlay = PauseOverlay(
        service, windowType,
        clock = if (wallClock) System::currentTimeMillis else SystemClock::uptimeMillis,
        goHome = goHome, onSnoozed = onSnoozed,
    )

    val isShowing get() = overlay.isShowing || PauseState.activityVisible

    fun show(pkg: String, eventTime: Long, source: String) {
        if (isShowing || PauseState.isSuppressed()) return
        if (prefs.pauseStyle == Prefs.STYLE_OVERLAY) {
            overlay.show(pkg, eventTime, source)
            return
        }
        // Overlay first, then the activity behind it. Why both:
        //  - the overlay appears in ~100 ms, the activity took 1-3 s on the Redmi (it waits for TikTok's launch animation);
        //  - only the activity makes Android pause TikTok's video and sound;
        //  - the polling service may only start activities while it has a visible overlay window.
        overlay.show(pkg, eventTime, source, style = "bridge")
        PauseActivity.onShown = { overlay.hide("bridge_done") }
        val requestedAt = SystemClock.uptimeMillis()
        service.startActivity(PauseActivity.intent(service, pkg, eventTime, wallClock, source))
        // Android (and Xiaomi's "pop-up windows in background" switch) drop blocked activity
        // starts silently. If our screen hasn't arrived after 1 s, TikTok is still playing under
        // the overlay, so fall back to sending the user home, which pauses TikTok for sure.
        handler.postDelayed({
            if (PauseState.activityLastResumedAt < requestedAt) {
                SpikeLog.append(service, "pause_activity_not_shown", pkg, "fallback=home")
                PauseState.suppressBriefly()
                goHome()
                overlay.hide("fallback_home")
            }
        }, 1_000L)
    }

    /** Put the overlay on top of everything, e.g. over TikTok's floating LIVE player that sits above PauseActivity. */
    fun coverWithOverlay(pkg: String, eventTime: Long, source: String) {
        if (!overlay.isShowing) overlay.show(pkg, eventTime, source, style = "cover")
    }

    fun hide(reason: String) = overlay.hide(reason)
}
