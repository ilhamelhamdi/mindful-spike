package com.mindful.spike

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.WindowManager

/**
 * Approach B. A foreground service (with a permanent notification) asks
 * UsageStatsManager "what came to the front since last time?" every N ms
 * while the screen is on. Latency is at most one poll interval plus however
 * late Android writes the usage event.
 */
class PollingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private lateinit var usm: UsageStatsManager
    private lateinit var pauser: Pauser
    private var lastHandledEventTs = 0L
    private var polling = false
    /** Last app seen in front, so we can pause it again when a snooze runs out while the user is still inside. */
    private var currentFg: String? = null

    private val poll = object : Runnable {
        override fun run() {
            checkUsageEvents()
            handler.postDelayed(this, prefs.pollIntervalMs)
        }
    }

    private val heartbeat = object : Runnable {
        override fun run() {
            SpikeLog.append(this@PollingService, "heartbeat_poll", value = "battery=${SpikeLog.batteryPercent(this@PollingService)};polling=$polling")
            handler.postDelayed(this, 5 * 60_000L)
        }
    }

    // Polling with the screen off would only burn battery: nothing can be opened.
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> startPolling()
                Intent.ACTION_SCREEN_OFF -> stopPolling()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        usm = getSystemService(UsageStatsManager::class.java)
        // UsageEvents timestamps are wall-clock, so the pause screen measures with the same clock.
        pauser = Pauser(
            this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, wallClock = true,
            goHome = {
                currentFg = null // don't re-pause in the gap before the launcher's own event arrives
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
            onSnoozed = {}, // the poll loop re-checks every tick, see checkUsageEvents
            needsOverlayBridge = true,
        )
        lastHandledEventTs = System.currentTimeMillis()
        SpikeLog.append(this, "poll_service_create")
        goForeground()
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
        if (getSystemService(PowerManager::class.java).isInteractive) startPolling()
        handler.post(heartbeat)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Ask Android to recreate us if it kills the process for memory. OEM "cleaners" often ignore this.
        return START_STICKY
    }

    private fun goForeground() {
        val channelId = "spike"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(channelId, "Blocker running", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, channelId)
            .setContentTitle("Mindful Spike is watching your chosen apps")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    private fun startPolling() {
        if (polling) return
        polling = true
        SpikeLog.append(this, "screen_on_poll_start")
        handler.post(poll)
    }

    private fun stopPolling() {
        if (!polling) return
        polling = false
        handler.removeCallbacks(poll)
        SpikeLog.append(this, "screen_off_poll_stop")
    }

    private fun checkUsageEvents() {
        if (prefs.mode != Prefs.MODE_POLL) return
        val now = System.currentTimeMillis()
        // Look back 10 s: Android sometimes writes events a little late. lastHandledEventTs prevents double handling.
        val events = usm.queryEvents(now - 10_000L, now)
        val e = UsageEvents.Event()
        var latestPkg: String? = null
        var latestTs = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED && e.timeStamp > lastHandledEventTs) {
                latestPkg = e.packageName
                latestTs = e.timeStamp
            }
        }
        if (latestPkg == null) {
            val fg = currentFg
            if (fg != null && fg in prefs.targets && !prefs.isSnoozed() && !pauser.isShowing) {
                pauser.show(fg, now, "poll_snooze_expired")
            }
            return
        }
        val pkg: String = latestPkg
        lastHandledEventTs = latestTs
        if (pkg == packageName) return // our own PauseActivity
        currentFg = pkg
        if (pkg in prefs.targets) {
            if (!prefs.isSnoozed()) pauser.show(pkg, latestTs, "poll_${prefs.pollIntervalMs}ms")
        } else if (pauser.isShowing) {
            pauser.hide("left_to:$pkg")
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // User swiped the app away from Recents. On some OEMs this kills the whole process.
        SpikeLog.append(this, "task_removed")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        SpikeLog.append(this, "poll_service_destroy")
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(screenReceiver) }
        pauser.hide("service_destroy")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(ctx: Context) = ctx.startForegroundService(Intent(ctx, PollingService::class.java))
        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, PollingService::class.java))
    }
}
