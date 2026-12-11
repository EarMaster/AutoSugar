package de.autosugar.widget

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import de.autosugar.data.model.GlucoseEntry
import de.autosugar.data.model.GlucoseThresholds
import de.autosugar.data.model.GlucoseUnit
import de.autosugar.data.model.ProfileIcon
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The latest reading of the active profile as the widget shows it. Written by the monitor after
 * every successful fetch, read by the widget, which therefore never touches the network itself.
 */
data class WidgetSnapshot(
    val profileId: String,
    val displayName: String,
    val icon: ProfileIcon,
    val unit: GlucoseUnit,
    val latest: GlucoseEntry,
    /** Oldest first; feeds the graph. */
    val history: List<GlucoseEntry>,
    val thresholds: GlucoseThresholds,
    val fetchedAtMs: Long,
)

/** Moshi-backed JSON for [WidgetSnapshot]; anything unreadable yields `null`, never a crash. */
@Singleton
class WidgetSnapshotSerializer @Inject constructor() {

    private val adapter = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()
        .adapter(WidgetSnapshotJson::class.java)

    fun toJson(s: WidgetSnapshot): String = adapter.toJson(
        WidgetSnapshotJson(
            profileId = s.profileId,
            displayName = s.displayName,
            icon = s.icon.name,
            unit = s.unit.name,
            latest = s.latest.toJson(),
            history = s.history.map { it.toJson() },
            thresholds = with(s.thresholds) {
                ThresholdsJson(bgLow, bgTargetBottom, bgTargetTop, bgHigh, alertLow, alertHigh)
            },
            fetchedAtMs = s.fetchedAtMs,
        )
    )

    fun fromJson(json: String): WidgetSnapshot? = runCatching {
        val j = adapter.fromJson(json) ?: return null
        WidgetSnapshot(
            profileId = j.profileId,
            displayName = j.displayName,
            icon = runCatching { ProfileIcon.valueOf(j.icon) }.getOrDefault(ProfileIcon.PERSON),
            unit = runCatching { GlucoseUnit.valueOf(j.unit) }.getOrDefault(GlucoseUnit.MG_DL),
            latest = j.latest.toModel(),
            history = j.history.map { it.toModel() },
            thresholds = with(j.thresholds) {
                GlucoseThresholds(bgLow, bgTargetBottom, bgTargetTop, bgHigh, alertLow, alertHigh)
            },
            fetchedAtMs = j.fetchedAtMs,
        )
    }.getOrNull()
}

@JsonClass(generateAdapter = true)
internal data class WidgetSnapshotJson(
    val profileId: String,
    val displayName: String,
    val icon: String,
    val unit: String,
    val latest: EntryJson,
    val history: List<EntryJson>,
    val thresholds: ThresholdsJson,
    val fetchedAtMs: Long,
)

@JsonClass(generateAdapter = true)
internal data class EntryJson(
    val sgv: Double,
    val direction: String,
    val dateIso: String,
    val delta: Double?,
    val dateMs: Long,
)

@JsonClass(generateAdapter = true)
internal data class ThresholdsJson(
    val bgLow: Int,
    val bgTargetBottom: Int,
    val bgTargetTop: Int,
    val bgHigh: Int,
    val alertLow: Int?,
    val alertHigh: Int?,
)

private fun GlucoseEntry.toJson() = EntryJson(sgv, direction, dateIso, delta, dateMs)
private fun EntryJson.toModel() = GlucoseEntry(sgv, direction, dateIso, delta, dateMs)
