package com.mindful.spike

import android.app.Application

class SpikeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // One line per process start. Count these after 48h: each one after the first is a kill + restart.
        // Application.onCreate runs once per process; we now have two (main and ":blocker").
        SpikeLog.append(this, "process_start", value = "mode=${Prefs(this).mode};process=${if (android.os.Build.VERSION.SDK_INT >= 28) getProcessName() else "?"}")
        Health.schedulePeriodic(this)
    }
}
