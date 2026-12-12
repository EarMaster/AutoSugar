package de.autosugar.widget

import android.content.Context
import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.currentState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import de.autosugar.R
import de.autosugar.car.GlucoseMonitorService
import de.autosugar.car.glucoseGraphBitmap
import de.autosugar.car.shouldRedrawGraph
import de.autosugar.data.model.GlucoseUnit
import de.autosugar.data.repository.NightscoutRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Date

/**
 * Whether the profile icon is drawn in the widget header. Google has not published rules for
 * widgets inside Android Auto; in the car app it allows a single static image per screen (Play
 * rejected version code 11 for a second one). If the same turns out to apply to widgets in the
 * car, switch this off.
 */
const val WIDGET_PROFILE_ICON_ENABLED = true

/** Whether the wide widget shows the 3-hour graph image. Same caveat as [WIDGET_PROFILE_ICON_ENABLED]. */
const val WIDGET_GRAPH_ENABLED = true

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun repository(): NightscoutRepository
    fun snapshotStore(): WidgetSnapshotStore
}

/**
 * The glucose widget. It renders only what [WidgetSnapshotStore] holds — the monitor writes it
 * and calls [refreshAll] — and never touches the network itself. The same widget is what
 * Android Auto shows next to the map once Google ships widget support.
 */
class GlucoseWidget : GlanceAppWidget() {

    companion object {
        val SMALL = DpSize(110.dp, 110.dp)
        val WIDE = DpSize(250.dp, 110.dp)

        /** Bumped on every refresh so a still-running Glance session recomposes (age, stale, running). */
        internal val REFRESHED_AT = longPreferencesKey("refreshed_at")

        /**
         * Redraws every placed widget. While a Glance session is still alive (~45 s after the last
         * update) `updateAll` does not call [provideGlance] again — it only reloads the widget's
         * Glance state — so the refresh is carried by a state change the content reads.
         */
        suspend fun refreshAll(context: Context) {
            val widget = GlucoseWidget()
            GlanceAppWidgetManager(context).getGlanceIds(GlucoseWidget::class.java).forEach { id ->
                updateAppWidgetState(context, id) { it[REFRESHED_AT] = System.currentTimeMillis() }
            }
            widget.updateAll(context)
        }
    }

    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE))

    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entryPoint = EntryPointAccessors.fromApplication(context, WidgetEntryPoint::class.java)
        val snapshots = entryPoint.snapshotStore().snapshot
        val enabledIds = entryPoint.repository().enabledProfilesFlow.map { list -> list.map { it.id }.toSet() }
        val initialSnapshot = snapshots.first()
        val initialIds = enabledIds.first()
        provideContent {
            // Read inside the composition so a running session follows the monitor: new readings,
            // profile changes, the service starting or stopping, and each refresh tick.
            val snapshot by snapshots.collectAsState(initial = initialSnapshot)
            val ids by enabledIds.collectAsState(initial = initialIds)
            val running by GlucoseMonitorService.running.collectAsState()
            val refreshedAt = currentState(REFRESHED_AT) ?: 0L
            val state = widgetUiState(snapshot, ids, running, maxOf(refreshedAt, System.currentTimeMillis()))
            val graph = (state as? WidgetUiState.Reading)?.let { WidgetGraphCache.graphFor(it.snapshot) }
            GlanceTheme {
                WidgetContent(state, graph)
            }
        }
    }
}

/**
 * Keeps the last rendered graph so it is only redrawn when [shouldRedrawGraph] says so — once per
 * new reading, or at most every ~5 minutes while the throttle switch is on. Process-local: after
 * the process restarts the first render simply draws again.
 */
internal object WidgetGraphCache {
    private var newestMs: Long? = null
    private var scaleKey: List<Any>? = null
    private var bitmap: Bitmap? = null

