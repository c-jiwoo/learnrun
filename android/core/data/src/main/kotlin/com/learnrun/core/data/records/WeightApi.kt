@file:UseSerializers(InstantSerializer::class, UuidSerializer::class, LocalDateSerializer::class)

package com.learnrun.core.data.records

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.InstantSerializer
import com.learnrun.core.data.network.dto.LocalDateSerializer
import com.learnrun.core.data.network.dto.UuidSerializer
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightRecordSource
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
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

interface WeightApi {
    @GET("me/weights")
    suspend fun list(
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int = 100,
    ): Response<WeightPageDto>

    @POST("me/weights:sync")
    suspend fun sync(
        @Body body: WeightBatchDto,
    ): Response<BatchResultDto>

    companion object {
        fun create(
            baseUrl: String,
            client: OkHttpClient,
            sessionToken: (() -> Pair<Id, String>?)? = null,
        ): WeightApi {
            if (sessionToken != null) {
                val unbound = create(baseUrl, client)
                return object : WeightApi by unbound, AccountScopedWeightApi {
                    override fun forAccount(userId: Id): WeightApi =
                        create(
                            baseUrl,
                            client
                                .newBuilder()
                                .addNetworkInterceptor { chain ->
                                    // Authenticator가 재시도해도 다른 계정 토큰으로 이전 본문을 보내지 않는다.
                                    val session = sessionToken()
                                    if (session == null || session.first != userId ||
                                        chain.request().header("Authorization") != "Bearer ${session.second}"
                                    ) {
                                        throw IOException("weight account changed")
                                    }
                                    chain.proceed(chain.request())
                                }.build(),
                        )
                }
            }
            return Retrofit
                .Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(
                    NetworkJson.json.asConverterFactory("application/json".toMediaType()),
                ).build()
                .create(WeightApi::class.java)
        }
    }
}

/** 실제 전송 시점과 인증 갱신 뒤에도 요청을 시작한 계정에 묶는다. */
interface AccountScopedWeightApi {
    fun forAccount(userId: Id): WeightApi
}

@Serializable
data class WeightCreateDto(
    val id: UUID,
    val measuredAt: Instant,
    val zoneId: String,
    val localDate: LocalDate,
    val weightKg: Double,
    val source: WeightRecordSource,
    val entryPoint: WeightEntryPoint,
    val externalRecordId: String?,
)

@Serializable
data class WeightMutationDto(
    val mutationId: UUID,
    val record: WeightCreateDto,
)

@Serializable
data class WeightBatchDto(
    val items: List<WeightMutationDto>,
    val contractVersion: String = "1.0.0",
)

@Serializable
data class WeightDto(
    val id: UUID,
    val measuredAt: Instant,
    val zoneId: String,
    val localDate: LocalDate,
    val weightKg: Double,
    val source: WeightRecordSource,
    val entryPoint: WeightEntryPoint,
    val externalRecordId: String?,
    val userId: UUID,
    val createdAt: Instant,
    val revision: Long,
    val updatedAt: Instant,
)

@Serializable
data class WeightPageDto(
    val items: List<WeightDto>,
    val nextCursor: String,
    val hasMore: Boolean,
)
