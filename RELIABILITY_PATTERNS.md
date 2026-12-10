# How existing blockers stay reliable (research, Dec 2026)

Sources: the source code of three open-source blockers read on the web, plus public docs of commercial apps.
- **Mindful** by akaMrNagar (Flutter + Kotlin, on Play as `com.mindful.android`): github.com/akaMrNagar/Mindful
- **TimeLimit** (parental control, F-Droid): codeberg.org/timelimit/timelimit-android
- **Curbox** (successor of Digipaws, on Play as `neth.iecal.curbox`): github.com/nethical6/curbox, branch `kt-rewrite`
- **one sec** help docs: https://feedback.one-sec.app/help/articles/5486811-one-sec-for-android and https://tutorials.one-sec.app/en/articles/3148866
- **dontkillmyapp.com/xiaomi** for OEM settings (there is no Infinix page)

## Patterns and where the spike stands

| # | Pattern | Who does it | Spike status |
|---|---|---|---|
| 1 | Accessibility events as the trigger (`WINDOW_STATE_CHANGED`, `WINDOWS_CHANGED`) | Mindful, Curbox, one sec, Opal | ✅ done |
| 2 | Double-check the event against the real active window (`rootInActiveWindow`), plus a debounce/cooldown | Curbox | ⚠️ partly: we check `getWindows()` and have a 1.5 s grace period |
| 3 | Usage-stats polling as a **fallback while accessibility is down** (one sec calls it "legacy", less stable) | Mindful (750 ms), one sec | ❌ we have it only as a separate mode B. Worth combining. |
| 4 | Block screen = press Home, then show your own Activity (`excludeFromRecents`, own `taskAffinity`) | Curbox, TimeLimit | ✅ similar: fast overlay + Activity, Home only as a fallback |
| 5 | Foreground service **started from inside the accessibility service** (raises process priority) | Curbox (`specialUse`) | ❌ next to try if the process split isn't enough |
| 6 | Blocker in a **separate process** | Curbox (`:app_blocker_service`) | ✅ done (`:blocker`) |
| 7 | Watchdog job (15 min, persisted) + "protection is off" notification | Curbox | ✅ done (`HealthCheckJob`) |
| 8 | Boot + app-update receivers | all 3 | ✅ done |
| 9 | Battery-optimisation exemption in onboarding | Mindful, Curbox, ScreenZen | ✅ button exists; needs a guided onboarding |
| 10 | OEM onboarding: lock in Recents, Autostart, "No restrictions" battery | none of the 3 in code; dontkillmyapp documents the Xiaomi paths | ⚠️ buttons exist; **this is where we can beat competitors** |
| 11 | Device admin + pressing Back on Settings pages to stop the user disabling it | Mindful, Curbox, TimeLimit | ❌ deliberately not: Play forbids blocking uninstall/disable outside parental-control apps |
| 12 | Self-heal via Shizuku/ADB (`settings put secure enabled_accessibility_services`) | Curbox (power users only) | ❌ not realistic for Gen Z mainstream users |

## What this means for us

- Nobody has a secret API. The reliable apps all stack the same layers: accessibility trigger → own Activity → keep-alive (foreground notification, separate process, watchdog) → onboarding through OEM battery/autostart settings → "you're unprotected" nudges.
- The OEM onboarding (Xiaomi Recents lock, Autostart, pop-up windows in background; Infinix equivalents) is done badly or not at all by the open-source apps. A guided, phone-specific setup flow is a real differentiator for Indonesian users on Xiaomi, Infinix, Oppo and Vivo.
- Anti-uninstall tricks exist but are a Play policy risk for a self-control app. Our answer to "just uninstall it" should be social and motivational, not technical.
- Naming: an open-source screen-time app called **"Mindful"** already exists on Play (`com.mindful.android`). Worth choosing a different product name.
