package com.mindful.spike

import android.app.Application

class SpikeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // One line per process start. Count these after 48h: each one after the first is a kill + restart.
        SpikeLog.append(this, "process_start", value = "mode=${Prefs(this).mode}")
        Health.schedulePeriodic(this)
    }
}
