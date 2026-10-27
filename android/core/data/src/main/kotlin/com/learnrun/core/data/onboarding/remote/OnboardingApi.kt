@file:UseSerializers(InstantSerializer::class, UuidSerializer::class)

package com.learnrun.core.data.onboarding.remote

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.InstantSerializer
import com.learnrun.core.data.network.dto.UuidSerializer
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.onboarding.OnboardingProgress
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.ReminderOutcome
import com.learnrun.core.domain.onboarding.RunAnswerChoice
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PUT
import java.time.Instant
import java.util.UUID

/**
 * 002 contracts/onboarding-api.yaml `/api/v1/me/onboarding`. 001 [com.learnrun.core.data.network.FoundationApi]처럼
 * 상태 코드를 호출한 쪽이 판단하도록 [Response]로 받는다. fake flavor는 FakeOnboardingApi로 구현한다.
 */
interface OnboardingApi {
    @GET("me/onboarding")
    suspend fun getOnboarding(): Response<OnboardingProgressDto>

    @PUT("me/onboarding")
    suspend fun putOnboarding(
        @Body body: OnboardingProgressMutationDto,
    ): Response<OnboardingProgressDto>

    companion object {
        fun create(
            baseUrl: String,
            client: OkHttpClient,
        ): OnboardingApi =
            Retrofit
                .Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(NetworkJson.json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(OnboardingApi::class.java)
    }
}

/** openapi OnboardingProgressFields. 모든 키가 required이고 값만 null일 수 있다. */
@Serializable
data class OnboardingProgressFieldsDto(
    val lastSavedStep: String?,
    val startedAt: Instant,
    val lastSavedAt: Instant?,
    val completedAt: Instant?,
    val runAnswerChoice: String?,
    val recommendedAxis: String?,
    val axisKeptDefault: Boolean?,
    val recommendedWeeklyFrequency: Int?,
    val weeklyFrequencyKeptDefault: Boolean?,
    val reminderOutcome: String?,
)

/** openapi OnboardingProgress(allOf: Fields + userId·revision·updatedAt). */
@Serializable
data class OnboardingProgressDto(
    val userId: UUID,
    val revision: Long,
    val updatedAt: Instant,
    val lastSavedStep: String?,
    val startedAt: Instant,
    val lastSavedAt: Instant?,
    val completedAt: Instant?,
    val runAnswerChoice: String?,
    val recommendedAxis: String?,
    val axisKeptDefault: Boolean?,
    val recommendedWeeklyFrequency: Int?,
    val weeklyFrequencyKeptDefault: Boolean?,
    val reminderOutcome: String?,
    // 현재 서버는 온보딩 change log를 제공하지 않는다. 확장 응답에 있으면 메타데이터로 보관한다.
    val changeSeq: Long? = null,
) {
    /** 목록 밖 enum 값이면 null. 서버가 새 단계를 더했는데 앱이 모르는 경우라 복원하지 않는다. */
    fun toDomain(): OnboardingProgress? =
        runCatching {
            OnboardingProgress(
                userId = Id(userId),
                lastSavedStep = lastSavedStep?.let(OnboardingStep::valueOf),
                startedAt = startedAt,
                lastSavedAt = lastSavedAt,
                completedAt = completedAt,
                runAnswerChoice = runAnswerChoice?.let(RunAnswerChoice::valueOf),
                recommendedAxis = recommendedAxis?.let(Axis::valueOf),
                axisKeptDefault = axisKeptDefault,
                recommendedWeeklyFrequency = recommendedWeeklyFrequency,
                weeklyFrequencyKeptDefault = weeklyFrequencyKeptDefault,
                reminderOutcome = reminderOutcome?.let(ReminderOutcome::valueOf),
            )
        }.getOrNull()

    fun fields(): OnboardingProgressFieldsDto =
        OnboardingProgressFieldsDto(
            lastSavedStep,
            startedAt,
            lastSavedAt,
            completedAt,
            runAnswerChoice,
            recommendedAxis,
            axisKeptDefault,
            recommendedWeeklyFrequency,
            weeklyFrequencyKeptDefault,
            reminderOutcome,
        )
}

@Serializable
data class OnboardingProgressMutationDto(
    val mutationId: UUID,
    val baseRevision: Long,
    val progress: OnboardingProgressFieldsDto,
)

fun OnboardingProgress.toFieldsDto(): OnboardingProgressFieldsDto =
    OnboardingProgressFieldsDto(
        lastSavedStep = lastSavedStep?.name,
        startedAt = startedAt,
        lastSavedAt = lastSavedAt,
        completedAt = completedAt,
        runAnswerChoice = runAnswerChoice?.name,
        recommendedAxis = recommendedAxis?.name,
        axisKeptDefault = axisKeptDefault,
        recommendedWeeklyFrequency = recommendedWeeklyFrequency,
        weeklyFrequencyKeptDefault = weeklyFrequencyKeptDefault,
        reminderOutcome = reminderOutcome?.name,
    )
