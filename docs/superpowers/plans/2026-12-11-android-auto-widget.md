# Glucose Widget & Always-On Monitoring Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Jetpack Glance home-screen widget (shown by Android Auto next to the map once Google ships widget support) that displays the last active profile's reading, fed by an always-on monitoring service, plus per-profile refresh intervals with automatic cadence detection.

**Architecture:** `GlucoseMonitorService` becomes a `specialUse` foreground service whose lifetime is decided by a pure `MonitorPolicy` (widget placed / auto-start setting / car connected / session). It polls each profile at its own interval (`RefreshCadence`), writes the active profile's latest reading into `WidgetSnapshotStore`, and pushes a Glance update. The widget renders from a pure `widgetUiState(...)` function, so all visible logic is unit-tested on the JVM.

**Tech Stack:** Kotlin 2.1.10, Hilt, DataStore Preferences, Moshi, Car App Library 1.4.0, Jetpack Glance (`glance-appwidget`, `glance-material3`), WorkManager (pulled in by Glance), JUnit 4 + MockK + coroutines-test.

**Spec:** `docs/superpowers/specs/2026-12-10-android-auto-widget-design.md` — read it before starting any task.

## Global Constraints

- Glance only for the widget: `Text`, `Row`/`Column`/`Box`, `Image`, `GlanceTheme`; no hand-built `RemoteViews`.
- Glance: latest **stable** `androidx.glance:glance-appwidget` + `glance-material3` (check the Jetpack release page at build time; add to `gradle/libs.versions.toml` as `glance`).
- minSdk 26, compileSdk/targetSdk 37 — unchanged. Do **not** bump the API level in this work (spec §5.2: widget ships without an API bump).
- Every new user-visible string goes into all 11 locales: `values`, `values-ar`, `-de`, `-es`, `-fr`, `-hi`, `-it`, `-ja`, `-nl`, `-pt`, `-zh`. English first, then translate.
- Stale threshold: **12 min** (`12 * 60_000L`), same as `GlucoseScreen` and `BackgroundAlertMonitor`.
- Automatic cadence clamped to **60–300 s**; fixed intervals keep the existing choices **30 / 60 / 120 / 300 s** and are never clamped.
- Alerts only while Android Auto is connected (spec §2, §5.2 table).
- The widget never opens a phone screen (`MainActivity`) — ADR 002, IT-1/VI-1.
- No interpretation of data: thresholds and values come from Nightscout only (`BackgroundAlertMonitor` rule).
- Branch: work on `develop` (AGENTS.md). Commit per task with conventional messages ending in `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Verification baseline after every task: `./gradlew testDebugUnitTest` green; after Tasks 8, 10, 12 also `./gradlew assembleDebug lintDebug`.

## Review Focus

1. **Active profile deleted or disabled while the widget shows it** → the widget switches to the first enabled profile at its next update, never shows the removed profile. *(Test in Task 1.)*
2. **Nightscout unreachable / returns nothing while a widget is placed** → widget keeps the last snapshot and turns stale after 12 min; it never goes blank or shows an error string as the value. *(Test in Task 7.)*
3. **mmol/L profile** → widget value and delta use mmol formatting (`displayValue`/`displayDelta`), not mg/dL. *(Test in Task 7.)*
4. **Readings with duplicate or out-of-order timestamps, or a multi-hour gap** → detected cadence stays within 60–300 s and is not distorted by the gap. *(Test in Task 2.)*
5. **Service restarted by the system (`START_STICKY`, null intent) with no widget and setting off and no car** → it stops itself instead of running with a notification for nothing. *(Test in Task 9 via `MonitorPolicy`.)*

---

### Task 1: Persist the active profile

**Files:**
- Modify: `app/src/main/java/de/autosugar/data/storage/AppPreferencesDataStore.kt`
- Modify: `app/src/main/java/de/autosugar/data/repository/NightscoutRepository.kt:35-40,167-186`
- Modify: `app/src/main/java/de/autosugar/car/LoadingScreen.kt:21-37`, `car/GlucoseScreen.kt:389-408`, `car/NoProfilesScreen.kt:36`
- Test: `app/src/test/java/de/autosugar/data/repository/NightscoutRepositoryTest.kt`

**Interfaces:**
- Produces:
  - `AppPreferencesDataStore.activeProfileId: Flow<String?>`, `suspend fun setActiveProfileId(id: String?)`
  - `NightscoutRepository(dataStore, apiFactory, appPrefs: AppPreferencesDataStore)` (new constructor param)
  - `suspend fun NightscoutRepository.setActiveProfile(id: String)` (now `suspend`, writes through to prefs)
  - `suspend fun NightscoutRepository.resolveActiveProfile(): NightscoutProfile?` — persisted id if it is among enabled profiles, else first enabled profile, else `null`
  - `activeProfileId: StateFlow<String?>` stays for in-process observers.

- [ ] **Step 1: Write failing tests** in `NightscoutRepositoryTest` (mock `AppPreferencesDataStore` with a `MutableStateFlow<String?>` behind `activeProfileId`):
  - `resolveActiveProfile returns the persisted profile when it is enabled`
  - `resolveActiveProfile falls back to the first enabled profile when the persisted one was deleted`
  - `resolveActiveProfile falls back when the persisted profile is disabled`
  - `resolveActiveProfile returns null when no profile is enabled`
  - `setActiveProfile persists the id` → `coVerify { appPrefs.setActiveProfileId("b") }`
  - `deleteProfile clears the persisted id when it was active` → `coVerify { appPrefs.setActiveProfileId(null) }`
  - Adapt the existing `setActiveProfile` / `deleteProfile` / `setProfileEnabled` tests to the suspend signature and new constructor.
- [ ] **Step 2: Run** `./gradlew testDebugUnitTest --tests "de.autosugar.data.repository.NightscoutRepositoryTest"` → FAIL (unresolved `resolveActiveProfile`).
- [ ] **Step 3: Implement** the prefs key `stringPreferencesKey("active_profile_id")`, the repository changes, and make `deleteProfile`/`setProfileEnabled` clear the persisted id too. Update callers: `LoadingScreen` uses `resolveActiveProfile()`; `GlucoseScreen.switchTo` and `NoProfilesScreen` call `setActiveProfile` inside `lifecycleScope.launch`.
- [ ] **Step 4: Run** the full unit tests → PASS.
- [ ] **Step 5: Commit** `feat(profiles): persist the last active profile`

---

### Task 2: Per-profile refresh interval model and cadence detection

**Files:**
- Modify: `app/src/main/java/de/autosugar/data/model/NightscoutProfile.kt`
- Create: `app/src/main/java/de/autosugar/data/model/RefreshCadence.kt`
- Modify: `app/src/main/java/de/autosugar/data/storage/ProfileSerializer.kt`
- Test: `app/src/test/java/de/autosugar/data/model/RefreshCadenceTest.kt`, `app/src/test/java/de/autosugar/data/storage/ProfileSerializerTest.kt`

**Interfaces:**
- Produces:
  - `NightscoutProfile.refreshIntervalSeconds: Int? = null` — `null` = Automatic, otherwise Fixed seconds.
  - `object RefreshCadence { const val MIN_AUTO_SECONDS = 60; const val MAX_AUTO_SECONDS = 300; const val SAMPLE_SIZE = 12; fun detectSeconds(readingTimesMs: List<Long>): Int?; fun effectiveSeconds(profile: NightscoutProfile, readingTimesMs: List<Long>): Int }`
  - `detectSeconds`: sort, take the newest `SAMPLE_SIZE` timestamps, gaps > 0 only; `null` if fewer than 2 gaps; else median gap in seconds clamped to 60–300.
  - `effectiveSeconds`: fixed value as-is; automatic → `detectSeconds(...) ?: MIN_AUTO_SECONDS`.
  - `NightscoutProfileJson.refreshIntervalSeconds: Int? = null`.

- [ ] **Step 1: Write failing tests** in `RefreshCadenceTest`:
  - `one-minute readings detect 60` (timestamps every 60 000 ms → 60)
  - `five-minute readings detect 300`
  - `a three-hour outage does not move the median` (11 five-minute gaps + one 3 h gap → 300)
  - `duplicate and unordered timestamps are ignored` (shuffled list with duplicates of a 60 s series → 60)
  - `faster than one minute clamps to 60` (30 s series → 60)
  - `fewer than three readings yields null`
  - `fixed interval is used unclamped` (`refreshIntervalSeconds = 30` → 30)
  - `automatic without enough readings uses 60`
  In `ProfileSerializerTest`: `round-trip preserves a fixed refresh interval`, `profiles stored before the field default to automatic` (JSON without the key → `null`).
- [ ] **Step 2: Run** `./gradlew testDebugUnitTest --tests "*RefreshCadenceTest" --tests "*ProfileSerializerTest"` → FAIL.
- [ ] **Step 3: Implement** the field, `RefreshCadence`, and serializer mapping.
- [ ] **Step 4: Run** the same tests → PASS.
- [ ] **Step 5: Commit** `feat(profiles): per-profile refresh interval with cadence detection`

---

### Task 3: Migrate the global interval and move the setting into the profile

**Files:**
- Create: `app/src/main/java/de/autosugar/data/storage/RefreshIntervalMigration.kt`
- Modify: `app/src/main/java/de/autosugar/data/storage/AppPreferencesDataStore.kt` (add legacy read/clear; `refreshIntervalSeconds` stays until Task 4 removes its last callers)
- Modify: `app/src/main/java/de/autosugar/AutoSugarApp.kt` (run migration once on start)
- Modify: `app/src/main/java/de/autosugar/ui/settings/SettingsScreen.kt:183-188,282-307`, `SettingsViewModel.kt` (remove interval)
- Modify: `app/src/main/java/de/autosugar/ui/settings/ProfileEditViewModel.kt`, `ProfileEditScreen.kt`
- Modify: `app/src/main/res/values*/strings.xml` (all 11)
- Test: `app/src/test/java/de/autosugar/data/storage/RefreshIntervalMigrationTest.kt`, `app/src/test/java/de/autosugar/ui/settings/ProfileEditViewModelTest.kt`, `SettingsViewModelTest.kt`

**Interfaces:**
- Consumes: `NightscoutProfile.refreshIntervalSeconds`, `RefreshCadence.detectSeconds` (Task 2).
- Produces:
  - `fun migrateRefreshInterval(profiles: List<NightscoutProfile>, legacySeconds: Int?): List<NightscoutProfile>` — `null` or `60` → profiles unchanged; anything else → every profile whose field is `null` gets `legacySeconds`.
  - `AppPreferencesDataStore.legacyRefreshIntervalSeconds(): Int?` (raw stored value, no default), `suspend fun clearLegacyRefreshInterval()`.
  - `class RefreshIntervalMigration @Inject constructor(profileStore: ProfileDataStore, appPrefs: AppPreferencesDataStore) { suspend fun run() }` — applies `migrateRefreshInterval` inside `ProfileDataStore.update`, then clears the legacy key. Idempotent.
  - `ProfileEditViewModel.refreshIntervalSeconds: MutableStateFlow<Int?>` (null = Automatic), `detectedIntervalSeconds: StateFlow<Int?>` (filled in `loadProfile` from `repository.getHistory(id, count = RefreshCadence.SAMPLE_SIZE)`).
  - Strings: `label_refresh_automatic` ("Automatic"), `label_refresh_detected` ("Automatic – detected: %1$s"), `label_refresh_fixed` ("Fixed"); keep `label_refresh_interval` and the four duration strings.

- [ ] **Step 1: Write failing tests**:
  - `RefreshIntervalMigrationTest`: `default 60 keeps everything automatic`, `no stored value keeps everything automatic`, `a changed value becomes fixed on every profile`, `a profile that already has a fixed value keeps it`.
  - `ProfileEditViewModelTest`: `save carries the fixed refresh interval`, `save keeps automatic as null`, `loadProfile exposes the detected interval` (history with 60 s spacing → 60).
  - `SettingsViewModelTest`: remove interval tests.
- [ ] **Step 2: Run** the three test classes → FAIL.
- [ ] **Step 3: Implement**. In `ProfileEditScreen` add a section under the alerts switch: radio "Automatic" (with detected value when known) and "Fixed" + the four `FilterChip`s (reuse the old options list, moved here). In `AutoSugarApp.onCreate` inject `RefreshIntervalMigration` and launch `run()` on an app-level `CoroutineScope(SupervisorJob() + Dispatchers.IO)`.
- [ ] **Step 4: Run** `./gradlew testDebugUnitTest assembleDebug` → green.
- [ ] **Step 5: Commit** `feat(settings): move refresh interval into each profile`

---

### Task 4: Per-profile polling in the car screen and session fallback; graph redraw switch

**Files:**
- Create: `app/src/main/java/de/autosugar/car/GraphRedrawPolicy.kt`
- Modify: `app/src/main/java/de/autosugar/car/GlucoseScreen.kt:43-58,135-145,348-370`
- Modify: `app/src/main/java/de/autosugar/car/GlucoseGraphRenderer.kt:58-133`
- Modify: `app/src/main/java/de/autosugar/car/AutoSugarSession.kt:38-50`, `car/GlucoseMonitorService.kt:135-147`
- Modify: `app/src/main/java/de/autosugar/data/model/RefreshCadence.kt`
- Modify: `app/src/main/java/de/autosugar/data/storage/AppPreferencesDataStore.kt` (remove `refreshIntervalSeconds`/`setRefreshInterval`)
- Test: `app/src/test/java/de/autosugar/car/GraphRedrawPolicyTest.kt`, `app/src/test/java/de/autosugar/data/model/RefreshCadenceTest.kt`

**Interfaces:**
- Consumes: `RefreshCadence.effectiveSeconds` (Task 2).
- Produces:
  - `GraphRedrawPolicy.kt`: `const val GRAPH_REDRAW_THROTTLE_ENABLED = false` with the risk comment from spec §5.1; `const val MIN_GRAPH_ADVANCE_MS = 4 * 60_000L + 30_000L` (moved from `GlucoseScreen`); `fun shouldRedrawGraph(renderedNewestMs: Long?, newestMs: Long, scaleChanged: Boolean, throttle: Boolean = GRAPH_REDRAW_THROTTLE_ENABLED): Boolean` — `true` if nothing rendered yet or scale changed; else `newestMs > renderedNewestMs` when not throttled, `newestMs - renderedNewestMs >= MIN_GRAPH_ADVANCE_MS` when throttled.
  - `internal fun glucoseGraphBitmap(entries, unit, bgTargetBottom, bgTargetTop, bgLow, bgHigh, width: Int = 600, height: Int = 400): Bitmap`; `glucoseGraphIcon(...)` wraps it.
  - `fun RefreshCadence.loopSeconds(profiles: List<NightscoutProfile>): Int` — for loops that check several profiles without per-profile history: minimum over `profile.refreshIntervalSeconds ?: MIN_AUTO_SECONDS`; empty list → `MIN_AUTO_SECONDS`.
  - `AutoSugarSession` fallback loop and (until Task 9 replaces it) the `GlucoseMonitorService` loop: `checkAll()` then `delay(loopSeconds(alertEnabledProfiles) * 1000L)`.

- [ ] **Step 1: Write failing tests** `GraphRedrawPolicyTest`:
  - `first render always draws`
  - `scale change always draws`
  - `unthrottled redraws on any newer reading` (+60 000 ms → true)
  - `unthrottled does not redraw without a newer reading` (same ms → false)
  - `throttled waits for MIN_GRAPH_ADVANCE_MS` (+60 000 → false, +270 000 → true)
  In `RefreshCadenceTest`: `loopSeconds takes the fastest profile` (fixed 120 + automatic → 60), `loopSeconds honours a fixed 30` (→ 30), `loopSeconds of no profiles is 60`.
- [ ] **Step 2: Run** `--tests "*GraphRedrawPolicyTest" --tests "*RefreshCadenceTest"` → FAIL.
- [ ] **Step 3: Implement**. `GlucoseScreen`: polling loop `fetch(); delay(RefreshCadence.effectiveSeconds(activeProfile, history.map { it.dateMs }) * 1000L)`, re-read the profile from `profiles` each iteration; graph uses `shouldRedrawGraph`. Remove `appPrefs.refreshIntervalSeconds` uses everywhere.
- [ ] **Step 4: Run** `./gradlew testDebugUnitTest assembleDebug` → PASS / BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** `feat(car): poll per profile and redraw the graph per reading`

---

### Task 5: History by time window

**Files:**
- Modify: `app/src/main/java/de/autosugar/data/network/NightscoutApi.kt`
- Modify: `app/src/main/java/de/autosugar/data/repository/NightscoutRepository.kt`
- Test: `app/src/test/java/de/autosugar/data/repository/NightscoutRepositoryTest.kt`

**Interfaces:**
- Produces:
  - `NightscoutApi.getEntriesSince(@Query("token") token: String?, @Query("find[date][\$gte]") sinceMs: Long, @Query("count") count: Int = 400): List<EntryDto>` on `api/v1/entries.json`.
  - `suspend fun NightscoutRepository.getHistorySince(profileId: String, sinceMs: Long): Result<List<GlucoseEntry>>` — sgv entries only, sorted ascending by `dateMs`.

- [ ] **Step 1: Write failing tests**: `getHistorySince passes the window start and sorts ascending`, `getHistorySince drops non-sgv records` (mock API, `coVerify { api.getEntriesSince(any(), 1_000L, 400) }`).
- [ ] **Step 2: Run** → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(data): fetch glucose history by time window`

