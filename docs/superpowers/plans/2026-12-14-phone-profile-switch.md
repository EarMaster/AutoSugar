# Phone Profile Switch Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let the user choose the active profile in the phone app's settings screen, shared with the widget and the car app.

**Architecture:** One pure rule picks the active profile from the enabled profiles and an id; the repository, the settings view model and the car screen all use the same `NightscoutRepository.activeProfileId` state. The settings screen gets a dropdown row above the profile list; the car's glucose screen subscribes to the active id and switches through its existing `switchTo`. The monitor service already redraws the widget and re-polls on an active-profile change, so it needs no change.

**Tech Stack:** Kotlin, Jetpack Compose Material 3, Hilt, Kotlin coroutines/Flow, Car App Library 1.4, JUnit 4 + MockK + kotlinx-coroutines-test.

**Spec:** `docs/superpowers/specs/2026-12-14-phone-profile-switch-design.md`

## Global Constraints

- Work on a feature branch off `develop` (`feature/phone-profile-switch`); never commit to `main`.
- New user-facing string `label_active_source` in all 11 locales (`values`, `-ar`, `-de`, `-es`, `-fr`, `-hi`, `-it`, `-ja`, `-nl`, `-pt`, `-zh`).
- The selector row and its divider appear only with **two or more enabled profiles**.
- The profile cards (`ProfileCard`) stay unchanged.
- No control is added to the widget.
- Active-profile rule: the given id if it is an enabled profile, otherwise the first enabled profile, otherwise none.
- Commit messages end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- After each task: `./gradlew testDebugUnitTest` green. After Tasks 2 and 3 also `./gradlew assembleDebug lintDebug`.

## Review Focus

1. The selected profile is disabled or deleted while it is active → the row shows the first enabled profile (Task 1 test `falls back to the first enabled profile`).
2. Enabled profiles drop from two to one → the row and divider disappear and drag-to-reorder still moves the right card (Task 1 test `is null with fewer than two enabled profiles`; Task 3 device check).
3. The car app's own switch writes the same id back to the shared state → the car screen must not switch or refetch a second time (Task 2 test `returns null for the profile already shown`).
4. A phone switch names a profile the car screen does not have (disabled in between) → the car ignores it; its existing fallback handles the removal (Task 2 test `returns null for a profile the car does not have`).
5. The active id is cleared (`null`) when the active profile is deleted → the car screen ignores the null; the row falls back (Task 2 test `returns null when no profile is active`; Task 1 fallback test).

---

### Task 1: Active-profile rule and the view model's choice

**Files:**
- Create: `app/src/main/java/de/autosugar/data/repository/ActiveProfile.kt`
- Modify: `app/src/main/java/de/autosugar/data/repository/NightscoutRepository.kt` (`resolveActiveProfile` uses the new rule)
- Modify: `app/src/main/java/de/autosugar/ui/settings/SettingsViewModel.kt`
- Test: `app/src/test/java/de/autosugar/data/repository/ActiveProfileTest.kt`
- Test: `app/src/test/java/de/autosugar/ui/settings/SettingsViewModelTest.kt`

**Interfaces:**
- Consumes: `NightscoutRepository.enabledProfilesFlow: Flow<List<NightscoutProfile>>`, `NightscoutRepository.activeProfileId: StateFlow<String?>`, `suspend NightscoutRepository.setActiveProfile(id: String)`, `AppPreferencesDataStore.activeProfileId: Flow<String?>`.
- Produces:
  - `fun pickActiveProfile(enabled: List<NightscoutProfile>, id: String?): NightscoutProfile?` (top level, `ActiveProfile.kt`)
  - `data class ActiveProfileChoice(val options: List<NightscoutProfile>, val active: NightscoutProfile)` (in `SettingsViewModel.kt`)
  - `SettingsViewModel.activeProfileChoice: StateFlow<ActiveProfileChoice?>` (null when fewer than two enabled profiles)
  - `SettingsViewModel.setActiveProfile(id: String): Job`

- [ ] **Step 1: Write the failing tests for `pickActiveProfile`** in `ActiveProfileTest.kt`, with profiles `a`, `b` (ids `"a"`, `"b"`):
  - `returns the profile with the given id`: `pickActiveProfile(listOf(a, b), "b") == b`
  - `falls back to the first profile when the id is null`: `pickActiveProfile(listOf(a, b), null) == a`
  - `falls back to the first profile when the id is unknown`: `pickActiveProfile(listOf(a, b), "gone") == a`
  - `returns null without profiles`: `pickActiveProfile(emptyList(), "a") == null`

