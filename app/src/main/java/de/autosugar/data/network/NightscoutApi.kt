package de.autosugar.data.network

import de.autosugar.data.network.dto.EntryDto
import de.autosugar.data.network.dto.StatusDto
import retrofit2.http.GET
import retrofit2.http.Query

interface NightscoutApi {
    @GET("api/v1/entries/current.json")
    suspend fun getCurrentEntry(
        @Query("token") token: String? = null,
        @Query("count") count: Int = 2,
    ): List<EntryDto>

    @GET("api/v1/entries.json")
    suspend fun getEntries(
        @Query("token") token: String? = null,
        @Query("count") count: Int = 24,
    ): List<EntryDto>

    /** Entries from [sinceMs] on; [count] caps the result (400 covers 3 h of 1-minute readings). */
    @GET("api/v1/entries.json")
    suspend fun getEntriesSince(
        @Query("token") token: String? = null,
        @Query("find[date][\$gte]") sinceMs: Long,
        @Query("count") count: Int = 400,
    ): List<EntryDto>

    @GET("api/v1/status.json")
    suspend fun getStatus(
        @Query("token") token: String? = null,
    ): StatusDto
}
