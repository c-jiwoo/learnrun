package com.learnrun.core.data.feedback

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.ErrorBodyDto
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.SystemClock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** debug 메뉴에서 고르는 fake 응답(010 tasks T017). 새로 보는 run부터 적용한다. */
enum class FakeFeedbackScenario {
    /** 300ms 뒤 문장 생성. */
    GENERATED,

    /** 17초 뒤 생성. 결과 화면 진입 15초가 지나 결과 화면에는 안 뜨고 011 상세에서만 보인다. */
    SLOW,
    FAILED,
    REJECTED,
    NO_CONSENT,
    PAUSED,

    /** 생성 뒤 운영자가 감춘 문장. */
    HIDDEN,

    /** 무효 측정. 요청 행을 만들지 않는다. */
    NOT_APPLICABLE,

    /** 동의를 철회한 뒤 시작한 run(quickstart 18). 바로 NO_CONSENT. */
    CONSENT_WITHDRAWN,

    /** 동의 문구가 바뀌고 재동의하기 전에 시작한 run(quickstart 19). 바로 NO_CONSENT. */
    CONSENT_VERSION_CHANGED,

    /** 재동의 뒤 시작한 run(quickstart 20). 300ms 뒤 문장 생성. 앞서 본 run은 고른 시나리오를 그대로 둬 소급하지 않는다. */
    RECONSENTED,
}

/**
 * 서버 없이 010 앱 endpoint 계약대로 답하는 fake(fake flavor 전용, 운영 빌드에 들어가지 않는다). fake는 run 동기화를 모르므로 runId를 처음
 * 조회하거나 보강 요청한 시각을 report 반영 시각으로 본다.
 * - [scenario]의 지연이 지나기 전에는 PENDING, 지나면 그 시나리오의 최종 상태
 * - 반응은 필드별로 처음 받은 non-null 값을 유지하고, 같은 mutationId에 다른 본문이면 409 MUTATION_CONFLICT
 * - 요청 행이 없으면 반응은 409 FEEDBACK_NOT_READY, 문장이 없으면 shown·helpful은 422 NOT_GENERATED
 */
