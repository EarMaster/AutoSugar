package de.autosugar.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.annotations.RequiresCarApi
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Tab
import androidx.car.app.model.TabContents
import androidx.car.app.model.TabTemplate
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.lifecycleScope
import de.autosugar.R
import de.autosugar.data.model.GlucoseEntry
import de.autosugar.data.model.GlucoseThresholds
import de.autosugar.data.model.GlucoseUnit
import de.autosugar.data.model.NightscoutProfile
import de.autosugar.data.repository.NightscoutRepository
import de.autosugar.data.storage.AppPreferencesDataStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Whether the trend arrow is drawn next to the reading.
 *
 * Off since Google Play rejected version code 11 under the Android for Cars "images on
 * screen" guideline, which permits only a single static image for content context. The
 * graph occupies that one slot, so the arrow was a second image on the same screen. The
 * arrow itself and [trendArrowIcon] are deliberately kept so it can be switched back on if
 * the guideline or its reading changes — flip this to `true`.
 */
private const val TREND_ARROW_ENABLED = false

/**
 * How much newer the latest reading must be than the one the graph currently shows before
 * the image is redrawn.
 *
 * The graph is the one image the Android for Cars guidelines allow on the car screen, and
 * they allow it as a *static* image for content context. Throttling redraws keeps that true
 * no matter how fast the source reports: readings normally arrive at sensor cadence, but
 * some uploaders push every minute, which would otherwise redraw the image on every poll and
 * turn it into a live view. The reading, delta and timestamps beside it are text and keep
 * updating as soon as data arrives.
 *
 * Measured against the readings' own timestamps rather than the wall clock, and set just
 * under the five minutes a sensor reports at so ordinary jitter — a reading landing 4:52
 * after the last one rather than 5:00 — doesn't push it over the line and cost a redraw.
 */
private const val MIN_GRAPH_ADVANCE_MS = 4 * 60_000L + 30_000L

