# ADR 001: Architecture, Category, and Multi-Source Strategy

## Status
Accepted — rationale for decision 1 corrected on 2026-12-10 (see *Correction* below)

## Context
The user requires a solution to monitor blood glucose levels via Android Auto. The solution must support a variable number of sources (1 to N) and be available in multiple languages (starting with English and German). The app is distributed via the Google Play Store. Sideloading from GitHub Releases remains supported for development and testing purposes.

## Decision
1.  **App Category:** We will use the IoT category (`androidx.car.app.category.IOT`). ~~This allows the app to stay active in the background and coexist with Google Maps in split-screen layouts.~~ *(Both claims were wrong — see Correction.)*
2.  **Multilingual Support:** All UI elements will be decoupled from code using standard Android String resources.
3.  **Source Management:**
    * The app will store an array of "Profiles."
    * In the Car UI, if multiple profiles exist, an `ActionStrip` or a `ListTemplate` will be used for selection.
    * If only one profile exists, the app defaults to that source immediately.
4.  **UI Library:** We use the `androidx.car.app` library to ensure distraction-free driving compliance, utilizing `PaneTemplate` for primary data display.

## Consequences
* **Pros:** Scalable for families with multiple T1D members; ~~compliant with Android Auto's "Coolwalk" multi-tasking;~~ easier for international users.
* **Cons:** UI complexity increases as the number of sources grows (templates have limits on button counts).

## Correction (2026-12-10)
The rationale given for decision 1 does not hold. The category choice itself stands — the app is
still published as an IoT app — but the two benefits it was supposed to bring do not exist:

* **No split-screen next to Maps.** Android Auto's split-screen layout (Coolwalk) pairs the
  navigation app with the media app, plus small notification and suggestion cards. Templated apps
  built with the Car App Library — IoT included — open full screen only. This matches what the
  maintainer sees in their own car: AutoSugar never appears beside the map. No official Google page
  states the rule outright; the evidence is the observed behaviour, third-party descriptions of the
  Coolwalk layout, and the absence of any category option for a split-screen card.
* **No background activity from the category.** The host stops a templated app's `Session` once
  another app takes the screen; ADR 003 records this and moved alert polling into a foreground
  service for that reason.

What actually reaches the driver while the map is on screen today is notifications: since ADR 003,
glucose alerts are posted as car notifications that the host shows over the map. The other route is
Android Auto's upcoming support for phone home-screen widgets (announced at Google I/O 2026), which
is being designed as a separate feature.
