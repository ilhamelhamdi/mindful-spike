package com.mindful.spike

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the polling service after a reboot or app update. (The accessibility service is rebound by the system itself.) */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SpikeLog.append(context, "broadcast", value = intent.action.orEmpty())
        if (Prefs(context).mode == Prefs.MODE_POLL) PollingService.start(context)
    }
}
