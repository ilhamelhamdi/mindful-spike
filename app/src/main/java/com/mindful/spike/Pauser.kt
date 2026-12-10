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
    goHome: () -> Unit,
    onSnoozed: (pkg: String) -> Unit,
    /** The polling service may only start activities while it has a visible overlay. */
    private val needsOverlayBridge: Boolean,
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
        if (needsOverlayBridge) {
            overlay.show(pkg, eventTime, source, style = "bridge")
            PauseActivity.onShown = { overlay.hide("bridge_done") }
        }
        val requestedAt = SystemClock.uptimeMillis()
        service.startActivity(PauseActivity.intent(service, pkg, eventTime, wallClock, source))
        // Android drops blocked background activity starts silently, so check for ourselves.
        handler.postDelayed({
            if (PauseState.activityLastResumedAt < requestedAt) {
                SpikeLog.append(service, "pause_activity_not_shown", pkg, "after_ms=2000")
            }
        }, 2_000L)
    }

    fun hide(reason: String) = overlay.hide(reason)
}
