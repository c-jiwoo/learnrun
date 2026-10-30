package com.learnrun.core.data.onboarding.remote

import com.learnrun.core.data.network.FakeServerStore
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.ErrorBodyDto
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.onboarding.OnboardingStep
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.util.UUID

/**
 * 서버 없이 `GET/PUT /me/onboarding` 계약대로 답하는 fake(fake flavor 전용, 운영 빌드에 들어가지 않는다).
 * - 시작 전 계정은 lastSavedStep=null, revision=0
 * - baseRevision이 다르면 409 REVISION_CONFLICT, 같은 mutationId에 다른 본문이면 409 MUTATION_CONFLICT
 * - lastSavedStep 감소는 409 ONBOARDING_STEP_DECREASED, COMPLETED 이후 변경은 409 ONBOARDING_ALREADY_COMPLETED
 * 프로필 필수 값 검사(422 ONBOARDING_INCOMPLETE)는 프로필을 모르는 fake라 하지 않는다.
 * [store]가 있으면 저장한 진행 상태와 mutation 결과를 파일에 남기고 만들 때 읽어 온다(S15P31E104-342).
 */
class FakeOnboardingApi(
    private val clock: Clock = SystemClock,
    val userId: UUID = UUID.fromString("00000000-0000-4000-8000-000000000001"),
    private val store: FakeServerStore? = null,
) : OnboardingApi {
    @Serializable
    private data class StoredMutation(
        val sent: OnboardingProgressMutationDto,
        val response: OnboardingProgressDto,
    )

    @Serializable
    private data class StoredState(
        val stored: OnboardingProgressDto?,
        val mutations: List<StoredMutation>,
    )

    private val lock = Any()
    private var stored: OnboardingProgressDto? = null
    private val mutations = mutableMapOf<UUID, Pair<OnboardingProgressMutationDto, OnboardingProgressDto>>()

    init {
        reload()
        // 001 US7 기록 초기화. 서버처럼 진행 상태를 지워 온보딩을 처음부터 다시 하게 한다.
        store?.onDataReset {
            synchronized(lock) {
                stored = null
                mutations.clear()
                store.write(STORE_NAME, StoredState.serializer(), StoredState(null, emptyList()))
            }
        }
    }

    /** [store] 파일을 다시 읽어 메모리 상태를 바꾼다. 015 반영 모드 되돌리기 뒤에도 부른다. 파일이 없으면 그대로 둔다. */
    fun reload() =
        synchronized(lock) {
            store?.read(STORE_NAME, StoredState.serializer())?.let { state ->
                stored = state.stored
                mutations.clear()
                state.mutations.forEach { mutations[it.sent.mutationId] = it.sent to it.response }
            }
        }

    /** 다음 PUT 한 번을 [code]·[errorCode]로 실패시킨다. */
    private var nextFailure: Pair<Int, String>? = null

    fun failNextPut(
        code: Int,
        errorCode: String,
    ) = synchronized(lock) { nextFailure = code to errorCode }

    fun storedProgress(): OnboardingProgressDto? = synchronized(lock) { stored }

    override suspend fun getOnboarding(): Response<OnboardingProgressDto> = synchronized(lock) { Response.success(current()) }

    override suspend fun putOnboarding(body: OnboardingProgressMutationDto): Response<OnboardingProgressDto> =
        synchronized(lock) {
            nextFailure?.let { (code, errorCode) ->
                nextFailure = null
                return error(code, errorCode)
            }
            mutations[body.mutationId]?.let { (sent, response) ->
                return if (sent == body) Response.success(response) else error(409, "MUTATION_CONFLICT")
            }
            val current = current()
            if (body.baseRevision != current.revision) return error(409, "REVISION_CONFLICT")
            if (current.completedAt != null) return error(409, "ONBOARDING_ALREADY_COMPLETED")
            if (stepOrder(body.progress.lastSavedStep) < stepOrder(current.lastSavedStep)) return error(409, "ONBOARDING_STEP_DECREASED")
            val next =
                with(body.progress) {
                    current.copy(
                        revision = current.revision + 1,
                        updatedAt = clock.now(),
                        lastSavedStep = lastSavedStep,
                        startedAt = startedAt,
                        lastSavedAt = lastSavedAt,
                        completedAt = completedAt,
                        runAnswerChoice = runAnswerChoice,
                        recommendedAxis = recommendedAxis,
                        axisKeptDefault = axisKeptDefault,
                        recommendedWeeklyFrequency = recommendedWeeklyFrequency,
                        weeklyFrequencyKeptDefault = weeklyFrequencyKeptDefault,
                        reminderOutcome = reminderOutcome,
                    )
                }
            stored = next
            mutations[body.mutationId] = body to next
            store?.write(
                STORE_NAME,
                StoredState.serializer(),
                StoredState(
                    next,
                    mutations.values.map { (sent, response) ->
                        StoredMutation(sent, response)
                    },
                ),
            )
            Response.success(next)
        }

    private fun current(): OnboardingProgressDto =
        stored ?: OnboardingProgressDto(
            userId = userId,
            revision = 0,
            updatedAt = clock.now(),
            lastSavedStep = null,
            startedAt = clock.now(),
            lastSavedAt = null,
            completedAt = null,
            runAnswerChoice = null,
            recommendedAxis = null,
            axisKeptDefault = null,
            recommendedWeeklyFrequency = null,
            weeklyFrequencyKeptDefault = null,
            reminderOutcome = null,
        )

    private fun stepOrder(step: String?): Int = step?.let { OnboardingStep.valueOf(it).ordinal } ?: -1

    private fun <T> error(
        code: Int,
        errorCode: String,
    ): Response<T> {
        val dto = ErrorDto(ErrorBodyDto(errorCode, errorCode.lowercase().replace('_', ' '), "fake-${UUID.randomUUID()}"))
        val raw =
            okhttp3.Response
                .Builder()
                .code(code)
                .message(errorCode)
                .protocol(Protocol.HTTP_1_1)
                .request(Request.Builder().url("http://fake.learnrun/api/v1/").build())
                .build()
        return Response.error(NetworkJson.json.encodeToString(ErrorDto.serializer(), dto).toResponseBody(JSON), raw)
    }

    private companion object {
        const val STORE_NAME = FakeServerStore.ONBOARDING
        val JSON = "application/json".toMediaType()
    }
}