---

### Task 6: Widget snapshot store

**Files:**
- Create: `app/src/main/java/de/autosugar/widget/WidgetSnapshot.kt`
- Create: `app/src/main/java/de/autosugar/widget/WidgetSnapshotStore.kt`
- Test: `app/src/test/java/de/autosugar/widget/WidgetSnapshotSerializerTest.kt`

**Interfaces:**
- Produces:
  - `data class WidgetSnapshot(val profileId: String, val displayName: String, val icon: ProfileIcon, val unit: GlucoseUnit, val latest: GlucoseEntry, val history: List<GlucoseEntry>, val thresholds: GlucoseThresholds, val fetchedAtMs: Long)`
  - `class WidgetSnapshotSerializer @Inject constructor() { fun toJson(s: WidgetSnapshot): String; fun fromJson(json: String): WidgetSnapshot? }` (Moshi DTO like `ProfileSerializer`; invalid JSON → `null`).
  - `@Singleton class WidgetSnapshotStore @Inject constructor(@ApplicationContext context, serializer) { val snapshot: Flow<WidgetSnapshot?>; suspend fun save(s: WidgetSnapshot); suspend fun clear() }` — own DataStore file `widget_snapshot`.

- [ ] **Step 1: Write failing tests**: `round-trip preserves every field`, `unknown icon falls back to PERSON`, `corrupt json yields null`.
- [ ] **Step 2: Run** → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(widget): store the latest reading for the widget`

---

### Task 7: Widget UI state (pure)

**Files:**
- Create: `app/src/main/java/de/autosugar/widget/WidgetUiState.kt`
- Test: `app/src/test/java/de/autosugar/widget/WidgetUiStateTest.kt`

**Interfaces:**
- Consumes: `WidgetSnapshot` (Task 6).
- Produces:
  - `const val WIDGET_STALE_AFTER_MS = 12 * 60_000L`
  - `sealed interface WidgetUiState` with `data object NotSetUp`, `data object Loading`, `data object TapToStartNoData`, and `data class Reading(val name: String, val icon: ProfileIcon, val value: String, val unit: GlucoseUnit, val delta: String?, val readingTimeMs: Long, val ageMinutes: Int, val stale: Boolean, val tapToStart: Boolean, val snapshot: WidgetSnapshot)`.
  - `fun widgetUiState(snapshot: WidgetSnapshot?, enabledProfileIds: Set<String>, monitoringRunning: Boolean, nowMs: Long): WidgetUiState` — rules in order: empty `enabledProfileIds` → `NotSetUp`; snapshot `null` **or** its `profileId` not in `enabledProfileIds` → `Loading` if running, else `TapToStartNoData`; otherwise `Reading` with `stale = nowMs - latest.dateMs > WIDGET_STALE_AFTER_MS`, `tapToStart = !monitoringRunning`.
  - Clock time is formatted in the Glance layer with `android.text.format.DateFormat.getTimeFormat(context)` (respects 12/24 h); the state carries `readingTimeMs` only.

- [ ] **Step 1: Write failing tests**:
  - `no enabled profiles shows not set up` (even with a snapshot)
  - `snapshot of a deleted or disabled profile is not shown` (profileId not in set, running → `Loading`) — Review Focus 1
  - `fresh reading is not stale` (age 2 min → `stale = false`, `ageMinutes = 2`)
  - `reading stays visible while the source is down` (age 40 min, running → `Reading`, `stale = true`, value unchanged) — Review Focus 2
  - `reading older than 12 minutes is stale` (age 13 min → `stale = true`)
  - `service down marks tap to start but keeps the last value` (`monitoringRunning = false` → `tapToStart = true`, `value` unchanged)
  - `no snapshot and service down asks to tap` → `TapToStartNoData`
  - `no snapshot while running shows loading` → `Loading`
  - `mmol profile formats value and delta in mmol` (sgv 180, delta 18 → `"10.0"`, `"+1.0"`)
- [ ] **Step 2: Run** → FAIL.
- [ ] **Step 3: Implement** using `GlucoseEntry.displayValue`/`displayDelta`.
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(widget): derive widget state from the stored reading`

