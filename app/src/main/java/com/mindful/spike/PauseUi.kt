package com.mindful.spike

import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** The pause screen's look, shared by the overlay and the activity style so only the mechanism differs. */
object PauseUi {
    fun build(ctx: Context, pkg: String, onClose: () -> Unit, onSnooze: () -> Unit): View {
        val title = TextView(ctx).apply {
            text = "Pause sebentar."
            textSize = 30f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(ctx).apply {
            text = "You opened $pkg.\nTake one breath. Still want to go in?"
            textSize = 16f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 48)
        }
        val close = Button(ctx).apply {
            text = "Close the app"
            setOnClickListener {
                SpikeLog.append(ctx, "user_closed", pkg)
                onClose()
            }
        }
        val proceed = Button(ctx).apply {
            text = "Continue for 1 minute"
            setOnClickListener {
                SpikeLog.append(ctx, "user_snoozed", pkg)
                Prefs(ctx).snoozeUntil = SystemClock.elapsedRealtime() + PauseState.SNOOZE_MS
                onSnooze()
            }
        }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(64, 64, 64, 64)
            setBackgroundColor(Color.rgb(18, 24, 38))
            addView(title)
            addView(subtitle)
            addView(close)
            addView(proceed)
        }
    }
}
