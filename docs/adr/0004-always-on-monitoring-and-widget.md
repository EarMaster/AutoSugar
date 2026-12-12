# ADR 004: Always-On Monitoring for the Widget and Android Auto

## Status
Accepted — supersedes the lifetime part of ADR 003 (the service no longer lives only for a drive).

## Context
AutoSugar runs full screen in Android Auto; it cannot sit beside the map (see the correction in
ADR 001). Google announced at I/O 2026 that Android Auto will show the phone's home-screen widgets
next to the map. A Glance widget therefore becomes the way to keep the reading visible while
navigating — see `docs/superpowers/specs/2026-12-10-android-auto-widget-design.md`.

A widget only changes when something pushes an update. Android's own mechanisms are too slow for
glucose: `updatePeriodMillis` at most every 30 minutes, WorkManager periodic work every 15. And
there is no broadcast that wakes a sleeping app when Android Auto connects; the only way to notice
it is a running process observing `CarConnection`. Both needs lead to a foreground service that may
run outside a drive — which ADR 003's `dataSync` type cannot be: on Android 15+ it is capped at six
hours per 24 hours and may not start from `BOOT_COMPLETED`.

Options weighed:

* **`specialUse` foreground service** — no time cap; needs a `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`
  declaration and a Play Console justification. Costs a permanent, silent notification while it runs.
* **`connectedDevice`** — requires Bluetooth/Wi-Fi/NFC/… permissions AutoSugar does not use;
  declaring them to pass the gate would be a false declaration (as in ADR 003). Rejected.
* **WorkManager only** — no notification, but up to 15 minutes stale and cannot detect Android Auto
  connecting. Rejected.
* **Exact alarms every 1–5 min** — `USE_EXACT_ALARM` is restricted by Play to alarm and calendar
  apps, Doze limits them to roughly every nine minutes, and they still cannot detect the car.
  Rejected.

## Decision
1. **`GlucoseMonitorService` becomes `specialUse` on Android 14+** (`dataSync` below, where that type
   has no limits). Its behaviour is decided by the pure function `pollMode()` in `MonitorPolicy.kt`.
2. **It runs while a widget is placed, or while the new setting *Start automatically when Android
   Auto connects* is on, or — as before — while Android Auto is connected after the car app was
   opened.** Otherwise it stops itself, so users with neither widget nor setting see no change.
3. **Alerts fire only while Android Auto is connected**, for any of those reasons:

   | Widget placed | Setting on | Alerts while Android Auto is connected |
   |---|---|---|
   | yes | no | yes, automatically |
   | yes | yes | yes, automatically |
   | no | yes | yes, automatically |
   | no | no | only after the car app was opened (as before) |

   At home the user's CGM app is responsible for alarms.
4. **At home it polls only while the screen is on**, and fetches immediately on screen-on/unlock;
   with the screen off it only waits. No wake lock, no alarms.
5. **Every profile is polled at its own interval** — fixed, or *Automatic* (median gap of its recent
   readings, clamped to 1–5 minutes).
6. **Starts:** opening the phone or car app, placing a widget, tapping the widget, turning the
   setting on, `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`. A refused background start shows
   "Tap to start" on the widget, or — without a widget — a "tap to resume" notification.
7. **Fallback:** `ALWAYS_ON_MONITORING_ENABLED = false` restores the ADR 003 behaviour (`dataSync`,
   car only) if Play rejects the `specialUse` justification. Widget, per-profile intervals and the
   persisted active profile keep working; the widget then updates during drives only.

## Consequences
* **Pros:** the reading stays next to the map once Android Auto shows widgets; alerts start without
  opening the car app for widget and setting users; the phone widget is fresh whenever it is looked at.
* **Cons:** a permanent, silent notification while a widget is placed or the setting is on; a Play
  Console `specialUse` justification; more battery use at home than before (polling while the
  screen is on).
* **Unverified until tested on a device:** starting the service from widget placement,
  `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`; polling with the screen off while Android Auto is
  connected. See `TESTING.md`.
* **Not built:** a widget tap bringing the car app to the front while Android Auto is connected.
  `CarPendingIntent.getCarApp` only works for actions the Android Auto host fires from a car
  notification (it requires a host-supplied binder extra), never for an intent the app sends
  itself. Until another mechanism exists, a tap starts or refreshes monitoring everywhere.
