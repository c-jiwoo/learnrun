package com.learnrun.core.domain.interval

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalExcludedReason
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.PolicyView
import java.time.Instant

/*
 * 007 인터벌 타입(data-model 1·2절, contracts/interval-plan.md).
 * 저장 모델은 001 model.run 것을 그대로 쓴다. 구간 기록은 [Interval], 요약·조정 내역은
 * model.run.IntervalSummary·IntervalAdjustment, 종류·출처는 [IntervalVariant]·[IntervalSource]다.
 * 여기에는 001에 없는 구성·입력·달리는 중 상태·화면 상태만 둔다.
 */

/** 구간 종류. 001 [IntervalKind]와 같다. */
typealias SegmentKind = IntervalKind

/** 구간 판정 제외 사유. 001 계약 1.1.0 [IntervalExcludedReason] 코드와 같고, 여러 개면 선언 순서의 첫 번째를 남긴다. */
typealias ExcludedReason = IntervalExcludedReason

/** `IntervalPlanner.build`가 거절할 때 쓰는 Validation 코드. */
object IntervalValidationCodes {
    const val NOT_INTERVAL = "NOT_INTERVAL"
    const val WATCH_ONLY_NOT_ALLOWED = "WATCH_ONLY_NOT_ALLOWED"
}

/** 심박 구간 기준(013 FR-031). 휴대폰+워치만 있다. 나이가 없으면 190에 [estimated]=true. */
data class HeartRateBasis(
    val maxHeartRate: Int,
    val estimated: Boolean,
) {
    fun validate(): DomainResult<HeartRateBasis> = validated { atLeast(maxHeartRate, 1, "maxHeartRate") }
}

/** `IntervalPlanner.build` 입력(contracts/interval-plan.md). 004·005·013 값을 005가 모아 넘긴다. */
data class IntervalPlanInput(
    // 이번에 고른 종류. INTERVAL이 아니면 NOT_INTERVAL로 거절한다.
    val selectedKind: RunKind,
    val source: IntervalSource,
    val experience: Experience,
    val selectedStageNumber: Int,
    val stageTargetPace: PaceRange,
    // WATCH면 WATCH_ONLY_NOT_ALLOWED로 거절한다.
    val mode: RunMode,
    // PHONE_WATCH일 때만 있다.
    val heartRateBasis: HeartRateBasis?,
)

/** 구간 하나의 계획. 시작할 때 001 [Interval]의 계획 필드로 들어간다. */
data class IntervalSegmentPlan(
    val index: Int,
    val kind: SegmentKind,
    val plannedMs: Long,
    // FAST만 있다.
    val targetPace: PaceRange?,
    // 휴대폰+워치의 FAST(Z4)·RECOVERY(Z2)만 있다.
    val targetHeartRateMin: Int?,
    val targetHeartRateMax: Int?,
) {
    fun validate(): DomainResult<IntervalSegmentPlan> =
        validated {
            atLeast(index, 0, "index")
            atLeast(plannedMs, 1, "plannedMs")
            if (kind == SegmentKind.FAST) {
                required(targetPace, "targetPace")
            } else {
                absent(targetPace, "targetPace")
            }
            targetPace?.let { nested("targetPace", it.validate()) }
            if (kind == SegmentKind.FAST || kind == SegmentKind.RECOVERY) {
                check((targetHeartRateMin == null) == (targetHeartRateMax == null), "targetHeartRateMax", ValidationCodes.REQUIRED)
            } else {
                absent(targetHeartRateMin, "targetHeartRateMin")
                absent(targetHeartRateMax, "targetHeartRateMax")
            }
            atLeast(targetHeartRateMin, 1, "targetHeartRateMin")
            atLeast(targetHeartRateMax, 1, "targetHeartRateMax")
            if (targetHeartRateMin != null && targetHeartRateMax != null) {
                check(targetHeartRateMin <= targetHeartRateMax, "targetHeartRateMin", ValidationCodes.OUT_OF_RANGE)
            }
        }

    /** 시작 때 저장할 001 [Interval]. 실제 값은 모두 비어 있다. */
    fun toPlannedInterval(): Interval =
        Interval(
            index = index,
            kind = kind,
            plannedMs = plannedMs,
            targetPace = targetPace,
            targetHeartRateMin = targetHeartRateMin,
            targetHeartRateMax = targetHeartRateMax,
            adjusted = false,
            originalTargetPace = null,
            startedAt = null,
            endedAt = null,
            movingMs = null,
            averagePaceSecPerKm = null,
            inRangeTimeRatio = null,
            inHeartRateRangeRatio = null,
            excluded = false,
            excludedReason = null,
        )
}