class FakeFeedbackApi(
    private val clock: Clock = SystemClock,
) : FeedbackApi {
    private val lock = Any()
    private val runs = linkedMapOf<UUID, Pair<Instant, FakeFeedbackScenario>>()
    private val reactions = mutableMapOf<UUID, FeedbackReactionDto>()
    private val mutations = mutableMapOf<UUID, Pair<FeedbackReactionPutDto, FeedbackReactionDto>>()

    /** 새로 보는 run에 쓸 응답. debug 메뉴가 바꾼다. */
    @Volatile
    var scenario: FakeFeedbackScenario = FakeFeedbackScenario.GENERATED

    override suspend fun getRunFeedback(runId: UUID): Response<FeedbackViewDto> =
        synchronized(lock) {
            val (createdAt, chosen) = track(runId)
            if (chosen == FakeFeedbackScenario.NOT_APPLICABLE) return error(404, "FEEDBACK_NOT_FOUND")
            Response.success(view(runId, createdAt, chosen))
        }

    override suspend fun ensureRunFeedback(runId: UUID): Response<FeedbackViewDto> =
        synchronized(lock) {
            val existed = runId in runs
            val (createdAt, chosen) = track(runId)
            if (chosen == FakeFeedbackScenario.NOT_APPLICABLE) return error(422, "NOT_APPLICABLE")
            val view = view(runId, createdAt, chosen)
            if (existed) Response.success(view) else Response.success(202, view)
        }

    override suspend fun putFeedbackReaction(
        runId: UUID,
        body: FeedbackReactionPutDto,
    ): Response<FeedbackReactionDto> =
        synchronized(lock) {
            mutations[body.mutationId]?.let { (sent, merged) ->
                return if (sent == body) Response.success(merged) else error(409, "MUTATION_CONFLICT")
            }
            val (createdAt, chosen) = runs[runId] ?: return error(409, "FEEDBACK_NOT_READY")
            val generated = view(runId, createdAt, chosen).status == FakeFeedbackScenario.GENERATED.name
            if (!generated && (body.shownOnResultAt != null || body.helpfulAt != null)) return error(422, "NOT_GENERATED")
            val current = reactions[runId] ?: FeedbackReactionDto(runId, null, null, null)
            val merged =
                current.copy(
                    resultOpenedAt = current.resultOpenedAt ?: body.resultOpenedAt,
                    shownOnResultAt = current.shownOnResultAt ?: body.shownOnResultAt,
                    helpfulAt = current.helpfulAt ?: body.helpfulAt,
                )
            if (merged.helpfulAt != null && merged.shownOnResultAt == null) return error(422, "NOT_SHOWN_ON_RESULT")
            reactions[runId] = merged
            mutations[body.mutationId] = body to merged
            Response.success(merged)
        }

    override suspend fun listFeedbackChanges(
        cursor: String?,
        limit: Int,
    ): Response<FeedbackPageDto> =
        synchronized(lock) {
            val items =
                runs
                    .filterValues { (_, chosen) -> chosen != FakeFeedbackScenario.NOT_APPLICABLE }
                    .map { (runId, value) -> view(runId, value.first, value.second) }
            Response.success(FeedbackPageDto(items = items, nextCursor = "fake-${items.size}", hasMore = false))
        }

    /** 테스트·debug용: 지금까지 받은 반응. */
    fun storedReaction(runId: UUID): FeedbackReactionDto? = synchronized(lock) { reactions[runId] }

    private fun track(runId: UUID): Pair<Instant, FakeFeedbackScenario> = runs.getOrPut(runId) { clock.now() to scenario }

    private fun view(
        runId: UUID,
        createdAt: Instant,
        chosen: FakeFeedbackScenario,
    ): FeedbackViewDto {
        val delay = delayOf(chosen)
        val completedAt = createdAt.plus(delay)
        if (clock.now().isBefore(completedAt)) {
            return FeedbackViewDto(runId, "PENDING", emptyList(), false, createdAt, null, 0, createdAt)
        }
        val generated = chosen in GENERATING
        return FeedbackViewDto(
            runId = runId,
            status = if (generated) FakeFeedbackScenario.GENERATED.name else serverStatus(chosen),
            sentences = if (generated) SENTENCES else emptyList(),
            displayOnResult = generated && delay <= DISPLAY_DEADLINE,
            requestedAt = createdAt,
            generatedAt = if (generated || chosen == FakeFeedbackScenario.HIDDEN) completedAt else null,
            revision = 1,
            updatedAt = completedAt,
        )
    }

    private fun delayOf(chosen: FakeFeedbackScenario): Duration =
        when (chosen) {
            FakeFeedbackScenario.SLOW -> Duration.ofSeconds(17)
            FakeFeedbackScenario.PAUSED, FakeFeedbackScenario.NOT_APPLICABLE -> Duration.ZERO
            in NO_CONSENT_SCENARIOS -> Duration.ZERO
            else -> Duration.ofMillis(300)
        }

    // 동의 시나리오는 서버 상태 NO_CONSENT로 답한다(서버 실패 사유는 앱 응답에 없다).
    private fun serverStatus(chosen: FakeFeedbackScenario): String =
        if (chosen in NO_CONSENT_SCENARIOS) FakeFeedbackScenario.NO_CONSENT.name else chosen.name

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
        val JSON = "application/json".toMediaType()
        val DISPLAY_DEADLINE: Duration = Duration.ofSeconds(15)
        val SENTENCES = listOf("오늘 목표 페이스 안에서 92% 달렸어요.")
        val GENERATING = setOf(FakeFeedbackScenario.GENERATED, FakeFeedbackScenario.SLOW, FakeFeedbackScenario.RECONSENTED)
        val NO_CONSENT_SCENARIOS =
            setOf(FakeFeedbackScenario.NO_CONSENT, FakeFeedbackScenario.CONSENT_WITHDRAWN, FakeFeedbackScenario.CONSENT_VERSION_CHANGED)
    }
}