---

### Task 8: Glance widget, tap action, safety-net worker

**Files:**
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts` (Glance deps)
- Create: `app/src/main/java/de/autosugar/widget/GlucoseWidget.kt` (`GlanceAppWidget`)
- Create: `app/src/main/java/de/autosugar/widget/GlucoseWidgetReceiver.kt` (`GlanceAppWidgetReceiver`)
- Create: `app/src/main/java/de/autosugar/widget/WidgetTapAction.kt` (`ActionCallback`)
- Create: `app/src/main/java/de/autosugar/widget/WidgetRefreshWorker.kt` (`CoroutineWorker`)
- Create: `app/src/main/res/xml/glucose_widget_info.xml`
- Modify: `app/src/main/AndroidManifest.xml` (receiver + meta-data)
- Modify: `app/src/main/res/values*/strings.xml` (all 11)

**Interfaces:**
- Consumes: `widgetUiState` (Task 7), `WidgetSnapshotStore` (Task 6), `glucoseGraphBitmap` + `shouldRedrawGraph` (Task 4), `NightscoutRepository.enabledProfilesFlow`, existing `GlucoseMonitorService.start(context)`.
- Also modifies: `app/src/main/java/de/autosugar/car/GlucoseMonitorService.kt` — add `companion @Volatile var isRunning = false` (true in `onStartCommand`, false in `onDestroy`).
- Produces:
  - `GlucoseWidget.sizeMode = SizeMode.Responsive(setOf(SMALL = DpSize(110.dp, 110.dp), WIDE = DpSize(250.dp, 110.dp)))`; WIDE shows the graph.
  - Switches in `GlucoseWidget.kt`: `const val WIDGET_PROFILE_ICON_ENABLED = true`, `const val WIDGET_GRAPH_ENABLED = true` (comment: Google's car widget image rules are unknown, spec §5.1).
  - `suspend fun GlucoseWidget.Companion.refreshAll(context: Context)` = `GlucoseWidget().updateAll(context)`.
  - `WidgetRefreshWorker.enqueue(context)` (unique periodic, 15 min, `ExistingPeriodicWorkPolicy.KEEP`), `WidgetRefreshWorker.cancel(context)`; `doWork()` only calls `refreshAll`.
  - `GlucoseWidgetReceiver.onEnabled` → `WidgetRefreshWorker.enqueue` + `GlucoseMonitorService.start(context)`; `onDisabled` → `WidgetRefreshWorker.cancel` (Tasks 9/10 extend both).
  - `WidgetTapAction.onAction` (first version): `GlucoseMonitorService.start(context)` + `GlucoseWidget.refreshAll(context)`. Never starts `MainActivity`. Task 9 adds the car/phone decision.
  - `glucose_widget_info.xml`: `minWidth="110dp"`, `minHeight="110dp"`, `targetCellWidth="2"`, `targetCellHeight="2"`, `minResizeWidth="110dp"`, `maxResizeWidth="530dp"`, `resizeMode="horizontal|vertical"`, `widgetCategory="home_screen"`, `updatePeriodMillis="0"`, `description="@string/widget_description"`, `initialLayout="@layout/glance_default_loading_layout"`.
  - Strings: `widget_description`, `widget_not_set_up` ("AutoSugar isn't set up yet" — no phone instruction), `widget_tap_to_start` ("Tap to start"), `widget_loading`, `widget_stale` ("Stale · %1$s"), `widget_age` reuse `label_n_min_ago` / `label_just_now` if their wording fits.

- [ ] **Step 1: Add dependencies** and run `./gradlew assembleDebug` → BUILD SUCCESSFUL.
- [ ] **Step 2: Implement** widget, receiver, tap action, worker, manifest entries, strings. Layout per spec §5.1 and mockup v2: header row (icon tinted `GlanceTheme.colors.onSurface` + name), large value + unit, line "delta · HH:MM · age"; stale → value at reduced alpha + `widget_stale`; WIDE adds the graph `Image(ImageProvider(bitmap))` rendered at the cell size, redrawn only when `shouldRedrawGraph` says so (cache key: newest reading ms + scale, kept in Glance state).
- [ ] **Step 3: Verify on a phone/emulator**: place the widget at 2×2 and 4×2; with a profile configured it shows name, icon, value, line; resizing switches layouts; light/dark theme both readable; with no profiles shows `widget_not_set_up`. Record results in the PR description.
- [ ] **Step 4: Run** `./gradlew testDebugUnitTest assembleDebug lintDebug` → all green.
- [ ] **Step 5: Commit** `feat(widget): add the Glance glucose widget`

---

### Task 9: Monitor policy and service rework

**Files:**
- Create: `app/src/main/java/de/autosugar/car/MonitorPolicy.kt`
- Create: `app/src/main/java/de/autosugar/car/CarConnectionProbe.kt`
- Modify: `app/src/main/java/de/autosugar/car/GlucoseMonitorService.kt`
- Modify: `app/src/main/java/de/autosugar/car/BackgroundAlertMonitor.kt`
- Modify: `app/src/main/java/de/autosugar/widget/WidgetTapAction.kt`, `widget/GlucoseWidgetReceiver.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/src/main/res/values*/strings.xml` (notification texts, all 11)
- Test: `app/src/test/java/de/autosugar/car/MonitorPolicyTest.kt`

**Interfaces:**
- Consumes: `RefreshCadence` (Task 2), `getHistorySince` (Task 5), `WidgetSnapshotStore` (Task 6), `GlucoseWidget.refreshAll` (Task 8), `NightscoutRepository.resolveActiveProfile` (Task 1), `AppPreferencesDataStore.autoStartWithAndroidAuto` (Task 10 — add the flow here if Task 10 is not done yet).
- Produces:
  - `const val ALWAYS_ON_MONITORING_ENABLED = true` in `MonitorPolicy.kt` (comment: set `false` to fall back to `dataSync`, car-only behaviour if Play rejects `specialUse`, spec §5.2).
  - `enum class PollMode { CAR, WIDGET, WAIT, STOP }`
  - `fun pollMode(widgetPlaced: Boolean, autoStartSetting: Boolean, carConnected: Boolean, sessionRequested: Boolean, screenOn: Boolean, alwaysOn: Boolean = ALWAYS_ON_MONITORING_ENABLED): PollMode` — rules:
    - `carConnected && (sessionRequested || (alwaysOn && (widgetPlaced || autoStartSetting)))` → `CAR`
    - `!alwaysOn` → `STOP` (legacy: only while connected after a session)
    - `widgetPlaced && screenOn` → `WIDGET`
    - `widgetPlaced || autoStartSetting` → `WAIT`
    - else → `STOP`
  - `object CarConnectionProbe { suspend fun isConnected(context: Context): Boolean }` — observes `CarConnection(context).type` once on the main thread with a 2 s timeout; anything but `CONNECTION_TYPE_PROJECTION` → `false`.
  - `GlucoseMonitorService`: `companion { @Volatile var isRunning: Boolean; fun start(context, sessionRequested: Boolean = false): Boolean; fun refresh(context); fun reevaluate(context) }` (intent actions `ACTION_REFRESH`, `ACTION_REEVALUATE`, extra `EXTRA_SESSION`). Foreground type `FOREGROUND_SERVICE_TYPE_SPECIAL_USE` when `ALWAYS_ON_MONITORING_ENABLED`, else `DATA_SYNC` (keep `onTimeout` for that case). Re-evaluates `pollMode` on: start command, car connection change, `ACTION_SCREEN_ON`/`ACTION_SCREEN_OFF`/`ACTION_USER_PRESENT` (dynamic receiver), widget/setting change; `STOP` → `stopSelf()`. On screen-on with `WIDGET` → immediate fetch.
  - Active profile = `repository.resolveActiveProfile()`, re-resolved every iteration; a change of `repository.activeProfileId` triggers an immediate fetch so the widget follows a profile switch in the car.
  - Poll loop per profile: in `CAR` all alert-enabled profiles + the active profile; in `WIDGET` only the active profile. Each profile waits `RefreshCadence.effectiveSeconds(profile, lastHistoryTimes)`. After each active-profile fetch: `getHistorySince(id, now - 3 h)`, thresholds, save `WidgetSnapshot`, `GlucoseWidget.refreshAll`. Alerts (`BackgroundAlertMonitor.checkProfile`) only in `CAR`.
  - `WidgetTapAction.onAction` (final): `CarConnectionProbe.isConnected` → if connected: `GlucoseMonitorService.start(context)` then `CarPendingIntent.getCarApp(context, 0, Intent().setComponent(ComponentName(context, AutoSugarCarAppService::class.java)), 0).send()`; if not connected: running → `GlucoseMonitorService.refresh(context)`, else `start(context)`. Never starts `MainActivity`.
  - `GlucoseWidgetReceiver.onDisabled` additionally calls `GlucoseMonitorService.reevaluate(context)` (only if `isRunning`).
  - `BackgroundAlertMonitor`: expose `suspend fun checkProfile(profile: NightscoutProfile, entry: GlucoseEntry, thresholds: GlucoseThresholds)` so the service reuses one fetch for widget and alerts; keep `checkAll()` for the session fallback.
  - Manifest: `foregroundServiceType="specialUse|dataSync"`; permissions `FOREGROUND_SERVICE_SPECIAL_USE` (keep `FOREGROUND_SERVICE_DATA_SYNC`); `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="Continuous display of the user's own CGM glucose readings from Nightscout in a home-screen and Android Auto widget, and detection of the Android Auto connection to deliver glucose alerts while driving."/>`.
  - Strings: `notif_channel_monitor_desc` ("Silent status notification shown while AutoSugar keeps glucose readings up to date"), `notif_monitor_text` ("Keeping your widget and car alerts up to date").

- [ ] **Step 1: Write failing tests** `MonitorPolicyTest` (one per rule plus):
  - `nothing wanted stops` (all false → `STOP`) — Review Focus 5
  - `widget with screen off waits` → `WAIT`
  - `setting only waits for the car` → `WAIT`
  - `setting only and car connected alerts` → `CAR`
  - `widget and car connected alerts without a session` → `CAR`
  - `no widget no setting but session and car alerts` → `CAR` (today's behaviour)
  - `legacy mode never waits` (`alwaysOn = false`, widget placed, no car → `STOP`)
- [ ] **Step 2: Run** `--tests "*MonitorPolicyTest"` → FAIL.
- [ ] **Step 3: Implement** policy, probe, service, manifest, strings. `AutoSugarSession` calls `start(carContext, sessionRequested = true)`.
- [ ] **Step 4: Run** `./gradlew testDebugUnitTest assembleDebug lintDebug` → green.
- [ ] **Step 5: Commit** `feat(monitor): always-on specialUse monitoring driven by widget, setting and car`

---

### Task 10: Starters, auto-start setting, resume notification

**Files:**
- Create: `app/src/main/java/de/autosugar/car/MonitorStarter.kt`
- Create: `app/src/main/java/de/autosugar/car/MonitorBootReceiver.kt`
- Modify: `app/src/main/java/de/autosugar/data/storage/AppPreferencesDataStore.kt`
- Modify: `app/src/main/java/de/autosugar/ui/MainActivity.kt:22-25`, `widget/GlucoseWidgetReceiver.kt`
- Modify: `app/src/main/java/de/autosugar/ui/settings/SettingsScreen.kt`, `SettingsViewModel.kt`
- Modify: `app/src/main/AndroidManifest.xml`, `app/src/main/res/values*/strings.xml` (all 11)
- Test: `app/src/test/java/de/autosugar/car/MonitorStarterTest.kt`, `app/src/test/java/de/autosugar/ui/settings/SettingsViewModelTest.kt`

**Interfaces:**
- Consumes: `GlucoseMonitorService.start`/`reevaluate`/`isRunning` (Task 9), `GlucoseWidgetReceiver` (Task 8).
- Produces:
  - `AppPreferencesDataStore.autoStartWithAndroidAuto: Flow<Boolean>` (default `false`), `suspend fun setAutoStartWithAndroidAuto(enabled: Boolean)`.
  - `fun startDecision(widgetPlaced: Boolean, autoStartSetting: Boolean, startAccepted: Boolean): StartOutcome` with `enum class StartOutcome { NOT_WANTED, STARTED, REFUSED_WIDGET, REFUSED_NOTIFY }` — refused with widget → `REFUSED_WIDGET` (widget shows "Tap to start" via `isRunning = false`), refused without widget → `REFUSED_NOTIFY`.
  - `object MonitorStarter { suspend fun startIfWanted(context: Context): StartOutcome }` — widget placed = `AppWidgetManager.getAppWidgetIds(ComponentName(context, GlucoseWidgetReceiver::class.java)).isNotEmpty()`; on `REFUSED_NOTIFY` posts the resume notification (id 3, channel `glucose_monitor`, tap → broadcast to `MonitorBootReceiver` with action `ACTION_RESUME` that calls `startIfWanted`).
  - `GlucoseWidgetReceiver.onEnabled` switches from `GlucoseMonitorService.start` to `MonitorStarter.startIfWanted`.
  - `MonitorBootReceiver` handles `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `ACTION_RESUME` → `goAsync()` + `startIfWanted`.
  - `MainActivity.onCreate` → `startIfWanted` in `lifecycleScope`.
  - `SettingsViewModel.autoStartWithAndroidAuto: StateFlow<Boolean>`, `fun setAutoStartWithAndroidAuto(enabled: Boolean)` (on → `startIfWanted`, off → `GlucoseMonitorService.reevaluate`).
  - Strings: `label_auto_start` ("Start automatically when Android Auto connects"), `label_auto_start_desc` ("Only needed without a widget. Keeps a silent notification on your phone."), `notif_auto_start_paused_title` ("Automatic start paused"), `notif_auto_start_paused_text` ("Tap to resume").
  - Manifest: `RECEIVE_BOOT_COMPLETED`; receiver `.car.MonitorBootReceiver` (`exported="false"`, intent-filter `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`).

