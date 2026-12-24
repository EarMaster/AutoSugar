# Changelog

All notable changes to this project will be documented in this file.
Format based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [Unreleased]

### Changed

- The release bundle carries native debug symbols, so Google Play can make crash reports from native code readable

## [1.3.3] - 2026-12-22

### Changed

- The release build also removes unused resources, which makes the app smaller

### Fixed

- Phone screens keep clear of the camera cutout and side navigation bar in landscape, and the source editor scrolls above the keyboard
- System bars are styled without the window APIs that Android 15 deprecated and Google Play flags

## [1.3.2] - 2026-12-21

### Fixed

- The menu of the *Active source* row opens under the current source you tapped, not at the left edge of the screen

## [1.3.1] - 2026-12-14

### Added

- Choose the active source in the phone app's settings; the widget and the car app follow it

## [1.3.0] - 2026-12-12

### Added

- Funding links (Liberapay and Buy Me a Coffee) on the repository's Sponsor button
- Docs: design for a glucose home-screen widget that Android Auto will show next to the map once Google ships widget support
- Home-screen widget showing the last active profile's reading, built so Android Auto can show it next to the map once Google enables phone widgets there; tapping it starts monitoring or fetches a fresh reading
- Setting "Start automatically when Android Auto connects", so alerts begin without opening AutoSugar in the car
- Refresh interval per profile, with an *Automatic* option that follows the sensor's own cadence

### Changed

- Monitoring now runs whenever a widget is placed or the auto-start setting is on (silent ongoing notification); alerts still fire only while Android Auto is connected
- The glucose graph is redrawn with every new reading instead of at most every five minutes
- The app-wide refresh interval moved into each profile; a value you changed is kept, the default becomes *Automatic*
- Docs: ADR 001 corrected — AutoSugar runs full screen in Android Auto and never beside the map, and the IoT category does not keep it active in the background

## [1.2.12] - 2026-09-30

### Changed

- New app icon (a live glucose curve drawn as a road) for the launcher, themed icons, the website and the README, and refreshed the Android Auto screenshots to show it

### Fixed

- Releases reach Google Play again. The deploy asked Play to hold each release for manual submission, a mode Play only accepts while the app has an open policy rejection; with that cleared, Play refused every upload. Releases are now sent for review automatically by default

## [1.2.11] - 2026-09-30

### Fixed

- The glucose screen no longer ends in "This task can't be done while driving" after a few minutes in the foreground. Android Auto allows an app only a handful of screen changes per task and counts an update as free only while the screen's titles stay the same, but the reading and its age were shown as titles, so every refresh used one up. The titles are now fixed labels ("Glucose", "Status") and the reading, delta and timestamps sit beneath them
- Switching sources on cars without tabs no longer uses up the same allowance, and no longer fails with three or four sources. The numbered source buttons changed the screen's title on every switch and were more buttons than that screen permits; sources are now switched through the "Switch source" list, as they already were for five or more

## [1.2.10] - 2026-09-12

### Fixed

- The graph has its time axis back. The labels sat flush against the bottom edge of the image, and the car screen crops the top and bottom of that image to fit its own slot, so on most screens they were cut away entirely and the graph showed no times at all. They now sit far enough inside the image to survive the crop
- The graph no longer falls behind the reading beside it. How often it may be redrawn was measured from when the last image happened to be drawn rather than from the readings themselves, and since a refresh can notice a reading up to a minute after it arrived, every redraw pushed the next one further past the interval — holding readings back for an extra refresh and sometimes skipping one outright. It now follows the readings' own timestamps, so each reading a sensor sends reaches the graph

## [1.2.9] - 2026-09-12

### Removed

- The trend arrow image beside the reading is gone. The Android for Cars guidelines permit a single static image for content context on the car screen, and the arrow was a second image alongside the graph — Google Play rejected version code 11 on that basis. The graph is now the only image on the screen at any time, and it sits in the background image slot the guideline designates for exactly that purpose. Which way the glucose is going still reads from the delta beside the reading and from the graph itself

