package com.learnrun.core.domain.port

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RecommendationKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.Instant

/**
 * 010 AI 피드백 port(010 contracts/android-interfaces.md). 앱은 runId만 서버에 넘긴다. 001이 `observe`·`request`를 선언했고
 * 010이 나머지를 더했다. 009 결과 화면과 011 기록 상세가 쓴다.
 *
 * 결과 화면 표시 한도 15초는 AI 자리가 결과 화면에 처음 들어온 시각(`resultOpenedAt`)부터 센다(010 spec Clarifications 2026-10-22).
 */
interface FeedbackRepository {
    /** Room 결과·반응과 로컬 동의·run 동기화 상태를 합쳐 내보낸다. 행이 없으면 [FeedbackView.Waiting]. */
    fun observe(runId: RunId): Flow<FeedbackView>

    /** run report가 서버에 반영됐는데 상태를 받지 못했을 때만 부르는 멱등 보강 요청. 화면 재열람에서 부르지 않는다. */
    suspend fun request(runId: RunId): DomainResult<Unit>

    /**
     * 결과 화면이 보이는 동안 1초 간격으로 서버 상태를 받아 Room에 쓴다. 최종 상태를 받거나 [until]이 지나면 멈추고, 화면을 나가면 호출한 쪽이
     * 돌려받은 [Job]을 취소한다. run이 아직 서버에 없으면 polling하지 않고 동기화를 기다린다(research R9).
     */
    fun startResultPolling(
        runId: RunId,
        until: Instant,
        scope: CoroutineScope,
    ): Job

    /**
     * 009 결과 화면에 AI 자리가 있는 run인지. 측정(003) run은 009가 곧바로 003 측정 결과 화면으로 넘기고 그 화면에는 AI 자리가 없어
     * false다. false면 결과 화면 진입·노출 기록과 polling을 만들지 않는다(010 spec Clarifications 2026-10-30).
     */
    suspend fun opensOnResultScreen(runId: RunId): Boolean = true

    /**
     * 동의 상태 run의 AI 자리가 결과 화면에 들어왔음을 남긴다. 처음 한 번만 저장하고, 이미 있으면 바꾸지 않는다. 저장된(처음) 시각을 돌려주며
     * 호출한 쪽은 이 시각 + 15초까지만 기다린다. `ConsentOff`·`NOT_APPLICABLE`이면 부르지 않는다.
     */
    suspend fun markResultOpened(
        runId: RunId,
        at: Instant,
    ): Instant

    /** 결과 화면에서 문장이 처음 보인 시각. 처음 한 번만 저장한다. */
    suspend fun markShownOnResult(
        runId: RunId,
        at: Instant,
    )

    /** "도움이 됐어요". 결과 화면에서 문장을 본 뒤에만 받고, 이미 눌렀으면 아무것도 하지 않는다. */
    suspend fun markHelpful(
        runId: RunId,
        at: Instant,
    ): DomainResult<Unit>

    /**
     * 011 상세를 열 때 부른다. 서버에 반영된 동의 run인데 결과가 아직 없거나 진행 중이면 서버 상태를 한 번 받아 Room에 쓴다. 결과 화면 polling이
     * 한도에 끝난 뒤 생성된 문장을 앱 재시작 없이 받기 위해서다. 같은 run은 짧은 간격 안에 다시 묻지 않는다(010 research R9, 2026-10-30).
     */
    suspend fun refreshPending(runId: RunId) {}

    /** `GET /me/feedback?cursor` 증분 조회로 Room을 채운다. 001 SyncCoordinator가 run 동기화 뒤에 부른다. */
    suspend fun syncChanges(): DomainResult<Unit>

    /**
     * 018 US8 홈 배치 요약 카드의 대상. 지금 계정의 가장 최근 유효한 첫 측정(003, FIRST) run과 저장된 기록 유지·기록 도전 run이 있는지를
     * 내보낸다. 첫 측정이 없으면 null이다. 요약 자체는 [observe]로 읽고, 이 흐름은 생성 요청을 보내지 않는다(018 FR-047).
     */
    fun observePlacementCandidate(): Flow<PlacementCandidate?> = flowOf(null)
}

/**
 * 018 US8 배치 요약을 홈에 보일 수 있는 첫 측정 run.
 *
 * @property stageRunSaved 기록 유지·기록 도전 run이 하나라도 저장됐는지. true면 홈 카드를 다시 보이지 않는다(018 FR-047).
 */
data class PlacementCandidate(
    val runId: RunId,
    val stageRunSaved: Boolean,
)

/**
 * 018 US7 결과 화면 추천에 붙는 AI 이유. 서버가 이유를 만들 때 본 추천([basisKind]·[basisReasons])을 같이 내려준다. 화면은 지금 추천과
 * 같을 때만 그린다([com.learnrun.core.domain.report.coaching.RecommendationReasonMatcher]).
 *
 * @property basisReasons 009 억제 사유 코드(`RecommendationReason` 이름). 기록 도전이면 비어 있다.
 * @property basisLevelStage 결과 수준 안내(009 FR-044) 이유면 이유를 만들 때 본 안내 단계(018 T120). 추천 이유면 null
 */
data class RecommendationReasonText(
    val text: String,
    val basisKind: RecommendationKind,
    val basisReasons: Set<String>,
    val basisLevelStage: Int? = null,
)

/**
 * 018 세 칸 러닝 리포트. 화면은 "잘한 점 → 아쉬운 점 → 다음엔" 순서로만 그린다(018 FR-006·FR-007).
 *
 * @property good 잘한 점
 * @property shortfall 아쉬운 점
 * @property next 다음엔
 */
data class ReportSections(
    val good: String,
    val shortfall: String,
    val next: String,
)

/** 010 android-interfaces의 FeedbackView. */
sealed interface FeedbackView {
    /** 행 없음, PENDING, REQUESTING, run 미반영. */
    data object Waiting : FeedbackView

    /**
     * 검사를 통과한 문장. 010 문장형(`SENTENCES_V1`)은 [sentences]만, 018 세 칸(`SECTIONS_V1`)은 [sections]만 채운다.
     *
     * @property displayOnResult 서버 보조 지표(생성 지연 15초 이내). 결과 화면 표시 판단에는 쓰지 않는다.
     * @property shownOnResultAt 결과 화면에서 처음 보인 시각. 다시 열면 이 값이 있는 run만 결과 화면에 문장을 보여 준다.
     * @property sections 세 칸 리포트(018 contracts/android-interfaces.md). 문장형 결과면 null이다.
     * @property placement 첫 측정 배치 요약(018 FR-043). true면 세 칸을 "측정 결과 / 이렇게 정했어요 / 스테이지 1은"으로 읽는다.
     */
    data class Ready(
        val sentences: List<String>,
        val displayOnResult: Boolean,
        val generatedAt: Instant,
        val helpful: Boolean,
        val shownOnResultAt: Instant? = null,
        val sections: ReportSections? = null,
        val recommendationReason: RecommendationReasonText? = null,
        val placement: Boolean = false,
    ) : FeedbackView

    /** NO_CONSENT, 시작 snapshot에 AI 동의 참조가 없음, 또는 로컬 동의가 GRANTED가 아님. */
    data object ConsentOff : FeedbackView

    data class Empty(
        val reason: FeedbackEmptyReason,
    ) : FeedbackView
}

enum class FeedbackEmptyReason {
    FAILED,
    TIMED_OUT,
    REJECTED,
    PAUSED,
    HIDDEN,

    /** 무효 측정. 009가 003 결과 흐름을 보여 주므로 자리 자체를 그리지 않는다. */
    NOT_APPLICABLE,
}
