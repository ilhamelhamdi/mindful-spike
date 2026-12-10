package com.mindful.spike

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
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

    /** Messages from PauseActivity, which lives in the ":pause" process. */
    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getStringExtra(PauseEvents.EXTRA_WHAT)) {
                PauseEvents.RESUMED -> {
                    PauseState.activityVisible = true
                    PauseState.activityLastResumedAt = SystemClock.uptimeMillis()
                }
                PauseEvents.FULLY_SHOWN -> overlay.hide("bridge_done")
                PauseEvents.STOPPED -> PauseState.activityVisible = false
                PauseEvents.CLOSED -> PauseState.suppressBriefly()
            }
        }
    }

    init {
        val filter = IntentFilter(PauseEvents.ACTION)
        if (Build.VERSION.SDK_INT >= 33) {
            service.registerReceiver(events, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            service.registerReceiver(events, filter)
        }
    }

    val isShowing get() = overlay.isShowing || PauseState.activityVisible

    private var lastRequestAt = 0L

    /**
     * Called when the detector sees a target app in front. That alone proves our pause screen is
     * NOT in front any more, so we don't trust PauseState.activityVisible here: its "stopped"
     * broadcast can arrive after TikTok's event, or never if the ":pause" process was swiped away.
     * Trusting it let TikTok run unblocked after "swipe the pause screen away, resume TikTok".
     */
    fun show(pkg: String, eventTime: Long, source: String) {
        if (overlay.isShowing || PauseState.isSuppressed()) return
        val now = SystemClock.uptimeMillis()
        if (now - lastRequestAt < 1_000L) return // debounce: one target open fires several events
        lastRequestAt = now
        PauseState.activityVisible = false
        if (prefs.pauseStyle == Prefs.STYLE_OVERLAY) {
            overlay.show(pkg, eventTime, source)
            return
        }
        // Overlay first, then the activity behind it. Why both:
        //  - the overlay appears in ~100 ms, the activity took 1-3 s on the Redmi (it waits for TikTok's launch animation);
        //  - only the activity makes Android pause TikTok's video and sound;
        //  - the polling service may only start activities while it has a visible overlay window.
        overlay.show(pkg, eventTime, source, style = "bridge")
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

    fun release() {
        runCatching { service.unregisterReceiver(events) }
        overlay.hide("pauser_release")
    }

    /** Broadcast protocol between PauseActivity (":pause" process) and the blocker (":blocker"). */
    object PauseEvents {
        const val ACTION = "com.mindful.spike.PAUSE_EVENT"
        const val EXTRA_WHAT = "what"
        const val RESUMED = "resumed"
        const val FULLY_SHOWN = "fully_shown"
        const val STOPPED = "stopped"
        const val CLOSED = "closed"

        fun send(ctx: Context, what: String) =
            ctx.sendBroadcast(Intent(ACTION).setPackage(ctx.packageName).putExtra(EXTRA_WHAT, what))
    }
}
