# Design: Glucose widget for Android Auto (and the phone)

*Date: 2026-12-10 · Source: Stashpad stash "Support the oncoming Android Auto Widgets by showing
the last active profile reading there." · Status: draft for approval*

## 1. Intent

AutoSugar's car app only ever runs **full screen**. Android Auto's split-screen layout pairs the
navigation app with the media app; templated apps such as AutoSugar (IoT category) cannot sit next
to the map (see the correction in ADR 001). A driver who navigates therefore has to choose between
the map and their glucose reading.

At Google I/O 2026 Google announced that **existing phone home-screen widgets will be shown in
Android Auto** "this year", and in cars with Google built-in later. There is no car-specific widget
API; the widget a phone app already has is what the car will show.

The goal: **the current reading of the last active profile stays visible next to the map**, with
data arriving automatically — without the driver opening AutoSugar on the car screen.

Because it is a phone widget, it also appears on the phone's home screen, and must be useful there
too.

## 2. Goals, non-goals, anti-goals

**Goals**
- A home-screen widget showing the last active profile's reading, usable on the phone today and in
  Android Auto as soon as Google ships widget support.
- Data reaches the widget automatically, at the source's own cadence (1-minute sensors stay
  1-minute fresh).
- Optional automatic start of monitoring when Android Auto connects, without opening the car app.
- Per-profile refresh interval with automatic detection, overridable by the user.

**Non-goals**
- Choosing a different profile per widget instance. Every widget shows the last active profile.
- Alerts outside the car. Alerts keep firing **only while Android Auto is connected**, as today.
  At home the user's CGM app (xDrip, Juggluco, vendor app) is responsible for alarms.
- Any interpretation of the data (forecasts, own thresholds). Same rule as `BackgroundAlertMonitor`.
- Setup or configuration from the widget.

**Anti-goals** (it would be a failure even if it technically works)
- A stale value that looks current. Every reading shows its age; after 12 minutes it is marked
  stale.
- Polling into the void around the clock for users who use neither the widget nor the auto-start
  setting. Those users must see no change versus today: no permanent notification, no extra battery
  use.
- A widget that violates driver-distraction rules in the car (setup instructions, phone prompts —
  see ADR 002, IT-1/VI-1).

## 3. Constraints

- **Jetpack Glance only.** The widget is built exclusively from Google's widget library (Glance:
  `Text`, `Row`/`Column`, `Image`, `GlanceTheme` with Material 3 / dynamic colors). No custom
  `RemoteViews` drawing outside Glance's components. Use the latest stable Glance release at build
  time.
- **Google's widget quality tiers** (Tier 2 baseline): fills the launcher grid cell, resizable to at
  least 2×2 and 4×2, consistent header, theming via dynamic color.
- **Unknown car rules.** Google has published no rules for widgets in the car (size, refresh rate,
  images, interactivity). In the car app Google allows exactly one static image per screen; Play
  rejected version code 11 for a second one (the trend arrow). Whether this also applies to widgets
  is unknown — see the image switches in §5.1.
