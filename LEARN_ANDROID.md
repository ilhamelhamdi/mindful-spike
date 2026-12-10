# Native Android from the basics, for a Flutter developer

A guided tour that uses this spike's own code as the textbook. Each section explains a concept, maps it to what you already know from Flutter, and points at the file where it's used. Read it with the project open in Android Studio (switch the left panel to the **Android** view).

---

## 0. The big mental shift

In Flutter, your app is basically **one native screen** (`FlutterActivity`) hosting the Flutter engine, and everything else lives in Dart. You hardly ever touch the `android/` folder.

In native Android, an app is a **bag of components that the operating system starts for you**. You don't write `main()`. Instead, you *declare* components in a manifest, and Android creates, calls and destroys them when it decides to:

| Component | What it is | Flutter analogy | In this spike |
|---|---|---|---|
| **Activity** | A screen the user sees | A `FlutterActivity`, or loosely a route | `MainActivity`, `PauseActivity` |
| **Service** | Code that runs without a screen | A background isolate that the OS agrees to keep alive | `BlockerAccessibilityService`, `PollingService`, `HealthCheckJob` |
| **BroadcastReceiver** | A callback for system-wide events | A `Stream` listener for OS events | `BootReceiver`, plus a screen on/off receiver inside `PollingService` |
| **ContentProvider** | Shares data between apps | (rare, ignore for now) | none |

This is the single most important idea. **Android is in charge of the lifecycle; you react to callbacks.** It's also why "the blocker got killed" is a real problem: the OS can destroy your components whenever it wants.

---

## 1. Project anatomy

Your Flutter projects already contain one of these inside `android/`. Here it's the whole project:

```
mindful-spike/
├── settings.gradle.kts      # which modules exist + where to download plugins (≈ the workspace)
├── build.gradle.kts         # plugin versions for the whole project
├── gradle.properties        # JVM / build flags
├── gradlew.bat + gradle/    # the Gradle "wrapper": pins the Gradle version (like FVM pins Flutter)
└── app/                     # the one module = the app
    ├── build.gradle.kts     # ≈ pubspec.yaml + build config (sdk versions, dependencies)
    └── src/main/
        ├── AndroidManifest.xml   # the component + permission registry (section 2)
        ├── java/com/mindful/spike/*.kt   # Kotlin source (folder is called java/ for history reasons)
        └── res/                  # resources: strings, XML configs, images, layouts
```

**Gradle** is the build tool (≈ `flutter build` + `pub` together). Useful commands, run from the project folder:

```powershell
.\gradlew.bat assembleDebug   # build app/build/outputs/apk/debug/app-debug.apk
.\gradlew.bat installDebug    # build + install on every connected phone
.\gradlew.bat lintDebug       # static checks; report in app/build/reports/
```

**The three SDK numbers** in `app/build.gradle.kts` confuse everyone at first:
- `minSdk = 26`: the oldest Android version we install on (Android 8). Like `flutter: sdk: ">=3.0"` but for the phone.
- `compileSdk = 37`: which Android API *headers* we compile against. Newer = we can call newer APIs.
- `targetSdk = 36`: "I've tested against Android 16's behaviour". Android turns on new restrictions only for apps whose target is high enough. Play forces you to raise it every year.

`build.gradle.kts` files are written in Kotlin (`.kts` = Kotlin script), so they're real code, not YAML.

---

## 2. The manifest: your app's contract with the OS

Open `app/src/main/AndroidManifest.xml`. It's the table of contents Android reads at install time:

- `<uses-permission>`: everything the app may ask for. Not declared here = impossible to get later.
- `<activity>`, `<service>`, `<receiver>`: every component. **Not declared = it doesn't exist** as far as Android is concerned. Forgetting this is the #1 beginner bug.
- `<intent-filter>`: "wake me for this kind of event". For example, `MainActivity` has `MAIN` + `LAUNCHER`, which is what puts the icon on the home screen. `BootReceiver` listens for `BOOT_COMPLETED`.
- `android:exported`: can *other* apps start this component? `false` for nearly everything.

**Intents** are the messages that start components (`startActivity(intent)`, `startService(intent)`). Think of them as a navigation call that can cross app boundaries. Examples in `MainActivity.kt` open system settings screens with `Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)`.

---

## 3. Context: the object you pass everywhere

Almost every Android API needs a `Context` (`getSystemService`, `getSharedPreferences`, `startActivity`...). It's "a handle to the app's environment". `Activity` and `Service` *are* Contexts, which is why the code says `this` everywhere.

Flutter analogy: `BuildContext`, but app-wide and much more powerful. Rule of thumb: don't store an Activity in a long-lived object (memory leak). Use `applicationContext` instead, as `Prefs` does.

There's a subtle example in `PauseUi.kt`: a Service's Context has **no visual theme**, so buttons drawn from it looked old-fashioned. That's the "first frame looks different" glitch you noticed. We wrap it in a `ContextThemeWrapper` so both pause styles share one theme.

---

## 4. Activity lifecycle

```
onCreate → onStart → onResume   (visible, interactive)
          onPause ← onStop ← onDestroy
```

| Android | Flutter `AppLifecycleState` |
|---|---|
| `onResume` | `resumed` |
| `onPause` | `inactive` |
| `onStop` | `paused` / `hidden` |
| `onDestroy` | `detached` |

**Why this matters for blocking:** when our `PauseActivity` comes to the front, Android calls TikTok's `onPause`/`onStop`, and TikTok stops its video. An overlay *window* doesn't trigger any of that, so TikTok kept playing under it (your test 1). Read `PauseActivity.kt`: `onResume` marks the pause visible, and `onStop` finishes it if the user leaves some other way.

---