class GlucoseScreen(
    carContext: CarContext,
    private val repository: NightscoutRepository,
    private val appPrefs: AppPreferencesDataStore,
    private var activeProfileId: String,
) : Screen(carContext) {

    private var profiles: List<NightscoutProfile> = emptyList()
    private var entry: GlucoseEntry? = null
    private var history: List<GlucoseEntry> = emptyList()
    private var lastFetchedMs: Long = 0L
    private var isLoading = true
    private var thresholds: GlucoseThresholds = GlucoseThresholds(
        bgLow = 70, bgTargetBottom = 70, bgTargetTop = 180, bgHigh = 180,
    )
    private var errorMessage: String? = null
    private var pollingJob: Job? = null

    // Monotonically increasing token identifying the most recent fetch. A fetch whose
    // token no longer matches has been superseded (e.g. by a profile switch) and must
    // not write its results, so profile A's data can never render under profile B.
    private var fetchGeneration = 0

    private data class GraphCacheKey(
        val timestamps: List<Long>,
        val sgvs: List<Double>,
        val unit: GlucoseUnit,
        val bgTargetBottom: Float,
        val bgTargetTop: Float,
        val bgLow: Int,
        val bgHigh: Int,
    ) {
        /**
         * True when the two keys draw on the same scale, i.e. they differ only in the readings
         * themselves. A unit or threshold change is a user or server action rather than data
         * churn, so it is not what the redraw interval exists to throttle and redraws at once.
         */
        fun sameScaleAs(other: GraphCacheKey): Boolean =
            unit == other.unit &&
                bgTargetBottom == other.bgTargetBottom &&
                bgTargetTop == other.bgTargetTop &&
                bgLow == other.bgLow &&
                bgHigh == other.bgHigh
    }
    private var cachedGraphKey: GraphCacheKey? = null
    private var cachedGraphIcon: CarIcon? = null
    private var renderedNewestReadingMs = 0L

    // onGetTemplate can fire frequently; cache the small generated bitmaps so they are
    // not re-rendered on the main thread on every rebuild.
    private val trendIconCache = mutableMapOf<String, CarIcon>()

    // A reading older than this is considered stale (≥2 missed 5-min CGM readings) and is
    // labelled as such in the UI. Alerting itself is handled by BackgroundAlertMonitor.
    private val staleAfterMs = 12 * 60_000L

    init {
        lifecycleScope.launch {
            repository.enabledProfilesFlow.collect { updated ->
                if (updated.isEmpty()) {
                    // Every source was removed or disabled — return to the no-profiles screen
                    // instead of rendering an orphaned reading.
                    replaceStackWith(NoProfilesScreen(carContext, repository, appPrefs))
                    return@collect
                }
                profiles = updated
                if (profiles.none { it.id == activeProfileId }) {
                    // The active profile was deleted or disabled; fall back to the first
                    // remaining one.
                    switchTo(profiles.first().id)
                } else {
                    invalidate()
                }
            }
        }

        lifecycleScope.launch {
            appPrefs.refreshIntervalSeconds.collect { intervalSeconds ->
                pollingJob?.cancel()
                pollingJob = lifecycleScope.launch {
                    while (isActive) {
                        fetch()
                        delay(intervalSeconds * 1000L)
                    }
                }
            }
        }
    }

    private suspend fun fetch() {
        val gen = ++fetchGeneration
        isLoading = entry == null
        errorMessage = null
        coroutineScope {
            val entryResult = async { repository.getCurrentEntry(activeProfileId) }
            val historyResult = async { repository.getHistory(activeProfileId, count = 36) }
            val thresholdsResult = async { repository.getThresholds(activeProfileId) }
            val entryRes = entryResult.await()
            val historyRes = historyResult.await()
            val thresholdsRes = thresholdsResult.await()

            // Discard results if a newer fetch has started (e.g. after switchTo),
            // otherwise the just-switched-away profile could overwrite the current one.
            if (gen != fetchGeneration) return@coroutineScope

            entryRes
                .onSuccess { result ->
                    entry = result
                    lastFetchedMs = System.currentTimeMillis()
                    isLoading = false
                }
                .onFailure { e ->
                    isLoading = false
                    errorMessage = e.message ?: carContext.getString(R.string.error_fetch_failed)
                }
            historyRes
                .onSuccess { h -> history = h.sortedBy { it.dateMs } }
            thresholdsRes
                .onSuccess { t -> thresholds = t }
        }
        if (gen != fetchGeneration) return
        invalidate()
    }

    override fun onGetTemplate(): Template {
        return if (carContext.carAppApiLevel >= 6 && profiles.size in 2..4) {
            buildTabTemplate()
        } else {
            buildPaneTemplate()
        }
    }

    // region TabTemplate (CarApi >= 6, 2–4 profiles)

    @RequiresCarApi(6)
    private fun buildTabTemplate(): Template {
        val activeProfile = profiles.find { it.id == activeProfileId }
        val unit = activeProfile?.unit ?: GlucoseUnit.MG_DL

        val tabContents = TabContents.Builder(
            PaneTemplate.Builder(buildPane(unit))
                .setTitle(activeProfile?.displayName ?: "")
                .build()
        ).build()

        val callback = object : TabTemplate.TabCallback {
            override fun onTabSelected(contentId: String) = switchTo(contentId)
        }
        val builder = TabTemplate.Builder(callback)
            .setHeaderAction(Action.APP_ICON)
            .setActiveTabContentId(activeProfileId)
            .setTabContents(tabContents)

        profiles.forEach { profile ->
            builder.addTab(
                Tab.Builder()
                    .setTitle(profile.displayName)
                    .setIcon(CarIcon.Builder(
                        IconCompat.createWithResource(carContext, profile.icon.resId)
                    ).build())
                    .setContentId(profile.id)
                    .build()
            )
        }

        return builder.build()
    }

    // endregion

    // region PaneTemplate (fallback: 1 profile, >4 profiles, or CarApi < 6)

    private fun buildPaneTemplate(): Template {
        val activeProfile = profiles.find { it.id == activeProfileId }
        val unit = activeProfile?.unit ?: GlucoseUnit.MG_DL
        val title = activeProfile?.displayName ?: carContext.getString(R.string.app_name)

        return PaneTemplate.Builder(buildPane(unit))
            .setTitle(title)
            .setActionStrip(buildActionStrip())
            .build()
    }

    /**
     * Without tabs, switching sources goes through [SourceSelectScreen] for any number of
     * profiles rather than switching in place.
     *
     * Switching in place changes the template title to the new profile's name, which the host
     * never treats as a refresh: every switch spent a step of the five-template quota, and a
     * handful of switches while driving ended in the host's "can't do this while driving"
     * error. Popping back from the picker hands the quota back, and a back operation may
     * change the contents of a same-type template freely, so the renamed pane costs nothing.
     *
     * It also replaces the numbered profile buttons this used for 2–4 profiles: the pane's
     * action strip takes at most two actions, so three or four buttons failed validation.
     */
    private fun buildActionStrip(): ActionStrip {
        val action = if (profiles.size >= 2) {
            Action.Builder()
                .setTitle(carContext.getString(R.string.action_switch_source))
                .setOnClickListener {
                    screenManager.push(
                        SourceSelectScreen(carContext, repository) { id -> switchTo(id) }
                    )
                }
                .build()
        } else {
            Action.APP_ICON
        }
        return ActionStrip.Builder().addAction(action).build()
    }

    // endregion

    // region Pane content (shared by both templates)

    private fun buildPane(unit: GlucoseUnit): Pane = when {
        isLoading -> Pane.Builder().setLoading(true).build()

        errorMessage != null && entry == null -> Pane.Builder()
            .addRow(
                Row.Builder()
                    .setTitle(carContext.getString(R.string.error_fetch_failed))
                    .addText(errorMessage ?: "")
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle(carContext.getString(R.string.action_retry))
                    .setOnClickListener { lifecycleScope.launch { fetch() } }
                    .build()
            )
            .build()

        else -> {
            // Row titles must never carry live data. The host treats a new Pane as a refresh
            // (free) only while the template title, the row count and every row title stay
            // the same; anything else counts as a new step against the five-template quota.
            // With the reading and its age in the titles, every poll spent a step, and a few
            // minutes on screen while driving ended in the host's "can't do this while
            // driving" error. Everything that changes goes into the row texts instead.
            val e = entry!!
            val now = System.currentTimeMillis()
            val stale = errorMessage != null || now - e.dateMs > staleAfterMs
            val statsRow = Row.Builder()
                .setTitle(carContext.getString(R.string.label_status))
                .addText(
                    if (stale)
                        carContext.getString(R.string.label_stale_reading, ageString(now - e.dateMs))
                    else
                        carContext.getString(R.string.label_reading, ageString(now - e.dateMs))
                )
            if (errorMessage != null) {
                statsRow.addText(errorMessage!!)
            } else if (lastFetchedMs > 0) {
                statsRow.addText(carContext.getString(R.string.label_received, ageString(now - lastFetchedMs)))
            }
            val valueRow = Row.Builder()
                .setTitle(carContext.getString(R.string.label_glucose))
                .addText("${e.displayValue(unit)} ${unitLabel(unit)}")
                .addText("${e.displayDelta(unit) ?: "-"} ${unitLabel(unit)}")
            if (TREND_ARROW_ENABLED) {
                valueRow.setImage(
                    trendIconCache.getOrPut(e.direction) { trendArrowIcon(e.direction) },
                    Row.IMAGE_TYPE_LARGE,
                )
            }
            val pane = Pane.Builder()
                .addRow(valueRow.build())
                .addRow(statsRow.build())
            if (errorMessage != null) {
                pane.addAction(
                    Action.Builder()
                        .setTitle(carContext.getString(R.string.action_retry))
                        .setOnClickListener { lifecycleScope.launch { fetch() } }
                        .build()
                )
            }
            if (history.size >= 2) {
                val key = GraphCacheKey(
                    timestamps = history.map { it.dateMs },
                    sgvs = history.map { it.sgv },
                    unit = unit,
                    bgTargetBottom = thresholds.bgTargetBottom.toFloat(),
                    bgTargetTop = thresholds.bgTargetTop.toFloat(),
                    bgLow = thresholds.bgLow,
                    bgHigh = thresholds.bgHigh,
                )
                // The throttle measures reading time, not wall-clock time between renders. A
                // poll can notice a reading up to a full interval after it arrived, so stamping
                // the clock at render time left the next redraw permanently under the floor:
                // every reading was held for an extra poll and some were skipped outright, for
                // no gain — the image still only ever changed once per reading.
                //
                // Draw at once when there is nothing on screen yet (first reading, or a profile
                // switch) or when the scale itself changed; otherwise wait for a reading at
                // least MIN_GRAPH_ADVANCE_MS newer than the one drawn. The stale key is kept
                // rather than overwritten, so the next rebuild picks the newer data up.
                val newestReadingMs = history.last().dateMs
                val previous = cachedGraphKey
                if (previous == null || cachedGraphIcon == null ||
                    !previous.sameScaleAs(key) ||
                    newestReadingMs - renderedNewestReadingMs >= MIN_GRAPH_ADVANCE_MS
                ) {
                    cachedGraphIcon = glucoseGraphIcon(
                        history, unit, key.bgTargetBottom, key.bgTargetTop, key.bgLow, key.bgHigh,
                    )
                    cachedGraphKey = key
                    renderedNewestReadingMs = newestReadingMs
                }
                pane.setImage(cachedGraphIcon!!)
            }
            pane.build()
        }
    }

    private fun ageString(ageMs: Long): String {
        val min = (ageMs / 60_000L).coerceAtLeast(0L).toInt()
        return if (min < 1) carContext.getString(R.string.label_just_now)
               else carContext.getString(R.string.label_n_min_ago, min)
    }

    private fun unitLabel(unit: GlucoseUnit): String = when (unit) {
        GlucoseUnit.MG_DL  -> carContext.getString(R.string.label_unit_mgdl)
        GlucoseUnit.MMOL_L -> carContext.getString(R.string.label_unit_mmoll)
    }

    // endregion

    private fun switchTo(profileId: String) {
        if (profileId == activeProfileId) return
        // Invalidate any in-flight fetch for the old profile immediately, synchronously —
        // otherwise it could still be awaiting its network call when activeProfileId flips,
        // and fetch()'s own generation bump (which only happens once its coroutine actually
        // starts running) may not have happened yet, letting the old profile's data slip
        // through the gen check and get evaluated/alerted under the new profile's name.
        fetchGeneration++
        activeProfileId = profileId
        entry = null
        history = emptyList()
        lastFetchedMs = 0L
        isLoading = true
        cachedGraphKey = null
        cachedGraphIcon = null
        renderedNewestReadingMs = 0L
        invalidate()
        lifecycleScope.launch {
            repository.setActiveProfile(profileId)
            fetch()
        }
    }
}