- [ ] **Step 2: Write the failing view-model tests** in `SettingsViewModelTest.kt`. In `setUp`, also stub `mockRepository.enabledProfilesFlow` (a `MutableStateFlow(listOf(profile1, profile2))`), `mockRepository.activeProfileId` (a `MutableStateFlow<String?>(null)`) and `mockAppPrefs.activeProfileId` (a `MutableStateFlow<String?>(null)`), keeping them as fields so tests can change them. Collect `activeProfileChoice` in `backgroundScope` before asserting, as the existing `profiles` test does.
  - `activeProfileChoice is null with fewer than two enabled profiles`: enabled = `[profile1]` → `null`
  - `activeProfileChoice prefers the in-memory active id`: in-memory `"id-2"`, stored `"id-1"` → `active == profile2`, `options == [profile1, profile2]`
  - `activeProfileChoice falls back to the stored id`: in-memory `null`, stored `"id-2"` → `active == profile2`
  - `activeProfileChoice falls back to the first enabled profile`: in-memory `null`, stored `"id-3"` (not enabled) → `active == profile1`
  - `setActiveProfile delegates to the repository`: `coJustRun { mockRepository.setActiveProfile(any()) }`; call `setActiveProfile("id-2")`; `advanceUntilIdle()`; `coVerify(exactly = 1) { mockRepository.setActiveProfile("id-2") }`

- [ ] **Step 3: Run them to see them fail**

Run: `./gradlew testDebugUnitTest --tests "de.autosugar.data.repository.ActiveProfileTest" --tests "de.autosugar.ui.settings.SettingsViewModelTest"`
Expected: compilation failure (`pickActiveProfile`, `activeProfileChoice`, `setActiveProfile` unresolved).

- [ ] **Step 4: Implement `pickActiveProfile`**, then make `NightscoutRepository.resolveActiveProfile()` return `pickActiveProfile(enabled, id)` with its existing `id` (in-memory, else persisted), keeping its comment.

- [ ] **Step 5: Implement `ActiveProfileChoice`, `activeProfileChoice` and `setActiveProfile` in `SettingsViewModel`.** `activeProfileChoice` = `combine(repository.enabledProfilesFlow, repository.activeProfileId, appPrefs.activeProfileId)`: null if fewer than two enabled, else `ActiveProfileChoice(enabled, pickActiveProfile(enabled, inMemory ?: stored)!!)`; `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)`, like the existing flows.

- [ ] **Step 6: Run the unit tests**

Run: `./gradlew testDebugUnitTest`
Expected: BUILD SUCCESSFUL, including the existing `NightscoutRepositoryTest` active-profile tests.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/de/autosugar/data/repository/ActiveProfile.kt app/src/main/java/de/autosugar/data/repository/NightscoutRepository.kt app/src/main/java/de/autosugar/ui/settings/SettingsViewModel.kt app/src/test/java/de/autosugar/data/repository/ActiveProfileTest.kt app/src/test/java/de/autosugar/ui/settings/SettingsViewModelTest.kt
git commit -m "feat(profiles): expose the active profile choice to the phone settings"
```

### Task 2: The car screen follows a switch made elsewhere

**Files:**
- Create: `app/src/main/java/de/autosugar/car/ProfileFollow.kt`
- Modify: `app/src/main/java/de/autosugar/car/GlucoseScreen.kt` (`init`)
- Test: `app/src/test/java/de/autosugar/car/ProfileFollowTest.kt`

**Interfaces:**
- Consumes: `NightscoutRepository.activeProfileId: StateFlow<String?>`; `GlucoseScreen.switchTo(profileId: String)` (private, existing).
- Produces: `fun externalSwitchTarget(newId: String?, shownId: String, profiles: List<NightscoutProfile>): String?` (top level, `ProfileFollow.kt`): `newId` when it is non-null, differs from `shownId` and is among `profiles`; otherwise `null`.

- [ ] **Step 1: Write the failing tests** in `ProfileFollowTest.kt`, profiles `a`, `b`, shown `"a"`:
  - `returns the new id for another profile the car has`: `externalSwitchTarget("b", "a", listOf(a, b)) == "b"`
  - `returns null for the profile already shown`: `externalSwitchTarget("a", "a", listOf(a, b)) == null`
  - `returns null for a profile the car does not have`: `externalSwitchTarget("c", "a", listOf(a, b)) == null`
  - `returns null when no profile is active`: `externalSwitchTarget(null, "a", listOf(a, b)) == null`

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew testDebugUnitTest --tests "de.autosugar.car.ProfileFollowTest"`
Expected: compilation failure (`externalSwitchTarget` unresolved).

