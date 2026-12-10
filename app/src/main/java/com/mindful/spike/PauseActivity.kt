package com.mindful.spike

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewTreeObserver

/**
 * Pause style "activity": a real screen in its own task. Bringing it to the front makes
 * Android pause (and then stop) TikTok, so its video and sound stop the same way they
 * do when you switch apps. "Continue" just finishes us, which returns to TikTok.
 *
 * Starting an activity from the background is restricted since Android 10. Accessibility
 * services are exempt. The polling service is only allowed while it has a visible overlay
 * window, so it shows the overlay first as a bridge (see Pauser).
 */
class PauseActivity : Activity() {
    private var pkg = ""
    private var leftByButton = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val requestedAt = intent.getLongExtra(EXTRA_REQUESTED_AT, 0L)
        if (PauseState.isSuppressed() || SystemClock.uptimeMillis() - requestedAt > 3_000L) {
            // Either the user already tapped Close on the fast overlay, or the OEM delivered
            // this screen so late (we saw 9 s and 69 s on HyperOS) that it would pop up out of nowhere.
            SpikeLog.append(this, "pause_activity_dropped", value = "late_ms=${SystemClock.uptimeMillis() - requestedAt}")
            finish()
            return
        }
        pkg = intent.getStringExtra(EXTRA_PKG).orEmpty()
        val eventTime = intent.getLongExtra(EXTRA_EVENT_TIME, 0L)
        val wallClock = intent.getBooleanExtra(EXTRA_WALL_CLOCK, false)
        val source = intent.getStringExtra(EXTRA_SOURCE).orEmpty()
        val clock = { if (wallClock) System.currentTimeMillis() else SystemClock.uptimeMillis() }
        val createdAt = clock()

        val root = PauseUi.build(this, pkg, onClose = ::closeTargetApp, onSnooze = {
            leftByButton = true
            finish()
        })
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                val drawnAt = clock()
                SpikeLog.append(
                    this@PauseActivity, "pause_shown", pkg,
                    "style=activity;source=$source;total_ms=${drawnAt - eventTime};detect_ms=${createdAt - eventTime};draw_ms=${drawnAt - createdAt}",
                )
                // Safety net in case the OEM never reports the window as fully shown.
                root.postDelayed(::releaseOverlay, 600L)
                return true
            }
        })
        setContentView(root)
    }

    /**
     * Called when our window is fully on screen (its enter transition finished). Only then is it
     * safe to remove the fast overlay on top. Removing it earlier (onResume, or just after the first
     * draw) showed a short blank frame between the two identical pages, as Hamdi saw on HyperOS.
     */
    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        releaseOverlay()
    }

    private fun releaseOverlay() {
        onShown?.invoke()
        onShown = null
    }

    override fun onResume() {
        super.onResume()
        PauseState.activityVisible = true
        PauseState.activityLastResumedAt = SystemClock.uptimeMillis()
    }

    @Deprecated("Back = close the app, not 'go back into TikTok'.")
    override fun onBackPressed() {
        SpikeLog.append(this, "user_back", pkg)
        closeTargetApp()
    }

    override fun onStop() {
        super.onStop()
        PauseState.activityVisible = false
        // User left some other way (home gesture, recents): don't leave a stale pause behind.
        if (!isFinishing) {
            SpikeLog.append(this, "pause_hidden", value = "activity_stopped")
            finish()
        }
    }

    private fun closeTargetApp() {
        leftByButton = true
        PauseState.suppressBriefly()
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    override fun onDestroy() {
        if (leftByButton) SpikeLog.append(this, "pause_hidden", value = "activity_button")
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_PKG = "pkg"
        private const val EXTRA_EVENT_TIME = "event_time"
        private const val EXTRA_WALL_CLOCK = "wall_clock"
        private const val EXTRA_SOURCE = "source"
        private const val EXTRA_REQUESTED_AT = "requested_at"

        /** Called once the activity is on screen; the polling service uses it to drop its bridge overlay. */
        @Volatile var onShown: (() -> Unit)? = null

        fun intent(ctx: Context, pkg: String, eventTime: Long, wallClock: Boolean, source: String): Intent =
            Intent(ctx, PauseActivity::class.java)
                .putExtra(EXTRA_PKG, pkg)
                .putExtra(EXTRA_EVENT_TIME, eventTime)
                .putExtra(EXTRA_WALL_CLOCK, wallClock)
                .putExtra(EXTRA_SOURCE, source)
                .putExtra(EXTRA_REQUESTED_AT, SystemClock.uptimeMillis())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    }
}
