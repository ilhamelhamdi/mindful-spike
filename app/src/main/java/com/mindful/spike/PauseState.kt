package com.mindful.spike

import android.os.SystemClock

/**
 * In-memory state of the blocker process (":blocker"). PauseActivity runs in another process
 * (":pause"), so it reports to us with broadcasts (see Pauser.PauseEvents) instead of touching this directly.
 */
object PauseState {
    const val SNOOZE_MS = 60_000L

    /** True while PauseActivity is on screen. */
    @Volatile var activityVisible = false

    /** uptimeMillis of PauseActivity's last onResume, to detect starts Android silently blocked. */
    @Volatile var activityLastResumedAt = 0L

    /**
     * After "Close the app" Android still reports TikTok's windows for a moment while the
     * home animation runs. Without this grace period the pause flickers back on (seen on the Redmi).
     */
    @Volatile private var suppressUntil = 0L

    fun suppressBriefly() {
        suppressUntil = SystemClock.uptimeMillis() + 1_500L
    }

    fun isSuppressed() = SystemClock.uptimeMillis() < suppressUntil
}