/** 인터벌 구성(data-model 1절). 시작 전 `IntervalPlanner`가 만들고 달리는 중에는 바꾸지 않는다. 006 `RunStartRequest.policyInput`으로 넘긴다. */
data class IntervalPlan(
    val variant: IntervalVariant,
    val source: IntervalSource,
    // 이번 달리기 선택 단계의 범위. 회복 달성률 기준이다.
    val stageTargetPace: PaceRange,
    val heartRateBasis: HeartRateBasis?,
    val segments: List<IntervalSegmentPlan>,
    val ruleVersion: String,
) : PolicyInput {
    val totalPlannedMs: Long get() = segments.sumOf { it.plannedMs }

    /** 빠른 구간 횟수. 화면 "1/6"의 분모다. */
    val repetitions: Int get() = segments.count { it.kind == SegmentKind.FAST }

    val fastLabel: String get() = if (variant == IntervalVariant.WALK_RUN) "달리기" else "빠르게"

    val recoveryLabel: String get() = if (variant == IntervalVariant.WALK_RUN) "걷기" else "천천히 또는 걷기"

    fun validate(): DomainResult<IntervalPlan> =
        validated {
            nested("stageTargetPace", stageTargetPace.validate())
            heartRateBasis?.let { nested("heartRateBasis", it.validate()) }
            check(ruleVersion.isNotBlank(), "ruleVersion", ValidationCodes.REQUIRED)
            check(segments.isNotEmpty(), "segments", ValidationCodes.REQUIRED)
            nestedEach("segments", segments) { it.validate() }
            check(segments.map { it.index } == segments.indices.toList(), "segments", ValidationCodes.ORDER)
            check(repetitions >= 1, "segments", ValidationCodes.REQUIRED)
            check(repetitions == segments.count { it.kind == SegmentKind.RECOVERY }, "segments", ValidationCodes.MISMATCH)
            if (heartRateBasis == null) {
                segments.forEachIndexed { i, segment -> absent(segment.targetHeartRateMin, "segments[$i].targetHeartRateMin") }
            } else {
                // 휴대폰+워치면 빠른·회복 구간마다 목표 심박이 있어야 한다(FR-005).
                segments.forEachIndexed { i, segment ->
                    if (segment.kind == SegmentKind.FAST || segment.kind == SegmentKind.RECOVERY) {
                        required(segment.targetHeartRateMin, "segments[$i].targetHeartRateMin")
                        required(segment.targetHeartRateMax, "segments[$i].targetHeartRateMax")
                    }
                }
            }
        }
}

/** 구간 상태. 일시정지는 상태를 바꾸지 않는다. */
enum class SegmentStatus {
    PLANNED,
    ACTIVE,
    DONE,

    // 빠른 구간을 과강도로 일찍 끝냄. 끝난 구간으로 센다.
    CUT,

    // 달리기 종료 때 진행 중이던 구간.
    UNFINISHED,
}

/**
 * 달리는 중 정책 상태(data-model 2절). 006 run_sessions.policyState에 JSON으로 저장하고 복구 때 되살린다.
 * 시간은 엔진 이동 시간(ms) 기준이다.
 */
