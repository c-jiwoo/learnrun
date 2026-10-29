package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchResultDto
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import java.time.LocalDate

interface StageApi {
    @GET("me/stage-ladders")
    suspend fun listLadders(): Response<StageLadderPageDto>

    @POST("me/stage-ladders:sync")
    suspend fun syncLadders(
        @Body body: StageLadderBatchDto,
    ): Response<BatchResultDto>

    @GET("me/weekly-run-guides")
    suspend fun listWeeklyGuides(
        @Query("from") from: LocalDate? = null,
        @Query("to") to: LocalDate? = null,
    ): Response<WeeklyRunGuidePageDto>

    @POST("me/weekly-run-guides:sync")
    suspend fun syncWeeklyGuides(
        @Body body: WeeklyRunGuideBatchDto,
    ): Response<BatchResultDto>

    companion object {
        fun create(
            baseUrl: String,
            client: OkHttpClient,
        ): StageApi =
            Retrofit
                .Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(NetworkJson.json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(StageApi::class.java)
    }
}
