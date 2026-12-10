package com.mindful.spike

import android.content.Context
import android.os.SystemClock

/** Tiny settings store shared by the screen and both detectors. */
class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("spike", Context.MODE_PRIVATE)

    /** Package names to pause. TikTok ships under several names depending on region. */
    var targets: Set<String>
        get() {
            val defaults = "com.zhiliaoapp.musically,com.ss.android.ugc.trill," +
                "com.zhiliaoapp.musically.go,com.instagram.android,com.google.android.youtube"
            return sp.getString("targets", defaults)!!
                .split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        }
        set(value) = sp.edit().putString("targets", value.joinToString(",")).apply()

    /** Which detector is active: MODE_OFF, MODE_A11Y or MODE_POLL. Only one at a time, so measurements don't mix. */
    var mode: String
        get() = sp.getString("mode", MODE_OFF)!!
        set(value) = sp.edit().putString("mode", value).apply()

    var pollIntervalMs: Long
        get() = sp.getLong("poll_ms", 1000L)
        set(value) = sp.edit().putLong("poll_ms", value.coerceIn(100L, 10_000L)).apply()

    /** How the pause is shown: STYLE_ACTIVITY (TikTok gets paused) or STYLE_OVERLAY (window on top, TikTok keeps running). */
    var pauseStyle: String
        get() = sp.getString("pause_style", STYLE_ACTIVITY)!!
        set(value) = sp.edit().putString("pause_style", value).apply()

    /** "Continue for 1 minute" sets this; compared against elapsedRealtime so clock changes can't extend it. */
    var snoozeUntil: Long
        get() = sp.getLong("snooze_until", 0L)
        set(value) = sp.edit().putLong("snooze_until", value).apply()

    fun isSnoozed() = SystemClock.elapsedRealtime() < snoozeUntil

    companion object {
        const val MODE_OFF = "off"
        const val MODE_A11Y = "a11y"
        const val MODE_POLL = "poll"
        const val STYLE_ACTIVITY = "activity"
        const val STYLE_OVERLAY = "overlay"
    }
}
