package com.mindful.spike

import android.app.Activity
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Setup + test console. Ugly on purpose: the UI is built in code so the whole
 * spike is a handful of Kotlin files with no layouts or libraries.
 */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var status: TextView
    private lateinit var logView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 48)
        }

        col.addView(header("1. Permissions status"))
        status = TextView(this).also { col.addView(it) }

        col.addView(header("2. Detector (pick ONE per test run)"))
        val modes = listOf(Prefs.MODE_OFF to "Off", Prefs.MODE_A11Y to "A: Accessibility service", Prefs.MODE_POLL to "B: Usage stats polling (foreground service)")
        val group = RadioGroup(this)
        modes.forEachIndexed { i, (mode, label) ->
            group.addView(RadioButton(this).apply { id = 1000 + i; text = label; isChecked = prefs.mode == mode })
        }
        group.setOnCheckedChangeListener { _, checkedId -> setMode(modes[checkedId - 1000].first) }
        col.addView(group)

        col.addView(TextView(this).apply { text = "Pause style" })
        val styles = listOf(
            Prefs.STYLE_ACTIVITY to "Screen (TikTok gets paused, default)",
            Prefs.STYLE_OVERLAY to "Overlay window (TikTok keeps running behind)",
        )
        val styleGroup = RadioGroup(this)
        styles.forEachIndexed { i, (style, label) ->
            styleGroup.addView(RadioButton(this).apply { id = 2000 + i; text = label; isChecked = prefs.pauseStyle == style })
        }
        styleGroup.setOnCheckedChangeListener { _, checkedId ->
            prefs.pauseStyle = styles[checkedId - 2000].first
            SpikeLog.append(this, "style_set", value = prefs.pauseStyle)
            refresh()
        }
        col.addView(styleGroup)

        col.addView(header("3. Apps to pause (package names, comma separated)"))
        val targets = EditText(this).apply { setText(prefs.targets.joinToString(",")); textSize = 13f }
        col.addView(targets)
        col.addView(TextView(this).apply { text = "Poll interval for B (ms)" })
        val interval = EditText(this).apply { setText(prefs.pollIntervalMs.toString()); inputType = InputType.TYPE_CLASS_NUMBER }
        col.addView(interval)
        col.addView(button("Save apps + interval") {
            prefs.targets = targets.text.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            prefs.pollIntervalMs = interval.text.toString().toLongOrNull() ?: 1000L
            SpikeLog.append(this, "settings_saved", value = "targets=${prefs.targets.size};poll_ms=${prefs.pollIntervalMs}")
            toast("Saved")
        })

        col.addView(header("4. Grant permissions"))
        col.addView(button("A: Open Accessibility settings") { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        col.addView(button("B: Grant Usage access") { open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) })
        col.addView(button("B: Grant Display over other apps") {
            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        col.addView(button("B: Allow notifications") {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        })
        col.addView(button("Ignore battery optimisation") {
            open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        })
        col.addView(button("Open OEM Autostart screen (Xiaomi / Infinix)") { openAutostart() })
        col.addView(button("Xiaomi: other permissions (pop-up windows in background)") {
            open(Intent("miui.intent.action.APP_PERM_EDITOR")
                .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                .putExtra("extra_pkgname", packageName))
        })
        col.addView(button("App info (battery: No restrictions, lock in Recents)") {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })

        col.addView(header("5. Log"))
        col.addView(button("Refresh") { refresh() })
        col.addView(button("Share log (send to your laptop / chat)") {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, SpikeLog.read(this)), "Share log"))
        })
        col.addView(button("Mark: test step (writes a marker line)") { SpikeLog.append(this, "marker", value = "manual"); refresh() })
        col.addView(button("Clear log") { SpikeLog.clear(this); refresh() })
        logView = TextView(this).apply { typeface = Typeface.MONOSPACE; textSize = 10f }
        col.addView(logView)

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun setMode(mode: String) {
        prefs.mode = mode
        SpikeLog.append(this, "mode_set", value = mode)
        if (mode == Prefs.MODE_POLL) PollingService.start(this) else PollingService.stop(this)
        refresh()
    }

    private fun refresh() {
        val pm = getSystemService(PowerManager::class.java)
        fun mark(ok: Boolean) = if (ok) "✅" else "❌"
        status.text = buildString {
            appendLine("${mark(isA11yEnabled())} A: Accessibility service enabled")
            appendLine("${mark(hasUsageAccess())} B: Usage access")
            appendLine("${mark(Settings.canDrawOverlays(this@MainActivity))} B: Display over other apps")
            appendLine("${mark(pm.isIgnoringBatteryOptimizations(packageName))} Battery optimisation ignored")
            appendLine("Active mode: ${prefs.mode}, pause style: ${prefs.pauseStyle}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
        }
        logView.text = SpikeLog.read(this).lines().takeLast(80).reversed().joinToString("\n")
    }

    private fun isA11yEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val me = ComponentName(this, BlockerAccessibilityService::class.java).flattenToString()
        return enabled.split(":").any { it.equals(me, ignoreCase = true) }
    }

    private fun hasUsageAccess(): Boolean {
        val ops = getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** OEM screens are private and move between versions, so try the known ones and fall back to App info. */
    private fun openAutostart() {
        val candidates = listOf(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ComponentName("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"),
            ComponentName("com.transsion.phonemanager", "com.itel.autobootmanager.activity.AutoBootMgrActivity"),
        )
        for (c in candidates) {
            try {
                startActivity(Intent().setComponent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
            }
        }
        toast("No known autostart screen. Opening App info: look for Autostart / Auto-launch there.")
        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: Exception) {
            toast("This phone doesn't have that screen (${e.javaClass.simpleName})")
        }
    }

    private fun header(text: String) = TextView(this).apply {
        this.text = text
        textSize = 18f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, 32, 0, 8)
    }

    private fun button(text: String, onClick: (View) -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        setOnClickListener(onClick)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
