package com.mindful.spike

import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.app.Notification
import android.os.Build
import android.os.Process
import android.provider.Settings

/**
 * Self-check (Hamdi's hardening idea). Android never lets an app switch its own
 * accessibility service back on, so the best we can do is notice fast and nudge:
 *  - instantly, when the accessibility service is unbound (switched off),
 *  - every 15 min via JobScheduler, which survives our process being killed.
 */
object Health {
    private const val NOTIFICATION_ID = 2

    fun isA11yEnabled(ctx: Context): Boolean {
        val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val me = ComponentName(ctx, BlockerAccessibilityService::class.java).flattenToString()
        return enabled.split(":").any { it.equals(me, ignoreCase = true) }
    }

    fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** What's broken for the selected mode, in words a user understands. Empty = protected. */
    fun problems(ctx: Context): List<String> = when (Prefs(ctx).mode) {
        Prefs.MODE_A11Y -> listOfNotNull("Accessibility is off".takeUnless { isA11yEnabled(ctx) })
        Prefs.MODE_POLL -> listOfNotNull(
            "Usage access is off".takeUnless { hasUsageAccess(ctx) },
            "Display over other apps is off".takeUnless { Settings.canDrawOverlays(ctx) },
        )
        else -> emptyList()
    }

    fun check(ctx: Context, trigger: String) {
        val problems = problems(ctx)
        SpikeLog.append(ctx, "health", value = "trigger=$trigger;ok=${problems.isEmpty()};${problems.joinToString("|")}")
        if (problems.isEmpty()) clearWarning(ctx) else warn(ctx, problems.joinToString(", "))
        // Polling mode: also restart the service if it was killed without being restarted.
        if (Prefs(ctx).mode == Prefs.MODE_POLL && problems.isEmpty()) PollingService.start(ctx)
    }

    fun warn(ctx: Context, why: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("health", "Protection status", NotificationManager.IMPORTANCE_HIGH))
        val fix = if (Prefs(ctx).mode == Prefs.MODE_A11Y) Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS) else Intent(ctx, MainActivity::class.java)
        val tap = PendingIntent.getActivity(ctx, 0, fix.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, "health")
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("Mindful protection is off")
            .setContentText("$why. Tap to turn it back on.")
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID, n) }
        SpikeLog.append(ctx, "health_warning_posted", value = why)
    }

    fun clearWarning(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)

    fun schedulePeriodic(ctx: Context) {
        val js = ctx.getSystemService(JobScheduler::class.java)
        val jobId = 42
        if (js.getPendingJob(jobId) != null) return
        js.schedule(
            JobInfo.Builder(jobId, ComponentName(ctx, HealthCheckJob::class.java))
                .setPeriodic(15 * 60_000L) // Android's minimum period
                .setPersisted(true) // survives reboot
                .build(),
        )
    }
}

class HealthCheckJob : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        Health.check(this, "job")
        return false
    }

    override fun onStopJob(params: JobParameters?) = false
}
