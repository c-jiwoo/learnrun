package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.SensitiveReason
import java.time.Instant

// 008 엔진 입력 타입(data-model 3·5절, contracts/live-coaching.md). 판정 요약은 001 FatigueEvaluation을 그대로 쓴다.

/** 5초 프레임 상태. 5초 안에 여럿이면 판정에서 더 많이 빼는 쪽(뒤 순서)을 따른다. */
enum class FrameState {
    RUNNING,
    PAUSED,
    STOPPED_EXCLUDED,

    // 저장 기록 재생의 APP_GAP도 여기로 온다. 1분 창을 끊는다.
    SIGNAL_LOST,
}

data class CadenceReading(
    val at: Instant,
    val spm: Double,
)

data class HeartRateReading(
    val at: Instant,
    val bpm: Int,
    val trusted: Boolean = true,
)

/**
 * 엔진의 5초 tick 입력. 달리는 중에는 [com.learnrun.core.domain.fatigue.input.LiveFrameAssembler]가 006 1Hz 샘플 5개로,
 * 재생에서는 [com.learnrun.core.domain.fatigue.input.RecordFrameSource]가 저장 기록으로 만든다.
 */
data class LiveRunFrame(
    // 묶은 마지막 샘플 시각. 단조 증가.
    val at: Instant,
    // 출발부터 누적한 값. 마지막 샘플 값이다.
    val movingMs: Long,
    val distanceMeters: Double,
    val state: FrameState,
    // 이 프레임 동안 늘어난 거리. 판정에서 빼는 샘플은 넣지 않는다.
    val routeDeltaMeters: Double,
    // 샘플별 GAP 페이스를 1초 거리로 바꿔 더한 값. GAP이 없는 샘플이 있으면 null.
    val gapDistanceMeters: Double?,
    // 출발 때와 같은 출처의 케이던스만.
    val cadence: List<CadenceReading>,
    // WATCH_LIVE 표본. trusted만 평균에 쓰고, 미신뢰 표본은 안전 안내 조건의 비율 계산에만 쓴다.
    val heartRate: List<HeartRateReading>,
    // 006이 샘플을 버렸으면 true. 1분 창에서 빼고 지속 시간을 늘리지 않는다.
    val dropped: Boolean,
)

/** 1분 창 지표. 창 경계와 페이스는 009 `MinutePaceSeries`가 정하고, 008은 케이던스·심박 평균을 붙인다. */
data class MinuteMetric(
    // 이동 시간 축 창 경계.
    val startMovingMs: Long,
    val endMovingMs: Long,
    val startedAt: Instant,
    val endedAt: Instant,
    val paceSecPerKm: Double?,
    // GAP이 없는 창이면 null.
    val gapPaceSecPerKm: Double?,
    val cadenceSpm: Double?,
    val heartRateBpm: Double?,
    val heartRateSampleCount: Int,
    val heartRateGapMs: Long = 0,
    val heartRateIrregular: Boolean = false,
) {
    /** 판정에 쓰는 페이스. GAP이 없으면 원 페이스로 판정한다(research 5절). */
    val judgedPaceSecPerKm: Double? get() = gapPaceSecPerKm ?: paceSecPerKm
}

/** 출발 전 체크인 중 008이 쓰는 값. */
data class CheckInSummary(
    val pain: Boolean,
    // 1~5
    val fatigue: Int,
)

/**
 * 출발 때 한 번 고정하는 판정 맥락(research 5절). 달리는 중 바뀌지 않아야 재생 결과가 같다.
 * 직전 기록 값이 비어 있으면 민감 조건에서 뺀다.
 */
data class FatigueContext(
    val runId: RunId,
    val runKind: RunKind,
    val mode: RunMode,
    val startedAt: Instant,
    val experience: Experience?,
    val birthYear: Int?,
    val checkIn: CheckInSummary?,
    // 직전 종료 기록의 체감 강도(1~5).
    val previousPerceivedExertion: Int?,
    // 직전 스테이지 달리기(MAINTENANCE·CHALLENGE)의 통과 여부.
    val previousStagePassed: Boolean?,
) {
    val sensitiveReasons: Set<SensitiveReason>
        get() =
            buildSet {
                if (checkIn?.pain == true) add(SensitiveReason.CHECKIN_PAIN)
                if (checkIn != null && checkIn.fatigue >= HIGH_LEVEL) add(SensitiveReason.CHECKIN_FATIGUE)
                if (previousPerceivedExertion != null && previousPerceivedExertion >= HIGH_LEVEL) add(SensitiveReason.PREV_RPE_HIGH)
                if (previousStagePassed == false) add(SensitiveReason.PREV_STAGE_FAILED)
            }

    val sensitive: Boolean get() = sensitiveReasons.isNotEmpty()

    private companion object {
        // 체크인 피로도·체감 강도 4~5를 높음으로 본다(FR-008).
        const val HIGH_LEVEL = 4
    }
}

/** `FatigueEngine.step` 한 번의 결과. 신호는 열릴 때와 닫힐 때 한 번씩 [opened]·[closed]에 들어간다. */
data class SignalUpdate(
    val at: Instant,
    val opened: List<FatigueSignal>,
    val closed: List<FatigueSignal>,
    // 지금 열려 있는 신호.
    val active: List<FatigueSignal>,
) {
    val changed: Boolean get() = opened.isNotEmpty() || closed.isNotEmpty()

    companion object {
        fun none(
            at: Instant,
            active: List<FatigueSignal> = emptyList(),
        ): SignalUpdate = SignalUpdate(at, emptyList(), emptyList(), active)
    }
}