### Changed

- The graph no longer labels individual readings with value bubbles, so it shows the shape of the last three hours rather than a row of numbers to read while driving. The reading, the delta, the trend line and its colours, the target range band and the time and value axes are all unchanged
- The graph is now held as one fixed image for five minutes at a time and is never animated or continuously updated, in the way album art stays put for the length of a track. It used to be redrawn whenever new readings arrived, which for sources that upload faster than sensor cadence could mean once a minute. The reading, the delta and the timestamps beside the graph are text and still update as soon as new data arrives, so nothing about how quickly a new value reaches the screen has changed

## [1.2.8] - 2026-09-08

### Removed

- The "trending high/low" notifications are gone. They projected a reading 15 minutes ahead from a number AutoSugar derived itself, and nothing in the Nightscout payload carries a prediction — forecasting glucose is not something a display for Nightscout data should be doing. The trend arrow and delta on the car screen come from Nightscout and are unchanged

### Added

- Switching a source's notifications on now opens a short explainer first: where the thresholds come from, that the graph only joins real readings with straight lines and forecasts nothing, that stale readings are skipped and repeats are limited, and that AutoSugar is a display for Nightscout data rather than a medical device. The notification permission is requested after it, which is also the order Android recommends
- Testing a connection now warns when that Nightscout instance defines no glucose thresholds, so it is clear up front that no notifications can be sent for the source

### Changed

- Notifications now fire only on thresholds the source's own Nightscout reports. Where it reports none, AutoSugar used to substitute 70/180 — values it picked itself — and notify on those; it now stays quiet instead. The graph still falls back to a display range so it always has a scale to draw

## [1.2.7] - 2026-09-06

### Added

- Sources can now be switched off individually. The switch on each card in the source list enables or disables the source itself: a disabled source keeps its configuration on the phone but disappears from the car entirely and is no longer polled
- The source list marks every source whose alerts are on with a small bell, so the alert state stays visible now that it is set in the source's own screen

### Changed

- The switch in the source list no longer toggles glucose alerts. Alerts are set per source in that source's screen, which is also where the notification permission is requested
- The app now compiles against and targets Android 17 (API level 37), ahead of Google Play's compliance deadline rather than at it

### Fixed

- Turning alerts on from the source list now asks for notification permission, as the edit screen already did — a profile switched on there could previously never deliver anything, with nothing in the UI saying so
- Settings now shows a warning when a profile has alerts enabled but notifications are switched off for AutoSugar or its alert channel is blocked, with a button straight to the system settings. This covers permission that is denied for good (which can no longer be prompted for) and permission Android revokes on its own after months of not opening the app
- Glucose alerts now fire while AutoSugar is in the background and Android Auto is connected — the case they exist for. Alert polling used to run on the car session's lifecycle, which the host tears down as soon as another car app takes the screen, so alerts only ever appeared while the driver could already see the reading. It now runs in a foreground service tied to the car connection instead, and stops when Android Auto disconnects

## [1.2.6] - 2026-08-27

### Fixed

- Initial setup is no longer reachable from the car screen while driving, which Google Play rejected 1.2.5 for: the unconfigured screen now states only that setup is unavailable while driving, and the phone-setup instructions sit behind a `ParkedOnlyOnClickListener` and a parked-only `LongMessageTemplate` that Android Auto refuses to render in motion
- The source list now clamps to the host's content limit instead of adding one row per profile, which the host would reject outright once exceeded
- Moving between the loading, not-set-up, and glucose screens no longer grows the screen stack every time the last source is deleted and re-added

## [1.2.5] - 2026-07-25

### Added

- Alert-enabled profiles are now monitored in the background for as long as Android Auto is connected, not only the profile currently shown on screen; a profile that has alerts enabled but isn't the active tab now still gets checked and can still alert

### Fixed

