package com.mindful.spike

import android.content.Context
import android.os.BatteryManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Append-only CSV log that the whole test plan is built on.
 * Columns: wall_time, elapsed_ms_since_boot, pid, event, package, value
 *
 * Why pid? If the pid changes between two lines, Android killed our process and
 * restarted it. That is the main "did we survive?" signal.
 */
object SpikeLog {
    private const val FILE_NAME = "spike-log.csv"

    fun append(ctx: Context, event: String, pkg: String = "", value: String = "") {
        val time = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(Date())
        val line = listOf(time, SystemClock.elapsedRealtime(), Process.myPid(), event, pkg, value)
            .joinToString(",")
        synchronized(this) { file(ctx).appendText(line + "\n") }
        Log.i("MindfulSpike", line)
    }

    fun read(ctx: Context): String = synchronized(this) {
        file(ctx).takeIf { it.exists() }?.readText().orEmpty()
    }

    fun clear(ctx: Context) = synchronized(this) { file(ctx).delete() }

    fun batteryPercent(ctx: Context): Int =
        ctx.getSystemService(BatteryManager::class.java)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

    private fun file(ctx: Context) = File(ctx.filesDir, FILE_NAME)
}
