package de.autosugar.data.storage

import de.autosugar.data.model.NightscoutProfile
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import javax.inject.Inject
import javax.inject.Singleton

/** Moshi-backed JSON serializer for the list of saved profiles. */
@Singleton
class ProfileSerializer @Inject constructor() {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val type = Types.newParameterizedType(List::class.java, NightscoutProfileJson::class.java)
    private val adapter = moshi.adapter<List<NightscoutProfileJson>>(type)

    fun toJson(profiles: List<NightscoutProfile>): String =
        adapter.toJson(profiles.map { it.toJson() })

    fun fromJson(json: String): List<NightscoutProfile> =
        runCatching { adapter.fromJson(json)?.map { it.toModel() } }
            .getOrNull() ?: emptyList()
}

// Separate JSON DTO to avoid coupling the domain model to Moshi annotations.
@JsonClass(generateAdapter = true)
internal data class NightscoutProfileJson(
    val id: String,
    val displayName: String,
    val baseUrl: String,
    val apiToken: String,
    val unit: String,
    val icon: String = de.autosugar.data.model.ProfileIcon.PERSON.name,
    // Defaults to true so profiles written before the field existed stay visible in the car.
    val enabled: Boolean = true,
    val alertsEnabled: Boolean = false,
    // Absent in profiles written before per-profile intervals existed: null = Automatic.
    val refreshIntervalSeconds: Int? = null,
)

private fun NightscoutProfile.toJson() = NightscoutProfileJson(
    id = id,
    displayName = displayName,
    baseUrl = baseUrl,
    apiToken = apiToken,
    unit = unit.name,
    icon = icon.name,
    enabled = enabled,
    alertsEnabled = alertsEnabled,
    refreshIntervalSeconds = refreshIntervalSeconds,
)

private fun NightscoutProfileJson.toModel() = NightscoutProfile(
    id = id,
    displayName = displayName,
    baseUrl = baseUrl,
    apiToken = apiToken,
    unit = runCatching { de.autosugar.data.model.GlucoseUnit.valueOf(unit) }
        .getOrDefault(de.autosugar.data.model.GlucoseUnit.MG_DL),
    icon = runCatching { de.autosugar.data.model.ProfileIcon.valueOf(icon) }
        .getOrDefault(de.autosugar.data.model.ProfileIcon.PERSON),
    enabled = enabled,
    alertsEnabled = alertsEnabled,
    refreshIntervalSeconds = refreshIntervalSeconds,
)
