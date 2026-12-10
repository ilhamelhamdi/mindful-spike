package com.mindful.spike

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager

/**
 * Approach A. The system calls us the moment a window comes to the front, so
 * there is no polling at all: we sleep until Android wakes us.
 */
class BlockerAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private lateinit var pauser: Pauser
    /** Packages that come to the front but should neither trigger nor dismiss the pause (keyboard, status bar, us). */
    private var ignored: Set<String> = emptySet()
    /** Last app seen in front, so we can pause it again when a snooze runs out while the user is still inside. */
    private var currentFg: String? = null

    private val heartbeat = object : Runnable {
        override fun run() {
            SpikeLog.append(this@BlockerAccessibilityService, "heartbeat_a11y", value = "battery=${SpikeLog.batteryPercent(this@BlockerAccessibilityService)}")
            handler.postDelayed(this, 5 * 60_000L)
        }
    }

    override fun onServiceConnected() {
        prefs = Prefs(this)
        // AccessibilityEvent.eventTime uses the uptimeMillis clock, so the pause screen measures with it too.
        pauser = Pauser(
            this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, wallClock = false,
            goHome = {
                currentFg = null
                performGlobalAction(GLOBAL_ACTION_HOME)
            },
            onSnoozed = { scheduleSnoozeRecheck() },
        )
        val imes = getSystemService(InputMethodManager::class.java).enabledInputMethodList.map { it.packageName }
        ignored = setOf(packageName, "com.android.systemui") + imes
        SpikeLog.append(this, "a11y_connected", value = "mode=${prefs.mode}")
        goForeground()
        Health.clearWarning(this)
        handler.post(heartbeat)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (prefs.mode != Prefs.MODE_A11Y) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val pkg = event.packageName?.toString() ?: return
                onForeground(pkg, event.eventTime)
            }
            // Fires for split screen, floating/freeform windows, picture-in-picture.
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> checkAllVisibleWindows(event.eventTime)
        }
    }

    private fun onForeground(pkg: String, eventTime: Long) {
        if (pkg in ignored) return
        currentFg = pkg
        if (pkg in prefs.targets) {
            // While snoozed, remember to come back: TikTok sends no new event when the minute simply runs out.
            if (prefs.isSnoozed()) scheduleSnoozeRecheck() else pauser.show(pkg, eventTime, "a11y_state")
        } else if (pauser.isShowing) {
            pauser.hide("left_to:$pkg")
        }
    }

    /** Target app windows currently on screen, including split-screen halves, floating windows and picture-in-picture. */
    private fun visibleTargetWindows(): List<Pair<String, AccessibilityWindowInfo>> {
        val targets = prefs.targets
        return windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .mapNotNull { w -> w.root?.packageName?.toString()?.takeIf { it in targets }?.let { it to w } }
    }

    /**
     * Bypass check: a target app in a split-screen half or a floating window never becomes "the"
     * front window. Also catches TikTok LIVE's floating mini player, which keeps playing on top of
     * our pause screen (seen on the Redmi): we cover it with the overlay.
     */
    private fun checkAllVisibleWindows(eventTime: Long) {
        if (prefs.isSnoozed() || PauseState.isSuppressed()) return
        val hits = visibleTargetWindows()
        if (hits.isEmpty()) return
        val pip = hits.firstOrNull { it.second.isInPictureInPictureMode }
        when {
            pip != null && PauseState.activityVisible -> pauser.coverWithOverlay(pip.first, eventTime, "a11y_pip")
            else -> pauser.show(hits.first().first, eventTime, if (pip != null) "a11y_pip" else "a11y_windows")
        }
    }

    private val snoozeRecheck = Runnable {
        if (prefs.isSnoozed()) return@Runnable
        val visible = visibleTargetWindows().firstOrNull()?.first
        val pkg = visible ?: currentFg?.takeIf { it in prefs.targets } ?: return@Runnable
        pauser.show(pkg, SystemClock.uptimeMillis(), "a11y_snooze_expired")
    }

    private fun scheduleSnoozeRecheck() {
        handler.removeCallbacks(snoozeRecheck)
        val remaining = (prefs.snoozeUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        handler.postDelayed(snoozeRecheck, remaining + 100L)
    }

    /**
     * Experiment (pattern from the open-source Curbox blocker): also be a foreground service,
     * with a permanent notification. That raises our process priority, which may make HyperOS
     * spare us when the user swipes our card in Recents.
     */
    private fun goForeground() {
        val channelId = "spike"
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm.createNotificationChannel(android.app.NotificationChannel(channelId, "Blocker running", android.app.NotificationManager.IMPORTANCE_LOW))
        val notification = android.app.Notification.Builder(this, channelId)
            .setContentTitle("Mindful Spike is protecting your focus")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setOngoing(true)
            .build()
        try {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                startForeground(3, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(3, notification)
            }
            SpikeLog.append(this, "a11y_foreground", value = "ok")
        } catch (e: Exception) {
            SpikeLog.append(this, "a11y_foreground", value = "failed:" + e.javaClass.simpleName)
        }
    }

    override fun onInterrupt() {
        SpikeLog.append(this, "a11y_interrupt")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        SpikeLog.append(this, "a11y_unbind")
        if (prefs.mode == Prefs.MODE_A11Y) Health.warn(this, "Accessibility was switched off")
        handler.removeCallbacks(heartbeat)
        if (::pauser.isInitialized) pauser.release()
        return super.onUnbind(intent)
    }
}
