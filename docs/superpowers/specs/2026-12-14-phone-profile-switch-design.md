# Design: Switching the active profile on the phone

*Date: 2026-12-14 · Status: draft for approval · Target release: 1.4.0*

## Intent

The glucose widget (1.3.0) shows the **active profile**. That profile is chosen only in the car
app. A user who keeps the widget on the phone's home screen and follows more than one source,
such as two children, has no way to change which one the widget shows.

## Goals, non-goals, anti-goals

- **Goal:** the active profile can be changed in the phone app, in two taps, from one fixed place.
- **Goal:** one active profile for phone, widget and car. Changing it anywhere changes it everywhere.
- **Non-goal:** a profile switcher on the widget itself. In the car the widget must offer nothing
  to operate while driving.
- **Non-goal:** a separate profile per widget.
- **Anti-goal:** a busier profile list. The profile cards stay exactly as they are.

## Approaches

1. **One active profile, chosen in a selector row above the list (picked).** Visible at a glance,
   two taps, the list unchanged. Costs one row in the settings screen.
2. **One active profile, chosen in the profile's edit screen.** List unchanged, but switching takes
   open, tap, back, and the list never shows which profile is active.
3. **One active profile, a radio button on each card.** Two taps, visible, but makes the list
   noticeably busier. Rejected by the product owner for that reason.
4. **A fixed profile per widget, set when it is placed.** Allows two widgets side by side, but the
   widget in the car would no longer follow the profile chosen there, which is what the widget is
   for. Rejected.

## The design

The settings screen gets a row directly below the auto-start switch, followed by a divider:

```
Start automatically with Android Auto        [Off]
─────────────────────────────────────────────────
Active source                       Lena  ▾
─────────────────────────────────────────────────
[icon] Lena  🔔                             [On]
[icon] Max                                  [On]
```

- Tapping the row opens a menu of the **enabled** profiles (icon and name). Choosing one makes it
  the active profile.
- The row shows the profile that the car and the widget use: the stored active profile if it is
  enabled, otherwise the first enabled profile, the same rule as
  `NightscoutRepository.resolveActiveProfile()`.
- The row and its divider appear only with **two or more enabled profiles**. With one, there is
  nothing to choose.
- Choosing a profile calls `NightscoutRepository.setActiveProfile()`. The widget redraws and
  fetches for the new profile through the existing path in the monitor service, which already
  reacts to active-profile changes.
- **The car app follows.** If the car app's glucose screen is open, it switches to the new profile
  as if it had been chosen in the car. Today it only reads the active profile when it starts.
- New string `label_active_source` ("Active source") in all 11 locales. The phone app calls
  profiles "sources" (`btn_add_profile` is "Add Source"), so the row follows that word.

## Constraints

- The drag-to-reorder code counts the rows above the profile cards (`HEADER_COUNT` in
  `SettingsScreen.kt`). The new row and divider are conditional, so that count must follow them,
  as it already does for the alerts-blocked banner.
- A switch from outside the car must take the same path as a switch inside it (`switchTo` in
  `GlucoseScreen`), so in-flight fetches for the old profile are discarded.

## Left to the builder

- The menu component (a Material 3 dropdown is the expected choice).
- Unit tests: the view model's resolved active profile (stored, fallback to the first enabled,
  disabled profiles ignored, row hidden below two enabled profiles) and the switch call.
- Whether the car follow can be unit-tested; if not, add a device check to `TESTING.md`.