data class IntervalPolicyState(
    // 모든 구간이 끝나면 segments.size.
    val currentIndex: Int,
    val segmentStartMovingMs: Long,
    val plannedMsOverride: Long?,
    val preAnnounced: Boolean,
    // 피로 조정 누적(0, 20, 40). 다음 빠른 구간부터 적용.
    val paceOffsetSecPerKm: Int,
    val adjustmentCount: Int,
    val handledSignalIds: Set<Id>,
    val finishSuggested: Boolean,
    val segmentStatus: List<SegmentStatus>,
) {
    val finished: Boolean get() = currentIndex >= segmentStatus.size

    fun validate(): DomainResult<IntervalPolicyState> =
        validated {
            inRange(currentIndex, 0..segmentStatus.size, "currentIndex")
            atLeast(segmentStartMovingMs, 0, "segmentStartMovingMs")
            atLeast(plannedMsOverride, 1, "plannedMsOverride")
            atLeast(paceOffsetSecPerKm, 0, "paceOffsetSecPerKm")
            atLeast(adjustmentCount, 0, "adjustmentCount")
            check(segmentStatus.isNotEmpty(), "segmentStatus", ValidationCodes.REQUIRED)
            check(segmentStatus.count { it == SegmentStatus.ACTIVE } <= 1, "segmentStatus", ValidationCodes.DUPLICATE)
            // 깨진 복구 값(음수 등)에서 예외 대신 검증 실패를 돌려주도록 범위 안에서만 읽는다.
            if (currentIndex in segmentStatus.indices) {
                check(segmentStatus[currentIndex] == SegmentStatus.ACTIVE, "segmentStatus", ValidationCodes.MISMATCH)
            }
        }
}

/**
 * 006 달리기 화면이 `policyView`로 받아 `IntervalRunPanel`에 넘기는 값(contracts/interval-plan.md).
 * [index]/[total]은 빠른 구간 기준 "1/6"이다. 워밍업은 0, 회복은 직전 빠른 구간 번호다.
 */
data class IntervalView(
    val kind: SegmentKind,
    val label: String,
    val remainingMs: Long,
    val index: Int,
    val total: Int,
    // FAST만 있다.
    val targetPace: PaceRange?,
    val targetHeartRate: IntRange?,
    // `IntervalSegmentsReader`가 [ActiveSegment]를 만들 때 쓰는 구간 위치(plan.segments 순번)와 시작 시각. 화면에는 보이지 않는다.
    val segmentIndex: Int,
    val segmentStartedAt: Instant,
    val totalRemainingMs: Long,
    val adjusted: Boolean,
    val finishSuggested: Boolean,
    // 처음 종료를 제안한 시각(정책 상태 finishSuggestedAt). 화면은 이 값으로 같은 달리기의 같은 제안인지 가린다.
    val finishSuggestedAt: Instant? = null,
) : PolicyView

/** 008이 구독하는 지금 구간(contracts/interval-result.md `IntervalSegmentsReader.current`). */
data class ActiveSegment(
    val index: Int,
    val kind: SegmentKind,
    val startedAt: Instant,
    val targetPace: PaceRange?,
)

/**
 * `SegmentJudge` 입력 한 초. 006 RunSample 대신 쓰는 007 타입이고, 변환은 IntervalPolicy.finalize가 한다.
 * [paceSecPerKm]는 006 실시간 페이스와 같은 값이며 위치를 못 얻은 초는 null이다.
 * 초당 하나를 기대하고, 같은 초가 여러 개면 SegmentJudge는 목록에서 마지막 값을 쓴다.
 */
data class PaceSecond(
    val at: Instant,
    val paceSecPerKm: Double?,
) {
    fun validate(): DomainResult<PaceSecond> = validated { number(paceSecPerKm, "paceSecPerKm", exclusiveMin = 0.0) }
}