- [ ] **Step 3: Implement `externalSwitchTarget`.**

- [ ] **Step 4: Subscribe in `GlucoseScreen.init`:** a third `lifecycleScope.launch` collecting `repository.activeProfileId` and calling `switchTo(it)` for each non-null `externalSwitchTarget(newId, activeProfileId, profiles)`. Comment why: the active profile is shared with the phone app, and a switch there (for example by a passenger) must show here; `switchTo` discards in-flight fetches for the old profile.

- [ ] **Step 5: Run the checks**

Run: `./gradlew testDebugUnitTest assembleDebug lintDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/de/autosugar/car/ProfileFollow.kt app/src/main/java/de/autosugar/car/GlucoseScreen.kt app/src/test/java/de/autosugar/car/ProfileFollowTest.kt
git commit -m "feat(car): follow an active-profile switch made on the phone"
```

### Task 3: The "Active source" row in the settings screen

**Files:**
- Modify: `app/src/main/java/de/autosugar/ui/settings/SettingsScreen.kt`
- Modify: `app/src/main/res/values*/strings.xml` (11 files)
- Modify: `CHANGELOG.md`, `TESTING.md`

**Interfaces:**
- Consumes: `SettingsViewModel.activeProfileChoice`, `SettingsViewModel.setActiveProfile(id)`, `ActiveProfileChoice` (Task 1).
- Produces: `@Composable private fun ActiveSourceSection(choice: ActiveProfileChoice, onSelect: (String) -> Unit)`.

- [ ] **Step 1: Add `label_active_source`** after `label_auto_start_desc` in each locale:

| File | Text |
|---|---|
| `values` | Active source |
| `values-ar` | المصدر النشط |
| `values-de` | Aktive Quelle |
| `values-es` | Fuente activa |
| `values-fr` | Source active |
| `values-hi` | सक्रिय स्रोत |
| `values-it` | Sorgente attiva |
| `values-ja` | アクティブなソース |
| `values-nl` | Actieve bron |
| `values-pt` | Fonte ativa |
| `values-zh` | 当前来源 |

- [ ] **Step 2: Implement `ActiveSourceSection`** with a Material 3 `ExposedDropdownMenuBox`: the label `label_active_source` on the left, the active profile's name and a dropdown arrow on the right; the menu lists `choice.options`, each with its `icon.resId` and `displayName`; selecting one calls `onSelect(profile.id)` and closes the menu. Match `AutoStartSection`'s padding and typography.

- [ ] **Step 3: Place it in the `LazyColumn`** directly after the existing divider that follows `AutoStartSection`: when `activeProfileChoice` is non-null, an `item { ActiveSourceSection(...) }` followed by `item { HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp)) }`. `onSelect` calls `viewModel.setActiveProfile(id)`.

- [ ] **Step 4: Keep drag-to-reorder aligned:** `headerCount = HEADER_COUNT + (1 if showAlertsBlocked) + (2 if activeProfileChoice != null)`, and update the `HEADER_COUNT` comment to name the conditional row.

- [ ] **Step 5: Document.** `CHANGELOG.md` `[Unreleased]` → `### Added`: "Choose the active source in the phone app's settings; the widget and the car app follow it." `TESTING.md`, section "Verifying the widget and auto-start", new check: with two enabled sources and the widget placed, switch the active source in settings → the widget shows the new source within a few seconds; with the car app open on the Desktop Head Unit, it switches too; disable one of the two sources → the row disappears, and dragging a card still moves that card.

- [ ] **Step 6: Run the checks**

Run: `./gradlew testDebugUnitTest assembleDebug lintDebug`
Expected: BUILD SUCCESSFUL, no `MissingTranslation` for `label_active_source`.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/de/autosugar/ui/settings/SettingsScreen.kt app/src/main/res/values*/strings.xml CHANGELOG.md TESTING.md
git commit -m "feat(settings): choose the active source on the phone"
```