- Closed a narrow race where switching profiles right as an in-flight fetch for the previous profile resolved could show that profile's reading (and fire its alert) under the new profile's name; the fetch-generation guard is now bumped synchronously the moment a switch starts instead of only once the new fetch's coroutine runs
- Glucose alerts now appear on the Android Auto car screen instead of only the phone's notification tray: notifications are posted through `CarNotificationManager` and the app now declares the `notification` capability it requires

## [1.2.4] - 2026-07-23

### Security

- The Nightscout API token is now redacted from debug HTTP logs, so it can no longer leak into logcat or a captured bug report even when HTTP logging is enabled

### Performance

- Trend-arrow and numbered-profile icons on the Android Auto screen are now cached instead of re-rendered on the main thread on every template rebuild

### Fixed

- Removed unused string resources across all locales, and a local `assembleRelease` without signing environment variables now produces an unsigned build instead of failing with a cryptic keystore error
- A reading exactly at the low/high threshold now triggers an alert (boundaries are inclusive); predictive alerts fire only while the reading is still strictly inside the range
- The "Test Connection" button is now enabled only for a valid URL (matching the Save button), avoiding an opaque error when testing a malformed URL
- Reordering profiles no longer writes to storage when the order did not actually change
- Android Auto now returns to the no-profiles screen when the last profile is deleted, and falls back to a valid profile if the active one was removed or points at a since-deleted profile
- Added a dark (`-night`) app theme so the phone UI's window background and system bars follow the system dark mode instead of flashing white on launch
- The `dateIso` field now holds a real ISO-8601 timestamp when the entry has no dateString, instead of the raw epoch-millis digits
- mmol/L conversion now uses the exact glucose factor (18.0156) via a shared constant, and near-zero deltas no longer render as "-0"/"-0.0"
- Predictive (trending high/low) alerts now scale the 15-minute projection to the source's actual reading cadence instead of assuming 5-minute intervals, reducing false/missed predictions for 1- or 15-minute sources
- The history graph no longer renders blank/garbled when the target range collapses to a single value (division-by-zero guard), and swapped target bounds from the server are normalised instead of inverting the band
- Denying the notification permission when enabling alerts now turns the alerts toggle back off, instead of leaving it on while alerts silently never fire
- The "token has write permissions" warning now works: the Nightscout `authorized` object was modelled as an integer bitmask that never matched the real response, so over-privileged tokens were never flagged. It now parses the actual Shiro permission strings (`permissionGroups`)
- The connection test success and failure messages now use the existing translated string resources instead of a hard-coded English "BG:"/raw error, so they appear in the app's language
- The profile URL validator no longer rejects dot-less hosts, so `https://localhost`, internal DNS names, and IPv6 literals — the documented LAN/VPN self-hosting scenario — can now be saved
- The refresh interval is now clamped to a minimum of 30 seconds when read or written, preventing a stored 0/negative value from causing a tight, server-hammering fetch loop
- Concurrent profile edits (e.g. toggling an alert while another change is saving) can no longer clobber each other; profile add/remove/alert-toggle now apply atomically within a single storage transaction
- The history graph's line, dots, and value pins are now coloured using the profile's own low/high alert thresholds instead of hard-coded 70/180, so the at-a-glance colour matches when an alert would actually fire
- The graph is now redrawn when a reading's value changes for an existing timestamp (e.g. a backfilled correction), not only when timestamps change
- Non-sgv Nightscout records (calibration/meter-BG entries) in the feed no longer break history/current-reading loading; such records are now skipped instead of failing the whole response
- CI, release, and CodeQL workflows now run on JDK 21 to match the project's Java 21 source/target level; previously they provisioned JDK 17, which cannot compile the app
- Glucose readings that are stale (older than 12 minutes) are now labelled as stale in Android Auto even when the network fetch itself succeeded, and no longer trigger high/low/predicted alerts — acting on outdated CGM data is worse than not alerting
- Switching between profiles can no longer momentarily display one profile's glucose data under another profile's name; an in-flight fetch that has been superseded now discards its results
- Glucose alerts are now tracked per profile: one profile's recent alert no longer suppresses a genuine alert for another, each profile's alerts use distinct notification IDs so they no longer replace each other, and the notification now names the profile it is about
- A single corrupt, legacy, or truncated stored profile no longer makes the entire profile list inaccessible: an unknown glucose-unit value falls back to mg/dL, and malformed profile JSON falls back to an empty list instead of crashing every screen

