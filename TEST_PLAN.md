# Test plan: can Android app blocking be light, reliable and hard to bypass?

The question this spike answers: **for Indonesian Gen Z on Xiaomi (MIUI/HyperOS) and Infinix (XOS) phones, which detection approach should the real app use, and what onboarding does it need?** Competitors' Play reviews complain about four things, so we measure exactly those four:

| Complaint in reviews | What we measure | Pass bar (my proposal, adjust if you disagree) |
|---|---|---|
| "It stopped working / got killed" | Survival over 24h + 24h in the background | Still blocks at T+24h and T+48h with the onboarding we'd realistically ask for; 0 silent kills in the hardened state |
| "Laggy, I can see TikTok first" | Latency from the OS event to the pause screen being drawn | p90 under 500 ms; no TikTok audio before the pause |
| "Drains my battery" | The app's own battery use per day | Under 1% of battery per day (ideally invisible in the battery screen) |
| "Easy to bypass" | The bypass checklist below | Every common bypass is either blocked or detectable, so the app can react |

## The two approaches being compared

- **A: AccessibilityService.** Android calls us the moment a window comes to the front. No polling, so in theory fastest and cheapest. Costs: a scary permission screen, Play's extra declaration plus disclosure, and Xiaomi/Infinix sometimes silently switch it off.
- **B: UsageStatsManager polling in a foreground service.** We ask "what came to the front?" every N ms while the screen is on. Costs: a permanent notification, needs two permissions ("Usage access" plus "Display over other apps"), latency of up to one poll interval, and polling burns some CPU.

Same pause screen in both (an overlay window), so the only difference is detection.

## Test matrix (about 4 days of mostly-passive testing)

Run **one approach per phone at a time**, otherwise their battery and CPU use mix.

| Round | Redmi | Infinix | Days |
|---|---|---|---|
| 1 | A (accessibility) | B (polling, 1000 ms) | Day 1 to 2 |
| 2 | B (polling, 1000 ms) | A (accessibility) | Day 3 to 4 |

Each 48h round has two halves:

1. **First 24h, "lazy user" settings.** Only grant what the app strictly needs (A: Accessibility on; B: Usage access, Display over other apps, notifications). Do NOT touch autostart or battery settings. This is what most real users will have.
2. **Second 24h, "hardened" settings.** Also turn on: Autostart, Battery saver "No restrictions", Ignore battery optimisation, and lock the app in Recents (long-press its card then the lock icon). This tells us how much onboarding the real app must demand.

During both halves, **use the phone normally**: that matters more than any synthetic test, because the OEM killers react to real memory pressure and screen-off time.

## Procedure per round

**Start (day 1, morning, phone charged to 100% and unplugged):**
1. Install the build, open Mindful Spike, Clear log.
2. Grant permissions for the round's approach (lazy set), pick the mode.
3. Run the **latency test** (below) once.
4. Reset battery stats: `adb shell dumpsys batterystats --reset`
5. Press "Mark: test step" so the log shows where the passive part begins.

**Checkpoints: T+1h, T+8h (after a night of sleep is best), T+24h:**
- Open TikTok. Did the pause show? Note it in the results table.
- Open Mindful Spike: are all the status lines still ✅? (Xiaomi is known to switch accessibility services off silently.)

**At T+24h:** collect battery (`adb shell dumpsys batterystats --charged com.mindful.spike > logs\<phone>-<mode>-24h-battery.txt`, plus a screenshot of Settings > Battery > per-app list), pull the log, then switch to hardened settings, reset battery stats, and continue.