    @Synchronized
    fun graphFor(snapshot: WidgetSnapshot): Bitmap? {
        if (!WIDGET_GRAPH_ENABLED || snapshot.history.size < 2) return null
        val t = snapshot.thresholds
        val key = listOf(snapshot.profileId, snapshot.unit, t.bgLow, t.bgTargetBottom, t.bgTargetTop, t.bgHigh)
        val newest = snapshot.history.last().dateMs
        val cached = bitmap
        if (cached != null && !shouldRedrawGraph(newestMs, newest, scaleChanged = key != scaleKey)) return cached
        return glucoseGraphBitmap(
            entries = snapshot.history,
            unit = snapshot.unit,
            bgTargetBottom = t.bgTargetBottom.toFloat(),
            bgTargetTop = t.bgTargetTop.toFloat(),
            bgLow = t.bgLow,
            bgHigh = t.bgHigh,
            width = 480,
            height = 320,
        ).also {
            bitmap = it
            newestMs = newest
            scaleKey = key
        }
    }
}

@Composable
private fun WidgetContent(state: WidgetUiState, graph: Bitmap?) {
    val context = LocalContext.current
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(16.dp)
            .padding(12.dp)
            .clickable(actionRunCallback<WidgetTapAction>()),
        contentAlignment = Alignment.CenterStart,
    ) {
        when (state) {
            WidgetUiState.NotSetUp -> StatusText(context.getString(R.string.widget_not_set_up))
            WidgetUiState.Loading -> StatusText(context.getString(R.string.widget_loading))
            WidgetUiState.TapToStartNoData -> StatusText(context.getString(R.string.widget_tap_to_start))
            is WidgetUiState.Reading -> ReadingContent(state, graph)
        }
    }
}

@Composable
private fun StatusText(text: String) {
    Text(text = text, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp))
}

@Composable
private fun ReadingContent(state: WidgetUiState.Reading, graph: Bitmap?) {
    val context = LocalContext.current
    val wide = LocalSize.current.width >= GlucoseWidget.WIDE.width
    Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = GlanceModifier.defaultWeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (WIDGET_PROFILE_ICON_ENABLED) {
                    Image(
                        provider = ImageProvider(state.icon.resId),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurface),
                        modifier = GlanceModifier.size(18.dp),
                    )
                    Spacer(GlanceModifier.width(6.dp))
                }
                Text(
                    text = state.name,
                    maxLines = 1,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp),
                )
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = state.value,
                    style = TextStyle(
                        // A stale value is de-emphasised so it never reads as current.
                        color = if (state.stale) GlanceTheme.colors.outline else GlanceTheme.colors.onSurface,
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
                Spacer(GlanceModifier.width(4.dp))
                Text(
                    text = context.getString(
                        if (state.unit == GlucoseUnit.MMOL_L) R.string.label_unit_mmoll else R.string.label_unit_mgdl
                    ),
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp),
                )
            }
            Text(
                text = detailLine(context, state),
                maxLines = 1,
                style = TextStyle(
                    color = if (state.stale) GlanceTheme.colors.error else GlanceTheme.colors.onSurfaceVariant,
                    fontSize = 13.sp,
                ),
            )
            if (state.tapToStart) {
                Text(
                    text = context.getString(R.string.widget_tap_to_start),
                    style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 13.sp),
                )
            }
        }
        if (wide && graph != null) {
            Spacer(GlanceModifier.width(8.dp))
            Image(
                provider = ImageProvider(graph),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = GlanceModifier.defaultWeight().fillMaxHeight().cornerRadius(12.dp),
            )
        }
    }
}

/** "+3 · 14:32 · 2 min ago", or "Stale · 47 min ago" with the clock time kept. */
private fun detailLine(context: Context, state: WidgetUiState.Reading): String {
    val clock = DateFormat.getTimeFormat(context).format(Date(state.readingTimeMs))
    val age = if (state.ageMinutes < 1) context.getString(R.string.label_just_now)
    else context.getString(R.string.label_n_min_ago, state.ageMinutes)
    return if (state.stale) {
        "${context.getString(R.string.widget_stale, age)} · $clock"
    } else {
        listOfNotNull(state.delta, clock, age).joinToString(" · ")
    }
}
