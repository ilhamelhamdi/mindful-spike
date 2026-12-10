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
            onSnoozed = { handler.postDelayed(::recheckAfterSnooze, PauseState.SNOOZE_MS + 100) },
            needsOverlayBridge = false, // accessibility services may start activities from the background
        )
        val imes = getSystemService(InputMethodManager::class.java).enabledInputMethodList.map { it.packageName }
        ignored = setOf(packageName, "com.android.systemui") + imes
        SpikeLog.append(this, "a11y_connected", value = "mode=${prefs.mode}")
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
            if (!prefs.isSnoozed()) pauser.show(pkg, eventTime, "a11y_state")
        } else if (pauser.isShowing) {
            pauser.hide("left_to:$pkg")
        }
    }

    /** Bypass check: a target app visible in a split-screen half or a floating window never becomes "the" front window. */
    private fun checkAllVisibleWindows(eventTime: Long) {
        if (pauser.isShowing || prefs.isSnoozed() || PauseState.isSuppressed()) return
        val targets = prefs.targets
        val visible = windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .mapNotNull { it.root?.packageName?.toString() }
        val hit = visible.firstOrNull { it in targets } ?: return
        pauser.show(hit, eventTime, "a11y_windows")
    }

    private fun recheckAfterSnooze() {
        val pkg = currentFg ?: return
        if (pkg in prefs.targets && !prefs.isSnoozed()) pauser.show(pkg, SystemClock.uptimeMillis(), "a11y_snooze_expired")
    }

    override fun onInterrupt() {
        SpikeLog.append(this, "a11y_interrupt")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        SpikeLog.append(this, "a11y_unbind")
        handler.removeCallbacks(heartbeat)
        if (::pauser.isInitialized) pauser.hide("service_unbind")
        return super.onUnbind(intent)
    }
}