- [ ] **Step 1: Write failing tests**: `MonitorStarterTest` for `startDecision` — `nothing wanted is not started`, `accepted start is started`, `refused with widget relies on the widget`, `refused without widget notifies`; `SettingsViewModelTest`: `auto start defaults to off`, `toggling persists the setting`.
- [ ] **Step 2: Run** → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew testDebugUnitTest assembleDebug lintDebug` → green.
- [ ] **Step 5: Commit** `feat(monitor): start monitoring on boot, update, app open and setting`

---

### Task 11: Driver-distraction guard for widget strings

**Files:**
- Modify: `app/src/test/java/de/autosugar/car/DriverDistractionStringsTest.kt`

**Interfaces:**
- Consumes: string keys from Task 8.

- [ ] **Step 1: Add tests** in the existing style: `widget_not_set_up` and `widget_tap_to_start` in every locale contain no reference to the phone or to setup instructions (reuse the test's existing forbidden-word lists).
- [ ] **Step 2: Run** `--tests "*DriverDistractionStringsTest"` → PASS (fix strings if not).
- [ ] **Step 3: Commit** `test(widget): guard widget strings against driver-distraction wording`

---

### Task 12: ADR 004, docs, device verification

**Files:**
- Create: `docs/adr/0004-always-on-monitoring-and-widget.md`
- Modify: `docs/adr/0003-alert-monitoring-outlives-the-car-session.md` (status: lifetime part superseded by ADR 004)
- Modify: `CHANGELOG.md` (`[Unreleased]`), `README.md` (feature list), `TESTING.md` (widget + auto-start checks)

- [ ] **Step 1: Write ADR 004** per spec §5.5 (context, decision: `specialUse` always-on service + start conditions + alert table + `ALWAYS_ON_MONITORING_ENABLED` fallback, rejected options with reasons, consequences).
- [ ] **Step 2: Add `TESTING.md` section "Verifying the widget and auto-start"** listing spec §6 items 1–4 as manual checks with expected results.
- [ ] **Step 3: Run the device checks 1–4 of spec §6** on a phone with Android 15+ and the DHU; record outcomes in the PR description. If check 1 fails, confirm the widget shows "Tap to start"; if check 2 or 3 fails, confirm the resume notification appears.
- [ ] **Step 4: Run** `./gradlew assembleDebug testDebugUnitTest lintDebug` → green.
- [ ] **Step 5: Commit** `docs: ADR 004 for always-on monitoring and the widget`

---

## Not in this plan (by design)

- Play Console `specialUse` declaration text and any demo video: done in the Console at release time (the manifest property text in Task 9 is the basis).
- Spec §6 items 5–6 (tap handling and rendering inside Android Auto): only verifiable once Google ships widget support.
