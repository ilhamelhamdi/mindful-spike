package com.mindful.spike

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.util.Properties

/**
 * Tiny settings store shared by the screen and both detectors.
 *
 * Why not SharedPreferences? The blocker now runs in its own process (":blocker", see the
 * manifest) so that closing the app from Recents doesn't kill it. SharedPreferences caches
 * values per process and wouldn't see changes made by the settings screen. A small
 * properties file that is re-read when its timestamp changes works across processes.
 */
class Prefs(ctx: Context) {
    private val file = File(ctx.applicationContext.filesDir, "spike.properties")

    /** Package names to pause. TikTok ships under several names depending on region. */
    var targets: Set<String>
        get() {
            val defaults = "com.zhiliaoapp.musically,com.ss.android.ugc.trill," +
                "com.zhiliaoapp.musically.go,com.instagram.android,com.google.android.youtube"
            return get("targets", defaults).split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        }
        set(value) = put("targets", value.joinToString(","))

    /** Which detector is active: MODE_OFF, MODE_A11Y or MODE_POLL. Only one at a time, so measurements don't mix. */
    var mode: String
        get() = get("mode", MODE_OFF)
        set(value) = put("mode", value)

    var pollIntervalMs: Long
        get() = get("poll_ms", "1000").toLong()
        set(value) = put("poll_ms", value.coerceIn(100L, 10_000L).toString())

    /** How the pause is shown: STYLE_ACTIVITY (TikTok gets paused) or STYLE_OVERLAY (window on top, TikTok keeps running). */
    var pauseStyle: String
        get() = get("pause_style", STYLE_ACTIVITY)
        set(value) = put("pause_style", value)

    /** "Continue for 1 minute" sets this; compared against elapsedRealtime so clock changes can't extend it. */
    var snoozeUntil: Long
        get() = get("snooze_until", "0").toLong()
        set(value) = put("snooze_until", value.toString())

    fun isSnoozed() = SystemClock.elapsedRealtime() < snoozeUntil

    private fun get(key: String, default: String): String = load().getProperty(key, default)

    private fun put(key: String, value: String) {
        synchronized(Prefs) {
            val props = load().clone() as Properties
            props.setProperty(key, value)
            // Write to a temp file then rename, so the other process never reads a half-written file.
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.outputStream().use { props.store(it, null) }
            tmp.renameTo(file)
            cached = props
            cachedModified = file.lastModified()
        }
    }

    private fun load(): Properties = synchronized(Prefs) {
        val modified = file.lastModified()
        if (modified != cachedModified || cached == null) {
            cached = Properties().apply { if (file.exists()) file.inputStream().use { load(it) } }
            cachedModified = modified
        }
        cached!!
    }

    companion object {
        const val MODE_OFF = "off"
        const val MODE_A11Y = "a11y"
        const val MODE_POLL = "poll"
        const val STYLE_ACTIVITY = "activity"
        const val STYLE_OVERLAY = "overlay"

        // Per-process cache, refreshed when the file's timestamp changes.
        private var cached: Properties? = null
        private var cachedModified = -1L
    }
}