**At T+48h:** same collection, then run the **bypass checklist** (it's destructive to the run, so it goes last).

Pull a log at any point with:
```
adb exec-out run-as com.mindful.spike cat files/spike-log.csv > logs\redmi-A.csv
.\tools\analyze.ps1 logs\redmi-A.csv
```

## Latency test (10 minutes per phone per approach)

1. Close TikTok fully (swipe it away from Recents).
2. Open it from the home screen icon. When the pause shows, tap "Close the app". Repeat **10 times (cold starts)**.
3. Open TikTok, go home, open it again from Recents. Repeat **10 times (warm starts)**.
4. For B only, repeat steps 2 to 3 with the poll interval at 500 ms and at 2000 ms (Save after changing).
5. Each time, note out loud or on paper: did you see TikTok's video or hear its audio before the pause?

The log records three numbers per pause: `detect_ms` (OS event to our code noticing), `draw_ms` (our code to frame drawn) and `total_ms`. `analyze.ps1` prints p50/p90 per approach.

## Bypass checklist (run at T+48h, on both approaches)

For each: does the pause still appear the next time you open TikTok? If not, does the log show we *could have noticed* (for example `a11y_unbind`, `poll_service_destroy`, a new pid)? "Noticeable" bypasses can be answered in the real app (a nudge, a streak loss, a friend notified); silent ones can't.

| # | Bypass | How to do it |
|---|---|---|
| 1 | Swipe Mindful Spike out of Recents | Recents, swipe the card away |
| 2 | OEM "clean / boost" button | Redmi: Recents "X" button and Security > Boost speed. Infinix: Phone Master > Boost |
| 3 | Force stop | Settings > Apps > Mindful Spike > Force stop |
| 4 | Turn off the permission | A: turn off in Accessibility. B: revoke Usage access or Display over other apps |
| 5 | Split screen | Open TikTok in one half, another app in the other |
| 6 | Floating window | Redmi: open TikTok as a floating window from Recents or the sidebar. Infinix: Smart Panel / floating window |
| 7 | Dual apps / app clone | Redmi: Settings > Apps > Dual apps > TikTok. Infinix: App Twin. Open the clone |
| 8 | Other TikTok packages | TikTok Lite, or tiktok.com in Chrome (expected bypass: we only match packages) |
| 9 | Open TikTok from a notification | Tap a TikTok notification |
| 10 | Snooze then stay | Tap "Continue for 1 minute", keep scrolling past 60 s: does it pause again? |
| 11 | Change the clock | Set the date forward during a snooze |
| 12 | Reboot | Restart the phone, open TikTok within 1 minute of unlocking |
| 13 | Battery saver / Ultra saver | Turn on the strongest battery saver mode, open TikTok |
| 14 | Safe mode | Boot into safe mode (all third-party apps disabled, expected bypass) |
| 15 | Uninstall | Uninstall Mindful Spike. (Expected bypass: Play rules forbid stopping uninstall outside parental-control apps. The real app's answer is social, not technical) |

## Results (fill in)

### Survival

| Phone | Approach | Settings | Pause works at T+1h | T+8h | T+24h | Process starts | Status still ✅ | Notes |
|---|---|---|---|---|---|---|---|---|
| Redmi | A | lazy | | | | | | |
| Redmi | A | hardened | | | | | | |
| Redmi | B | lazy | | | | | | |
| Redmi | B | hardened | | | | | | |
| Infinix | A | lazy | | | | | | |
| Infinix | A | hardened | | | | | | |
| Infinix | B | lazy | | | | | | |
| Infinix | B | hardened | | | | | | |

### Latency (total_ms)

| Phone | Approach | Cold p50 / p90 | Warm p50 / p90 | Saw or heard TikTok first? |
|---|---|---|---|---|
| Redmi | A | | | |
| Redmi | B 500 / 1000 / 2000 ms | | | |
| Infinix | A | | | |
| Infinix | B 500 / 1000 / 2000 ms | | | |

### Battery (app's own use per 24h)

| Phone | Approach | Settings | batterystats mAh | Battery screen % | Notes |
|---|---|---|---|---|---|
| | | | | | |

### Bypasses

| # | Redmi A | Redmi B | Infinix A | Infinix B | Noticeable in log? |
|---|---|---|---|---|---|
| 1 | | | | | |
| 2 | | | | | |
| 3 | | | | | |
| 4 | | | | | |
| 5 | | | | | |
| 6 | | | | | |
| 7 | | | | | |
| 8 | | | | | |
| 9 | | | | | |
| 10 | | | | | |
| 11 | | | | | |
| 12 | | | | | |
| 13 | | | | | |
| 14 | | | | | |
| 15 | | | | | |
