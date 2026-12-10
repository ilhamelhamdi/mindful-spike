# Mindful spike: Android app-blocking prototype

Throwaway code. Its only job is to produce numbers for [TEST_PLAN.md](TEST_PLAN.md), so we can decide how the real app should detect "user opened TikTok" and show a pause.

## What's in here (about 600 lines of Kotlin, no libraries)

| File | What it does |
|---|---|
| `BlockerAccessibilityService.kt` | **Approach A.** Android pushes us an event whenever a window comes to the front. |
| `PollingService.kt` | **Approach B.** Foreground service asking UsageStatsManager "what's in front?" every N ms while the screen is on. |
| `PauseOverlay.kt` | The pause screen both approaches show. A full-screen window drawn over TikTok, and the place latency is measured. |
| `MainActivity.kt` | Setup console: permission status, mode switch, buttons to every settings screen, the log. |
| `SpikeLog.kt` | Appends every event to a CSV on the phone. The pid column is how we detect "Android killed us". |
| `tools/analyze.ps1` | Turns a pulled CSV into survival / latency / battery numbers. |

### Mentor notes: three Android ideas this code leans on

1. **Android doesn't let background apps open screens.** Since Android 10, an app in the background can't just `startActivity()`. That's why the pause is an *overlay window* rather than an Activity. Accessibility services get a special overlay type for free; the polling approach needs the "Display over other apps" permission instead.
2. **Clocks.** Accessibility events are stamped with `uptimeMillis` (stops in deep sleep), usage events with wall-clock time. Measuring latency with the wrong clock gives nonsense, so each approach hands the overlay its matching clock. Same idea as never mixing `System.nanoTime()` and `Instant.now()` on a server.
3. **"Killed" vs "sleeping".** Phones in Doze pause our heartbeat timer without killing us. A gap in heartbeats with the *same* pid is sleep; a *new* pid means the process died and was restarted. On Xiaomi and Infinix the OEM battery manager is the usual killer, which is why the test has "lazy" vs "hardened" settings halves.

## One-time setup

### On the PC (done for you except the wizard)
- Android Studio is installed. Run its first-launch **Setup Wizard** (Standard), which installs the Android SDK.
- The project uses Gradle 9.6 and Android Gradle Plugin 9.5 through the wrapper (`gradlew.bat`), so nothing else is needed.

### On each phone: turn on USB debugging

**Redmi (HyperOS / MIUI)**
1. Settings > About phone > tap **OS version** (or **MIUI version**) 7 times until it says you're a developer.
2. Settings > Additional settings > Developer options: turn on **USB debugging**, **Install via USB**, and **USB debugging (Security settings)**. Xiaomi asks you to be signed in to a Mi account for the last two, and sometimes to have a SIM inserted.

**Infinix (XOS)**
1. Settings > About phone > tap **Build number** 7 times.
2. Settings > System > Developer options: turn on **USB debugging**.

Plug the phone in with a data cable, unlock it, and tap **Allow** on the "Allow USB debugging?" prompt (tick "Always allow from this computer").

Check the PC can see it (open a new PowerShell after the wizard finishes):
```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" devices
```
You should see one line per phone ending in `device`. `unauthorized` means you missed the prompt on the phone.

## Build and install

From Android Studio: **File > Open** this folder, wait for the Gradle sync, pick the phone in the device dropdown, press the green ▶ Run.

Or from PowerShell in this folder (installs to every connected phone):
```powershell
.\gradlew.bat installDebug
```

## First run on the phone

1. Open **Mindful Spike**. Section 1 shows what's granted.
2. Choose the mode for this round (see the test plan) in section 2.
3. **Mode A:** tap "Open Accessibility settings", find *Mindful Spike blocker* (on Xiaomi it's under *Downloaded apps*), turn it on and read the warning Android shows: that warning is exactly what your future users will see. If the switch is greyed out, go to App info > ⋮ > *Allow restricted settings* first.
4. **Mode B:** grant Usage access, Display over other apps, and notifications. A permanent notification appears: that's the foreground service.
5. Open TikTok (or YouTube, which is also in the default list). The pause screen should appear.

Then follow [TEST_PLAN.md](TEST_PLAN.md).

## Getting logs off the phone

```powershell
mkdir logs -Force
adb -s <serial> exec-out run-as com.mindful.spike cat files/spike-log.csv > logs\redmi-A.csv
.\tools\analyze.ps1 logs\redmi-A.csv
```
`<serial>` is the first column of `adb devices`. Or tap "Share log" in the app and send it to yourself.