## 5. Threads, the main looper and timers

Android apps have one **main thread** running a message loop, the same idea as Dart's event loop. Blocking it freezes the UI ("App not responding").

- `Handler(Looper.getMainLooper()).postDelayed({...}, ms)` ≈ `Timer(Duration(milliseconds: ms), ...)`. Used for heartbeats, the polling loop and the snooze re-check.
- **Each app runs in its own Linux process.** The process can be killed at any time and restarted later. Static/global variables are then lost (`PauseState` is in-memory only, on purpose). That's why `SpikeLog` writes the pid: a new pid = we were killed.

---

## 6. Permissions: three very different kinds

| Kind | How the user grants it | Examples here | Flutter plugin you may know |
|---|---|---|---|
| **Normal** | Automatically at install | `FOREGROUND_SERVICE`, `RECEIVE_BOOT_COMPLETED` | none needed |
| **Runtime** | A system pop-up, via `requestPermissions()` | `POST_NOTIFICATIONS` | `permission_handler` |
| **Special** | The user flips a switch deep in Settings; we can only *open* that screen | Accessibility, Usage access, Display over other apps, ignore battery optimisation | usually not covered by plugins |

Blockers live almost entirely on **special** permissions, which is why onboarding is the hard part of this product. `Health.kt` shows how to *check* them (`Settings.Secure`, `AppOpsManager`, `Settings.canDrawOverlays`). On top of that, **OEMs add their own**: Xiaomi's "pop-up windows while running in background" silently blocked our pause screen until you enabled it.

---

## 7. Services: running without a screen

- **Foreground service** (`PollingService`): allowed to keep running in the background *if* it shows a permanent notification (`startForeground`). Since Android 14 you must also declare *why* (`foregroundServiceType="specialUse"` in the manifest).
- **AccessibilityService** (`BlockerAccessibilityService`): you don't start it. The *system* binds to it once the user enables it in Settings, then pushes events into `onAccessibilityEvent`. When our process is killed, the system rebinds it. In your tests that took 1 to 20 s, which is the gap you saw in "not working".
- **JobService** (`HealthCheckJob`): a task that JobScheduler runs periodically (minimum 15 min), even after the process died. It's the native equivalent of `workmanager` in Flutter.

---

## 8. Windows and the "background start" rule

Everything you see is a **window** managed by `WindowManager`. An Activity owns one window, and you can also add raw windows (`PauseOverlay.kt` → `wm.addView`).

Since Android 10, an app in the background **can't simply start an Activity** (it stops apps from popping up ads). The exceptions include accessibility services and apps currently showing an overlay window. That's why `Pauser.kt` shows the overlay first and then starts the activity behind it. HyperOS adds its own extra gate on top.

---

## 9. UI: Views (vs widgets)

This spike builds UI with classic **Views** in code (`TextView`, `Button`, `LinearLayout`), the native cousins of `Text`, `ElevatedButton` and `Column`. Unlike widgets, Views are **mutable objects**: you change `textView.text = ...` instead of rebuilding. Modern native apps use **Jetpack Compose**, which is declarative and feels very close to Flutter. I avoided it here only to keep the spike dependency-free.

---

## 10. Debugging toolkit

```powershell
adb devices                                  # connected phones
adb logcat -s MindfulSpike                   # live log lines from SpikeLog (≈ flutter logs)
adb exec-out run-as com.mindful.spike cat files/spike-log.csv   # read the app's private file
adb shell dumpsys accessibility              # who is bound, who crashed
adb shell dumpsys activity processes com.mindful.spike         # is the process alive, its priority
adb shell am force-stop com.mindful.spike    # simulate the "Force stop" bypass
```

In Android Studio you can set a breakpoint in `onAccessibilityEvent`, choose **Run > Attach Debugger to Android Process**, then open TikTok and step through the code live.

---

## 11. Exercises (in order, each one about 15 to 30 min)

1. **Read the flow.** Put a breakpoint in `BlockerAccessibilityService.onForeground`, attach the debugger, open TikTok, and step into `Pauser.show`. Write down every method you pass through.
2. **New log event.** Log `screen_unlocked` when the user unlocks the phone (`Intent.ACTION_USER_PRESENT`, register it like `screenReceiver` in `PollingService`). Check it with `adb logcat -s MindfulSpike`.
3. **New setting.** Make the snooze length configurable (an `EditText` in `MainActivity`, a field in `Prefs`, used in `PauseUi`). You'll touch UI, storage and logic.
4. **Lifecycle experiment.** Add `SpikeLog.append` calls to every `PauseActivity` lifecycle method, then try Close, Continue, Home and Recents. Compare the order with the diagram in section 4.
5. **Kill test.** Run `adb shell am force-stop com.mindful.spike`, open TikTok, and look at the log and at `dumpsys accessibility`. Does the system rebind us? (This is bypass #3 from the test plan.)

---

## 12. Where Flutter fits in the real app

You don't have to give up Flutter. A realistic architecture:

- **Flutter (Dart)** for every screen people interact with: onboarding, stats, goals, the social features. That's about 90% of the code.
- **A small native Kotlin layer** for what Dart can't do: the AccessibilityService, the pause overlay/activity, the health checks. It's basically the classes in this spike, cleaned up.
- A **MethodChannel** for Dart → Kotlin calls (`setTargets`, `isProtectionOn`, `openAccessibilitySettings`), and an **EventChannel** for Kotlin → Dart events (`pauseShown`, `userSnoozed`) to drive stats.

The blocker must stay native because the OS starts these services without the Flutter engine running, and booting an engine inside an accessibility service would cost the latency and battery we're measuring. The pause screen *could* be a small Flutter view later, but native first keeps it instant.
