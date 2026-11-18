package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant

// 008 공개 계약(contracts/live-coaching.md 2.1.0). 구현은 feature/fatigue에 둔다.

/**
 * 달리는 중 신호. 006 엔진이 [events]를 구독해 `RunPolicy.onExternalSignal`로 넘기고, 009는 [observe]로 지금 상태를 읽는다.
 * 둘 다 프로세스 안 값이며 저장 원본은 001 `RunRecord.fatigueSignals`다.
 */
interface FatigueSignalSource {
    /** 신호가 열릴 때와 닫힐 때(endedAt 채움) 한 번씩. replay 0, buffer 16. 놓친 값은 [observe]로 읽는다. */
    val events: SharedFlow<FatigueSignal>

    fun observe(runId: RunId): StateFlow<SignalSnapshot>
}

data class SignalSnapshot(
    val runId: RunId,
    // 열린 신호 포함.
    val signals: List<FatigueSignal>,
    // 종료된 세션의 관찰자에게 정리를 알린다. 저장된 최종 결과는 repository에서 읽는다.
    val closed: Boolean = false,
) {
    /** 한 번이라도 FATIGUE·OVERLOAD가 있었으면 true(009 RP-04). */
    val hasFatigueOrOverload: Boolean
        get() = signals.any { it.kind == FatigueSignalKind.FATIGUE || it.kind == FatigueSignalKind.OVERLOAD }
}

/**
 * 종료 계산 port. 009 `FinalizeRunResultUseCase`가 DEM GAP 확정 뒤 한 번 부른다.
 * 같은 runId로 다시 부르면 저장된 값을 돌려주고 다시 쓰지 않는다.
 */
interface FatigueFinalizer {
    suspend fun finish(runId: RunId): DomainResult<FatigueEvaluation>
}

/** 한 tick에 하나만 요청한다. 순서가 앞일수록 먼저다(멈춤 > 과강도 > 피로 > 걷기 권유). */
enum class CoachingPriority {
    STOP,
    OVERLOAD,
    FATIGUE,
    WALK,
}

/** 코칭 정책이 고른 안내 하나. 006 `GuidanceRequest`로 바꿔 요청한다. */
data class CoachingDecision(
    val phraseKey: String,
    val priority: CoachingPriority,
    val triggerSignalId: Id,
    // 신호 판정 시각. 요청 만료 시각은 여기에 speechDeadlineMs를 더한다.
    val decidedAt: Instant,
    // fatigue.cadence만 true.
    val metronomeRequested: Boolean,
)
