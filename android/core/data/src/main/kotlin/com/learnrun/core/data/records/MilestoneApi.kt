@file:UseSerializers(InstantSerializer::class, UuidSerializer::class)

package com.learnrun.core.data.records

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.InstantSerializer
import com.learnrun.core.data.network.dto.UuidSerializer
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import java.time.Instant
import java.util.UUID

interface MilestoneApi {
    @GET("me/distance-milestones")
    suspend fun list(
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int = 100,
    ): Response<MilestonePageDto>

    @POST("me/distance-milestones:sync")
    suspend fun sync(
        @Body body: MilestoneBatchDto,
    ): Response<BatchResultDto>

    companion object {
        fun create(
            baseUrl: String,
            client: OkHttpClient,
        ): MilestoneApi =
            Retrofit
                .Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(
                    NetworkJson.json.asConverterFactory("application/json".toMediaType()),
                ).build()
                .create(MilestoneApi::class.java)
    }
}

@Serializable
data class MilestoneCreateDto(
    val id: UUID,
    val targetKey: String,
    val catalogVersion: String,
    val runId: UUID,
    val cumulativeBeforeMeters: Double,
    val cumulativeAfterMeters: Double,
    val reachedAt: Instant,
)

@Serializable
data class MilestoneMutationDto(
    val mutationId: UUID,
    val action: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val create: MilestoneCreateDto? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val targetKey: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val celebratedAt: Instant? = null,
)

@Serializable
data class MilestoneBatchDto(
    val items: List<MilestoneMutationDto>,
    val contractVersion: String = "1.0.0",
)

@Serializable
data class MilestoneDto(
    val id: UUID,
    val targetKey: String,
    val catalogVersion: String,
    val runId: UUID,
    val cumulativeBeforeMeters: Double,
    val cumulativeAfterMeters: Double,
    val reachedAt: Instant,
    val celebratedAt: Instant?,
    val revision: Long,
    val updatedAt: Instant,
)

@Serializable
data class MilestonePageDto(
    val items: List<MilestoneDto>,
    val nextCursor: String,
    val hasMore: Boolean,
)
