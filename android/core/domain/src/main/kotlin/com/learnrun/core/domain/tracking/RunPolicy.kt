package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Tracking
import java.time.Instant

/** 엔진에 붙는 정책 종류. `runs.kind`에서 정한다. 003은 ASSESSMENT, 007은 INTERVAL을 Hilt `@IntoMap`으로 등록한다. */
enum class RunPolicyKey {
    STAGE,
    ASSESSMENT,
    INTERVAL,
    ;

    companion object {
        fun of(kind: RunKind): RunPolicyKey =
            when (kind) {
                RunKind.ASSESSMENT -> ASSESSMENT
                RunKind.INTERVAL -> INTERVAL
                RunKind.MAINTENANCE, RunKind.CHALLENGE -> STAGE
            }
    }
}

/** 정책별 시작 입력. 007은 `IntervalPlan`을 넘긴다. */
interface PolicyInput

data object NoPolicyInput : PolicyInput

/** 정책이 소유하는 상태. 엔진은 [RunPolicy.encodeState]로 직렬화해 `run_sessions.policyState`에 중간 저장한다. */
interface PolicyState

data object EmptyPolicyState : PolicyState

/** 정책별 화면 값. 007은 `IntervalView`(구간 종류·남은 시간·n/N·목표 범위). */
interface PolicyView

/** 이번 구간에서 켤 006 페이스 안내. 007 회복·워밍업·쿨다운은 빈 집합이다. */
enum class PaceCue {
    FIRST_KM,
    FAST,
    IN_RANGE,
    SWAY,

    // 느린 쪽 이탈·복귀 안내(FR-018, 2026-11-04). 인터벌은 켜지 않는다.
    SLOW,
}

/** 이번 달리기에서 끌 수 있는 006 기본 안내. 007은 인터벌 중 GOAL_COMPLETED를 끈다. */
enum class TrackingCue {
    GOAL_COMPLETED,
    SPLIT_KM,
}

/**
 * 시작 때 run 생성과 같은 Room 트랜잭션에 넣을 기록 보충값.
 * 007은 계획 `intervals`(실제 값 null)와 `intervalSummary` 구성 정보(결과 값 null)를 돌려준다.
 */
data class RecordSupplement(
    val intervals: List<Interval>,
    val intervalSummary: IntervalSummary? = null,
)

/** 엔진이 1초마다(그리고 [PolicyDecision.wakeAtMovingMs] 시점에) 정책에 넘기는 값. */
data class EngineTick(
    val at: Instant,
    val elapsedMs: Long,
    val movingMs: Long,
    val distanceMeters: Double,
    val paused: Boolean,
    // MotionDetector 멈춤 지속 시간. 자동 일시정지 설정과 관계없이 채운다(003 20초 멈춤 판정 입력).
    val stoppedForMs: Long,
    // 멈춤이 시작된 시각. 멈춘 상태가 아니면 null.
    val stoppedSince: Instant?,
    val currentContinuousMs: Long,
    val signalLost: Boolean,
    // 측정 20초 이하 앱 공백을 포함한 앱 공백 누적(이동 시간에 넣지 않은 시간).
    val appGapMs: Long,
    // 1초 tick이면 이번 초 샘플(시각은 그 초가 끝난 때). 예약 tick([PolicyDecision.wakeAtMovingMs])은 null이다.
    val sample: RunSample?,
    // 003 측정용. 멈춤·일시정지·앱 공백 구간의 합집합을 뺀 시간이며 일반 달리기는 null이다.
    val assessmentMovingMs: Long? = null,
)

/** 정책 결정. 매 호출 전체 값을 돌려준다. */
data class PolicyDecision(
    // 페이스 상태 판정 기준. null이면 페이스 안내를 끈다.
    val targetPace: PaceRange?,
    val paceCues: Set<PaceCue>,
    val voice: List<GuidanceRequest> = emptyList(),
    // 003 목표 도달·안전 상한·멈춤 20초. 확인 없이 종료한다.
    val finish: FinishReason? = null,
    val suggestFinish: Boolean = false,
    val view: PolicyView? = null,
    // 다음 1초 tick 전에 다시 불러야 할 이동 시간(007 구간 전환 ±2초).
    val wakeAtMovingMs: Long? = null,
    val disableCues: Set<TrackingCue> = emptySet(),
    val state: PolicyState,
    // 1Hz 샘플에 붙일 표시.
    val policyTag: String? = null,
)

/** 종료 때 정책이 돌려주는 tracking. 007은 intervals·completed, 003은 completed=null로 바꾼다. 다른 값은 그대로 둔다. */
data class PolicyResult(
    val tracking: Tracking,
)

/**
 * 003·007이 구현하는 엔진 확장점(contracts/run-session.md). 순수 함수로 짜고 시간은 인자로 받는다.
 * 정책은 RunSessionController를 직접 부르지 않는다. 일시정지 동안 엔진은 onTick의 이동 시간을 늘리지 않는다.
 */
interface RunPolicy {
    /** 시작 때 한 번 부른다. 정책별 구성은 [input]에 있다(007은 `IntervalPlan`). */
    fun initialRecord(
        input: PolicyInput,
        start: RunStartSnapshot,
    ): RecordSupplement? = null

    fun initialState(
        input: PolicyInput,
        start: RunStartSnapshot,
    ): PolicyState

    fun onTick(
        state: PolicyState,
        tick: EngineTick,
    ): PolicyDecision

    fun onEvent(
        state: PolicyState,
        event: RunEvent,
    ): PolicyDecision

    /** 008 신호(007만 쓴다). */
    fun onExternalSignal(
        state: PolicyState,
        signal: FatigueSignal,
    ): PolicyDecision

    fun finalize(
        state: PolicyState,
        tracking: Tracking,
        reason: FinishReason,
    ): PolicyResult

    /** 이어 달리기용 직렬화. 상태가 없는 정책은 null을 돌려준다. */
    fun encodeState(state: PolicyState): String? = null

    fun decodeState(
        text: String?,
        input: PolicyInput,
        start: RunStartSnapshot,
    ): PolicyState = initialState(input, start)
}

/**
 * 스테이지 달리기 기본 정책. 시작 조건의 목표 페이스로 모든 페이스 안내를 켜고, 완료 여부는 엔진 계산(FR-039)을 그대로 쓴다.
 */
object StageRunPolicy : RunPolicy {
    private data class State(
        val targetPace: PaceRange?,
    ) : PolicyState

    override fun initialState(
        input: PolicyInput,
        start: RunStartSnapshot,
    ): PolicyState = State(start.targetPace)

    override fun onTick(
        state: PolicyState,
        tick: EngineTick,
    ): PolicyDecision = decide(state)

    override fun onEvent(
        state: PolicyState,
        event: RunEvent,
    ): PolicyDecision = decide(state)

    override fun onExternalSignal(
        state: PolicyState,
        signal: FatigueSignal,
    ): PolicyDecision = decide(state)

    override fun finalize(
        state: PolicyState,
        tracking: Tracking,
        reason: FinishReason,
    ): PolicyResult = PolicyResult(tracking)

    private fun decide(state: PolicyState): PolicyDecision =
        PolicyDecision(
            targetPace = (state as? State)?.targetPace,
            paceCues = PaceCue.entries.toSet(),
            state = state,
        )
}