- **Foreground service rules (Android 12–17).**
  - Foreground services may not be started from the background, except for listed exemptions (among
    them: the user taps a UI element of the app such as a widget; `BOOT_COMPLETED`).
  - `dataSync` (today's type) is capped at 6 h per 24 h on Android 15+ and may not be started from
    `BOOT_COMPLETED`. Unusable for an always-on service.
  - `connectedDevice` requires Bluetooth/Wi-Fi/NFC/etc. permissions AutoSugar does not use;
    declaring them just to pass the gate is ruled out (ADR 003).
  - → `specialUse` with a `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` declaration and a Play Console
    justification.
- **No wake-up signal for Android Auto connecting.** There is no broadcast that wakes a sleeping app
  when Android Auto connects. The only known way (also used by a Tasker plugin) is a running
  process observing `CarConnection`.
- **Widget update limits.** `updatePeriodMillis` is at most every 30 min, WorkManager periodic work
  every 15 min — both too slow. Updates are pushed by the service instead.
- **i18n.** All new UI strings exist in all 11 locales (`values`, `-de`, `-ar`, `-es`, `-fr`, `-hi`,
  `-it`, `-ja`, `-nl`, `-pt`, `-zh`).
- **minSdk 26, target/compile SDK 37** (unchanged).

## 4. Approaches considered

| Approach | Trade-off | Verdict |
|---|---|---|
| **A. One always-on foreground service (`specialUse`)** — extends `GlucoseMonitorService` | Fresh data at sensor cadence; also the only way to notice Android Auto connecting. Costs a permanent, silent notification while active and a Play justification. | **Chosen** |
| B. WorkManager for the widget + today's service during drives | No permanent notification, but at most every 15 min — widget up to 15 min old at home; cannot detect Android Auto connecting. Violates both start conditions. | Rejected |
| C. Exact alarms every 1–5 min | No permanent notification, but needs `SCHEDULE_EXACT_ALARM`/`USE_EXACT_ALARM` (Play restricts the latter to alarm/calendar apps); in Doze only ~every 9 min; still cannot detect Android Auto connecting. | Rejected |

Within A, the service type had to be `specialUse` (see §3). The user accepted A with its costs.

## 5. Decided design

### 5.1 The widget (user's choice: "C – adapts to its size")

One Glance widget with `SizeMode.Responsive`:

- **Small (≈2×2):** header row with **profile icon + profile name**; the reading in large type with
  its unit; below it delta, the reading's clock time and its age ("+3 · 14:32 · 2 min ago"). The
  clock time keeps the widget honest even when no update reaches it: it never goes wrong, while a
  relative age freezes with the last redraw. *(Designer's call.)*
- **Wide (≈4×2):** the small layout on the left; on the right the **graph of the last 3 hours** as a
  single image (fetched as a 3-hour time window rather than today's fixed `count = 36`, which covers
  only ~36 min for 1-minute sensors), rendered by the existing graph renderer (`GlucoseGraphRenderer.kt`; it currently
  returns a `CarIcon`, so it needs a bitmap-returning variant).
- **Graph redraw (product owner's decision):** the graph is redrawn **once per new sensor
  reading**, in the widget and in the car app's main screen alike. The existing 5-minute brake
  (`MIN_GRAPH_ADVANCE_MS` in `GlucoseScreen.kt`) is kept, but behind one shared switch
  (e.g. `GRAPH_REDRAW_THROTTLE_ENABLED`, default **off**) that applies to both widget and car app,
  so it can be turned back on with a one-line change. Redraws stay tied to new readings (reading
  timestamps), never to polls, so a poll without a new reading never redraws. Risk, accepted: the
  brake was introduced because Google allows only a *static* image on the car screen; with
  1-minute sensors the car-app graph now changes every minute. The code comment at the switch
  must record this, and a Play rejection on that ground is answered by turning the switch on.
- **Profile icon:** the `ProfileIcon` chosen in the profile (existing vector drawables
  `ic_profile_*.xml`), tinted with the text color. Replaces the placeholder dot of the mockup.
- **Image switches:** both the profile icon and the graph can be turned off with a code constant
  each, like `TREND_ARROW_ENABLED` in `GlucoseScreen.kt`, in case Google's car rules forbid a second
  image or images at all. Default: both on.
- **Stale:** reading older than 12 min (same threshold as `GlucoseScreen`/`BackgroundAlertMonitor`)
  → value visibly de-emphasised and "Stale · 47 min ago" instead of delta/age.
- **No profile configured / all profiles disabled:** status text only ("AutoSugar isn't set up
  yet"), no instruction pointing at the phone (ADR 002).
- **Monitoring not running** (start refused, see §5.2): "Tap to start".
- **Safety-net redraw:** while at least one widget is placed, a periodic WorkManager job (15 min)
  redraws the widget from the stored reading so the age and the stale marking stay correct even if
  the service is gone (refused start, app update, OOM kill, user stopped it in the task manager).
  It fetches nothing and starts nothing. If it finds the service not running, it switches the widget
  to "Tap to start". *(Designer's call.)*
- **Tap action** (product owner's decision): the tap goes to a broadcast receiver of the app, which
  decides at tap time:
  - **Android Auto connected** (`CarConnection` reports projection) → start monitoring if needed and
    **bring the AutoSugar car app to the front on the car screen**, via the Car App Library's
    `CarPendingIntent.getCarApp` (present in the library version in use, 1.4.0; built for starting
    the car app from notification actions).
  - **Not connected** → start monitoring if it is not running, otherwise refresh the active profile
    immediately. The phone app is **not** opened.
  - The widget never opens a *phone* screen: the same widget is rendered in the car, so opening
    `MainActivity` could put a phone screen in front of the driver (ADR 002, IT-1/VI-1).
  - Known edge: a passenger tapping the widget on the phone while Android Auto is connected brings
    the car app up on the car screen. Harmless — it is the car app, not a phone screen.
  - Whether Android Auto forwards widget taps in a way that lets `CarPendingIntent` work is unknown
    until widget support ships (§6).
  - **Implementation note (2026-12-11):** not built. `CarPendingIntent.getCarApp` needs a binder
    extra that only the Android Auto host adds when it fires a car-notification action; an intent
    the app sends itself is dropped by the library. The tap therefore starts/refreshes monitoring
    in the car too. Needs a different mechanism (e.g. a car notification with a `getCarApp`
    action) — product owner to decide.
- Colors via `GlanceTheme` (dynamic color, light/dark).
- Mockups: `.superpowers/brainstorm/…/content/widget-layout.html` and `widget-layout-v2.html`
  (local only, not committed).

**Which profile:** the *last active profile* = the one last selected in the car app
(`repository.setActiveProfile`). Today it lives only in memory (`NightscoutRepository._activeProfileId`)
and is lost when the process dies; it is **persisted** in `AppPreferencesDataStore` from now on.
If there is none yet, or it was deleted/disabled: the first enabled profile in the user's order.

### 5.2 The background service

`GlucoseMonitorService` changes from "runs while the car is connected" to:

**It runs while at least one of these holds:**
- **(a)** at least one AutoSugar widget is placed (anywhere), or
- **(b)** the new setting *"Start automatically when Android Auto connects"* is on — then it runs
  permanently, but only *waits* for the car connection while no widget is placed (no polling).
- Additionally, as today: Android Auto is connected and the car app was opened (session start).

Whenever the service is running for any of these reasons and Android Auto is connected, it alerts.
Alerts while driving, by combination (product owner confirmed):

| Widget placed | Setting on | Alerts while Android Auto is connected |
|---|---|---|
| yes | no | yes, automatically |
| yes | yes | yes, automatically (the setting adds nothing here) |
| no | yes | yes, automatically |
| no | no | only after the car app has been opened on the car screen (as today) |

"Automatically" assumes the service could be started (§6); if a start was refused, alerts begin with
the next tap on the widget, on the "resume" notification, or on opening the app. The setting's
explanation says that it is only needed without a widget.

If none holds, the service stops itself (e.g. last widget removed, setting off, car disconnected).
Users without widget and without the setting behave exactly as today.

**What it does depending on state:**

| State | Polls | Alerts |
|---|---|---|
| Car connected | alert-enabled profiles + the active profile, each at its own interval | yes |
| Car not connected, widget placed, screen on | only the active profile (widget profile) | no |
| Car not connected, widget placed, screen off | nothing (loop pauses); immediate fetch + redraw on screen-on/unlock | no |
| Car not connected, no widget, setting on | nothing; only observes `CarConnection` | no |

**Phone asleep (car not connected):** no wake lock and no alarms. Nobody looks at a widget with the
screen off, so the service fetches and redraws immediately when the screen turns on or the phone is
unlocked, then continues at the profile's cadence. This keeps battery cost low for widget users
while every look at the widget shows fresh data. *(Designer's call.)* While Android Auto is
connected, polling must keep running regardless of the phone's screen — as it does today; verify on
a device (§6).

After every successful fetch of the active profile it stores the latest reading (value, delta,
timestamp, unit, history for the graph) and triggers a Glance update.

**Service type:** `specialUse` (manifest `foregroundServiceType`, `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`
property, Play Console justification). `FOREGROUND_SERVICE_DATA_SYNC` and the `onTimeout()` six-hour
handling become obsolete. The fallback in `AutoSugarSession` (in-session loop when the start is
refused) stays.

**Fallback if Play rejects `specialUse`:** a single build-time constant switches the service back to
today's behaviour (`dataSync`, running only while Android Auto is connected; the widget is then
updated only during drives and shows its stale state otherwise). The widget, the per-profile
interval and the persisted active profile work either way. This keeps a rejection from blocking a
release — important because the target-API-level bumps (CLAUDE.md) must not wait on a slow review.
Ship the widget in a release that does **not** also carry an API-level bump. *(Designer's call.)*

**Starting it:**
- App opened on the phone or in the car (as today).
- Widget placed (`GlanceAppWidgetReceiver.onEnabled`/`onUpdate`) — **must be verified on a device**;
  if Android refuses the start, the widget shows "Tap to start".
- Tap on the widget (allowed exemption) — starts the service if it is not running.
- `BOOT_COMPLETED`, if a widget is placed or the setting is on — **must be verified on a device**
  for `specialUse` on Android 15+.
- `MY_PACKAGE_REPLACED` (after an app update), under the same condition — **verify on a device**.
- Opening the phone app, if a widget is placed or the setting is on (today the phone app does not
  start the service).
- **If a background start is refused** and no widget is placed (setting-only users), post a
  notification "Automatic start paused — tap to resume"; tapping a notification is an allowed
  start exemption. Widget users get "Tap to start" on the widget instead. *(Designer's call.)*
- Turning the setting on.

**Ongoing notification:** stays silent (`IMPORTANCE_LOW`, no badge); its text must fit the new
reasons (currently it describes monitoring during a drive).

### 5.3 Refresh interval per profile

- The global setting "Refresh interval" on the settings screen is **removed**.
- Every profile gets a field *Refresh interval*: **Automatic** (default) or **Fixed** with the same
  choices and the same 30 s minimum as today's picker.
- The profile edit screen shows what automatic detection found ("Automatic – detected: 1 min").
- **Automatic:** median of the gaps between the profile's most recent readings, clamped to
  **1–5 min**. A multi-hour outage barely moves the median, and the 5-minute cap guarantees that
  data resuming after an outage shows up within 5 minutes.
- **Fixed:** applied exactly as set, without clamping (as today).
- Storage: new optional field in `NightscoutProfileJson` (absent/`null` = automatic), as was done for
  `alertsEnabled`.
- **Migration:** if the stored global value is the default (60 s) → all profiles "Automatic"; if the
  user changed it → that value as "Fixed" in every profile. The global key is then deleted.
- Applies everywhere the global interval is used today: `GlucoseMonitorService`, the fallback loop in
  `AutoSugarSession`, and `GlucoseScreen` (car screen polling of the active profile).
- The graph redraw is measured on reading timestamps, so faster polling alone never causes extra
  redraws; see §5.1 for the redraw rule itself.

### 5.4 Settings

- New switch on the settings screen: *"Start automatically when Android Auto connects"* with a short
  explanation that it keeps a silent notification on the phone. Default: off.
- The refresh-interval section moves into the profile edit screen (§5.3).

### 5.5 Documentation

- **New ADR 004** recording: the switch to an always-on `specialUse` service and its start
  conditions, why `dataSync`/`connectedDevice`/WorkManager/exact alarms were rejected, and the
  alerts-only-in-the-car rule. It supersedes the lifetime part of ADR 003.
- ADR 001 has already been corrected (split-screen and background claims).
- CHANGELOG, README feature list, Play "What's new" texts (all locales) at release time.

## 6. Open points to verify on a device before relying on them

1. Can the service be started from the widget being placed? (Fallback: "Tap to start".)
2. Can a `specialUse` service be started from `BOOT_COMPLETED` on Android 15+?
3. Can the service be started from `MY_PACKAGE_REPLACED`?
4. Does polling continue while Android Auto is connected and the phone screen is off (no wake lock)?
5. Does a widget tap in Android Auto reach the app so that `CarPendingIntent.getCarApp` brings the
   car app to the front?
6. How Android Auto renders the widget once available (size, refresh, images) — may require turning
   off the image switches of §5.1.

## 7. Left to the builder

- Glance version and how the latest reading is handed to the widget (Glance state vs. DataStore).
- How the polling loop schedules per-profile intervals (e.g. per-profile coroutine, or aiming the
  next poll at "last reading + detected cadence + small offset").
- How many recent readings feed the median, and the interval used until enough readings exist.
- Exact widget dimensions/breakpoints within the Tier 2 requirements; exact wording of the new
  strings (English first, then all locales).
- Test strategy: unit tests for cadence detection, migration and serializer; Glance layouts on the
  phone. Widgets cannot be tested in the DHU until Google ships car widget support.

## 8. Calls made by the designer (please check)

Settled while answering the builder check, not discussed with the product owner:

1. Widget shows the reading's clock time next to its age (§5.1).
2. 15-min WorkManager safety-net redraw while a widget is placed (§5.1).
3. ~~Widget tap never opens the phone app~~ → replaced by the product owner's decision: car app to
   the front when Android Auto is connected, otherwise start/refresh (§5.1).
4. At home the service pauses while the screen is off and refreshes on screen-on (§5.2).
5. ~~Widget users get car alerts without opening the car app~~ → confirmed by the product owner,
   see the table in §5.2.
6. Setting-only users get a "tap to resume" notification when a background start is refused; the
   service is also restarted after app updates (§5.2).
7. Build-time fallback to today's `dataSync` behaviour if Play rejects `specialUse`; the widget ships
   without an API-level bump in the same release (§5.2).
8. The widget graph fetches a 3-hour time window instead of a fixed reading count (§5.1).
9. Migration of the global refresh interval: 60 s → Automatic, anything else → Fixed (§5.3).
10. "Detected: …" shown in the profile edit screen (§5.3).
11. Profile icon and graph each behind a code switch, default on (§5.1).

Product owner's decisions taken after the builder check: tap behaviour (§5.1), alert table (§5.2),
graph redrawn per reading with the 5-minute brake kept behind a shared switch, default off (§5.1).