## [1.2.3] - 2026-07-23

### Security

- Profile credentials (Nightscout API tokens) are now excluded from Android backup so they are no longer included in cloud/adb backups
- Android Auto host validation now restricts to Google's known Auto/Automotive hosts in release builds instead of accepting any host
- Cleartext HTTP is now explicitly permitted via a network security config for self-hosted Nightscout instances reached over a VPN/LAN without TLS; the profile editor warns when an `http://` URL is entered

### Fixed

- Duplicate glucose screens no longer get pushed onto the navigation stack when profiles change while a screen is covered by another
- mmol/L values and graph time labels now render consistently regardless of device locale
- Threshold fetch no longer fails entirely when target-range values are missing from the Nightscout status response; sensible defaults are used instead
- mg/dL delta display now rounds instead of truncating, matching the main reading
- Release workflow no longer breaks when changelog notes contain an apostrophe (shell quoting fix)

### Changed

- `NightscoutApiFactory`'s per-host API client cache is now thread-safe

## [1.2.2] - 2026-07-22

### Fixed

- Nightscout entries with a fractional `sgv` (e.g. from Juggluco/Libre 2 sources, which don't round the value) no longer crash JSON parsing; `sgv` is now handled as a `Double` throughout and rounded for mg/dL display (#13)
- Nightscout `settings.thresholds` (bgLow/bgHigh/bgTargetBottom/bgTargetTop) with fractional values no longer crash JSON parsing; values are now parsed as `Double` and rounded to the nearest mg/dL (#13)

## [1.2.1] - 2026-07-22

### Changed

- Updated to the latest Android SDK version (API 36)
- Updated toolchain: Kotlin 2.1.10, Hilt 2.60.1, Gradle Plugin 9.1.1
- Added edge-to-edge support for mobile settings and profile edit screens

### Fixed

- Google Play release notes: shortened v1.2.0 what's new text in all 11 languages to stay under 500-character limit (was 672 chars in Arabic)
- Release command: updated `release.md` to specify max 300 characters for English whatsnew text to ensure translations remain under 500-character GitHub limit

## [1.2.0] - 2026-04-01

### Added

- Instrumented tests (androidTest) for Car app screens: LoadingScreenTest, NoProfilesScreenTest, SourceSelectScreenTest verify correct template types and UI elements
- Unit tests for GlucoseAlertManager (notification IDs, value formatting, predictive alerts, security exception handling)
- Unit tests for SettingsViewModel (profiles/refreshInterval StateFlows, alerts/order/interval updates)
- Unit tests for ProfileEditViewModel (profile loading, connection testing, save/delete operations)
- Google Play: localized "what's new" text for all 11 supported languages (es-ES, fr-FR, it-IT, nl-NL, pt-PT, ja-JP, zh-CN, hi-IN, ar) for both v1.0.0 and v1.1.0

### Changed

- Google Play deployment: changed default release track from beta to internal
- Dependencies: bumped hilt 2.52→2.57, coroutines 1.9→1.10.2, datastore 1.1.1→1.2.1, mockk 1.13.12→1.14.7
- CI: release and deploy workflows now upload native debug symbols to Google Play
- Refactored GlucoseScreen: extracted graph and trend-arrow rendering into GlucoseGraphRenderer (GlucoseScreen reduced from 568 to 316 lines)
- Glucose history graph is now cached per data snapshot; re-rendered only when readings change
- Network errors now show stale cached data (⚠️ indicator) with retry action instead of blank error pane

### Fixed

- Glucose unit conversions now use US locale (3.5 mmol/L, not 3,5 for German devices)
- Unit tests: JVM tests now return default values for unmocked Android framework APIs
- Google Play warning about missing native debug symbols for crash and ANR analysis
- CI: artifact retention now explicitly set to 14 days (was defaulting to 90 days)
- CI: google-play.yml workflow now uses correct default track (internal, not beta) for automatic releases
- CI: google-play.yml now dynamically discovers localized "what's new" files by version, supporting all locales
- Car app: removed blocking call (runBlocking) from session initialization to prevent thread stalls
- Build: lint errors now cause build failure (previously only warned)

## [1.1.0] - 2026-04-01

### Added
- API token permission detection and read-only security warning in profile configuration
- CodeQL security analysis workflow (runs on push/PR to main and develop, weekly schedule)
- Website: favicon using logo SVG
- Website: lightbox for screenshots (GLightbox, keyboard/swipe nav)
- CI: new google-play.yml workflow for independent Google Play deployments

### Changed
- Website: use SVG logo (right-aligned), reorder screenshots by context
- Website: fix duplicate nav items, add logo, auto dark mode, move screenshots under Configuration section
- Removed `context: fork` from commit and release command frontmatter
- CI: split release workflow into build (release.yml) and deployment (google-play.yml) stages
- CI: build artifacts now include app name, version, and commit SHA (e.g. autosugar-v1.0.0-c749008.apk)
- CI: GitHub releases now include both APK and AAB files
- CI: google-play.yml now triggered automatically from release.yml via workflow_call (no longer needs release: event)
- CI: CodeQL runs only on PRs and weekly schedule (removed redundant push trigger)
- CI: main CI workflow now runs only on PRs (removed redundant push trigger)
- Claude commands: commit and release commands now explicitly use haiku model for faster execution
- Release command now automatically asks for push confirmation instead of leaving it to manual execution
- Commit command now uses `git fetch --no-tags origin && git rebase @{u}` for syncing with remote (avoids tag conflicts)
- Release process: what's new text for Google Play now stored in `docs/whatsnew/` per version instead of in GitHub release notes

### Fixed
- Website: GLightbox not loading; fix by overriding head.html (custom-head.html unsupported in Minima 2.5.x)
- Website: footer showed site title twice; now shows title + description once each
- Website: Android Auto screenshots now always display side-by-side
- Website: logo 404 (SVG was untracked); replace PNG with SVG
- Website: screenshots now appear directly under their respective Features and Configuration section headings
- Release signing keystore path now resolved relative to project root via `rootProject.file()`

## [1.0.0] - 2026-03-31

### Added
- Android Auto app for monitoring Nightscout CGM blood glucose data while driving
- Multi-profile support: monitor multiple Nightscout sources simultaneously with configurable tab icons and per-profile settings
- Car UI: current glucose value, trend arrow, delta, reading age, and 3-hour history graph with target range band
- Glucose alerts: high/low notifications with 15-minute cooldown and predictive alerts based on 15-min linear extrapolation
- Configurable auto-refresh interval (30 s, 1 min, 2 min, 5 min)
- Profile icon picker with male, female, boy, girl, baby, elderly man, and elderly woman variants
- Monochrome adaptive icon for Android 13+ themed icon support
- App UI translated into English, German, Spanish, French, Dutch, Italian, Portuguese, Arabic, Japanese, Chinese (Simplified), and Hindi
- Unit tests for GlucoseEntry display logic, ProfileSerializer JSON round-trip, and NightscoutRepository
- GitHub Actions CI workflow (Build, Unit Tests, Lint) and release workflow with signed APK and AAB artifacts
- Dedicated installation page and configuration guide on the project website

### Fixed
- App not appearing in Android Auto launcher (missing `com.google.android.gms.car.application` meta-data)
- Glucose unit labels now correctly shown as `mg/dL` / `mmol/L`
