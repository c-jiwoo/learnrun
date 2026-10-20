package com.learnrun.core.fixtures.interval

import com.learnrun.core.domain.interval.ExcludedReason
import com.learnrun.core.domain.interval.HeartRateBasis
import com.learnrun.core.domain.interval.IntervalPlan
import com.learnrun.core.domain.interval.IntervalPlanInput
import com.learnrun.core.domain.interval.IntervalRuleConfig
import com.learnrun.core.domain.interval.IntervalSegmentPlan
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.interval.SegmentStatus
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.fixtures.SampleVersions
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.round1
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * 007 인터벌 표본(quickstart "준비"). 같은 seed면 같은 id·시각·수치를 만든다.
 * 사용자 A·B·C와 그 기대 구성, 구간 결과가 채워진 기록, 008 신호 주입 도우미를 둔다.
 * 기록 수치는 표본 값이다. 판정 규칙의 원본은 SegmentJudge·IntervalSummaryCalculator다.
 */
object IntervalSamples {
    const val DEFAULT_SEED = 7_007L

    // 07:00 KST. 일시정지 없이 이동 시간과 경과 시간이 같다.
    val STARTED_AT: Instant = Instant.parse("2026-10-19T22:00:00Z")
    val ZONE: ZoneId = ZoneId.of("Asia/Seoul")

    // 스테이지 목표 7:00~7:30.
    val STAGE_PACE = PaceRange(420.0, 450.0)
    const val STAGE_NUMBER = 3

    // A·C 빠른 구간 목표 6:30~7:00(−30초/km). B 달리기 구간은 스테이지 범위 그대로.
    val FAST_PACE = PaceRange(390.0, 420.0)

    // C 최대 심박 190 기준 Z4·Z2(하한 올림·상한 내림).
    val FAST_HEART_RATE = 152..171
    val RECOVERY_HEART_RATE = 114..133

    /** A: 경험 CURRENT, 휴대폰만. */
    val USER_A = IntervalSampleUser("A", Experience.CURRENT, RunMode.PHONE, heartRateBasis = null)

    /** B: 처음 달려요, 걷기·달리기 인터벌. */
    val USER_B = IntervalSampleUser("B", Experience.NEW, RunMode.PHONE, heartRateBasis = null)

    /** C: A와 같고 휴대폰+워치, 나이 30(최대 심박 190). */
    val USER_C = IntervalSampleUser("C", Experience.CURRENT, RunMode.PHONE_WATCH, HeartRateBasis(190, estimated = false))

    val USERS: List<IntervalSampleUser> = listOf(USER_A, USER_B, USER_C)

    /** 004 배치 없이 기록 유지 자리에서 인터벌을 고른 입력(spec US1 독립 테스트). */
    fun input(
        user: IntervalSampleUser,
        selectedKind: RunKind = RunKind.INTERVAL,
        source: IntervalSource = IntervalSource.USER_SELECTED,
        mode: RunMode = user.mode,
    ): IntervalPlanInput =
        IntervalPlanInput(
            selectedKind = selectedKind,
            source = source,
            experience = user.experience,
            selectedStageNumber = STAGE_NUMBER,
            stageTargetPace = STAGE_PACE,
            mode = mode,
            heartRateBasis = user.heartRateBasis,
        )

    /** quickstart 1절의 기대 구성. IntervalPlanner.build 결과와 같아야 한다. */
    fun plan(
        user: IntervalSampleUser,
        source: IntervalSource = IntervalSource.USER_SELECTED,
        config: IntervalRuleConfig = IntervalRuleConfig.DEFAULT,
    ): IntervalPlan {
        val variant = if (user.experience == Experience.NEW) IntervalVariant.WALK_RUN else IntervalVariant.DEFAULT
        val fastPace = if (variant == IntervalVariant.WALK_RUN) STAGE_PACE else FAST_PACE
        val watch = user.heartRateBasis != null

        fun segment(
            index: Int,
            kind: SegmentKind,
        ): IntervalSegmentPlan {
            val hr =
                when {
                    !watch -> null
                    kind == SegmentKind.FAST -> FAST_HEART_RATE
                    kind == SegmentKind.RECOVERY -> RECOVERY_HEART_RATE
                    else -> null
                }
            return IntervalSegmentPlan(
                index = index,
                kind = kind,
                plannedMs = config.plannedMsOf(kind),
                targetPace = if (kind == SegmentKind.FAST) fastPace else null,
                targetHeartRateMin = hr?.first,
                targetHeartRateMax = hr?.last,
            )
        }

        val segments =
            buildList {
                add(segment(size, SegmentKind.WARMUP))
                repeat(config.repetitions) {
                    add(segment(size, SegmentKind.FAST))
                    add(segment(size, SegmentKind.RECOVERY))
                }
                add(segment(size, SegmentKind.COOLDOWN))
            }
        return IntervalPlan(variant, source, STAGE_PACE, user.heartRateBasis, segments, config.ruleVersion)
    }

    /** 14구간을 모두 마친 기록. 빠른 평균 0.775로 통과. */
    fun completed(
        user: IntervalSampleUser = USER_A,
        seed: Long = DEFAULT_SEED,
    ): RunRecord =
        record(
            user = user,
            seed = seed,
            fastRatios = listOf(0.8, 0.75, 0.7, 0.9, 0.65, 0.85),
            recoveryRatios = listOf(1.0, 0.95, 0.9, 1.0, 0.85, 0.9),
        )

    /** 회복 3번째 구간(index 6) 1분 지점에서 종료. 끝난 구간 5/12라 미완료, 진행 중 구간 UNFINISHED, 뒤는 PLANNED. */
    fun unfinished(seed: Long = DEFAULT_SEED): RunRecord =
        record(
            user = USER_A,
            seed = seed,
            fastRatios = listOf(0.8, 0.75, 0.7),
            recoveryRatios = listOf(1.0, 0.95),
            end = SegmentEnd(index = 6, movingMs = 60_000),
        )

    /**
     * 판정 제외 포함 기록. 빠른 구간 2(index 3)는 SIGNAL_LOST 40초로 판정 초 20초(50% 미만)라 제외,
     * 빠른 구간 4(index 7)는 자동 일시정지 꺼짐 멈춤 20초만 빼고 40초로 판정한다. 제외 1/6이라 판정 가능.
     */
    fun withExcluded(seed: Long = DEFAULT_SEED): RunRecord =
        record(
            user = USER_A,
            seed = seed,
            fastRatios = listOf(0.8, null, 0.7, 0.75, 0.65, 0.9),
            recoveryRatios = listOf(1.0, 0.95, 0.9, 1.0, 0.85, 0.9),
            excluded = mapOf(3 to ExcludedReason.SIGNAL_LOST),
            trackSegments =
                listOf(
                    TrackGap(TrackSegmentKind.SIGNAL_LOST, segmentIndex = 3, offsetMs = 10_000, durationMs = 40_000),
                    TrackGap(TrackSegmentKind.STOPPED_EXCLUDED, segmentIndex = 7, offsetMs = 20_000, durationMs = 20_000),
                ),
        )

    /**
     * 사용자 C 완료 기록. 빠른 구간 3(index 5)부터 회복 구간 3(index 6) 끝까지 워치가 끊겨 실시간 심박이 없다.
     * 두 구간의 inHeartRateRangeRatio는 null이고 013 보충을 기다린다.
     */
    fun heartRatePartial(seed: Long = DEFAULT_SEED): RunRecord =
        record(
            user = USER_C,
            seed = seed,
            fastRatios = listOf(0.8, 0.75, 0.7, 0.9, 0.65, 0.85),
            recoveryRatios = listOf(1.0, 0.95, 0.9, 1.0, 0.85, 0.9),
            heartRateGapSegments = setOf(5, 6),
        )

    /** 보충 대상 구간(index 5·6) 동안의 심박. 013 WATCH_RETRY로 채운 것처럼 만든다. seq는 [startSeq]부터 붙인다. */
    fun heartRateSupplement(
        record: RunRecord,
        startSeq: Int,
    ): List<HeartRateSample> {
        val intervals = requireNotNull(record.tracking.intervals)
        return intervals
            .filter { it.index in setOf(5, 6) }
            .flatMap { interval -> secondsOf(interval, HEART_RATE_STEP_MS).map { it to interval.kind } }
            .mapIndexed { i, (at, kind) -> HeartRateSample(startSeq + i, at, bpmOf(kind), trusted = true, HeartRateSource.WATCH_RETRY) }
    }

    // 008 신호 주입 도우미. 같은 kind·seq면 같은 id라 중복 반영 테스트에 쓴다.

    /** 출발 뒤 이동 시간 [atMovingMs]에 시작한 008 신호. */
    fun signal(
        kind: FatigueSignalKind,
        atMovingMs: Long,
        seq: Int = 0,
    ): FatigueSignal =
        FatigueSignal(
            id = signalId(kind, seq),
            kind = kind,
            startedAt = STARTED_AT.plusMillis(atMovingMs),
            endedAt = null,
            causes = emptyList(),
            evidence = emptyMap(),
            sensitive = false,
            spoken = false,
            ruleVersion = SampleVersions.FATIGUE,
        )

    fun fatigue(
        atMovingMs: Long,
        seq: Int = 0,
    ): FatigueSignal = signal(FatigueSignalKind.FATIGUE, atMovingMs, seq)

    fun overload(
        atMovingMs: Long,
        seq: Int = 0,
    ): FatigueSignal = signal(FatigueSignalKind.OVERLOAD, atMovingMs, seq)

    fun drift(
        atMovingMs: Long,
        seq: Int = 0,
    ): FatigueSignal = signal(FatigueSignalKind.DRIFT, atMovingMs, seq)

    /** 기본 구성에서 [index]번 구간이 시작하는 이동 시간. 신호 시점을 구간 기준으로 잡을 때 쓴다. */
    fun segmentStartMs(
        index: Int,
        config: IntervalRuleConfig = IntervalRuleConfig.DEFAULT,
    ): Long = plan(USER_A, config = config).segments.take(index).sumOf { it.plannedMs }

    private fun signalId(
        kind: FatigueSignalKind,
        seq: Int,
    ): Id = Id(UUID.fromString("00000000-0007-4000-8%03d-%012d".format(kind.ordinal, seq)))

    private fun record(
        user: IntervalSampleUser,
        seed: Long,
        fastRatios: List<Double?>,
        recoveryRatios: List<Double?>,
        end: SegmentEnd? = null,
        excluded: Map<Int, ExcludedReason> = emptyMap(),
        trackSegments: List<TrackGap> = emptyList(),
        heartRateGapSegments: Set<Int> = emptySet(),
    ): RunRecord {
        val config = IntervalRuleConfig.DEFAULT
        val ids = SeededIdGenerator(seed)
        val runId = ids.newId()
        val owner: UserId = ids.newId()
        val ladderId = ids.newId()
        val plan = plan(user, config = config)
        val starts = plan.segments.runningFold(0L) { acc, s -> acc + s.plannedMs }
        val endIndex = end?.index ?: plan.segments.size
        val totalMovingMs = if (end == null) starts.last() else starts[end.index] + end.movingMs

        val intervals =
            plan.segments.map { segment ->
                val status =
                    when {
                        segment.index < endIndex -> SegmentStatus.DONE
                        segment.index == endIndex -> SegmentStatus.UNFINISHED
                        else -> SegmentStatus.PLANNED
                    }
                val work = segment.kind == SegmentKind.FAST || segment.kind == SegmentKind.RECOVERY
                val reason =
                    when {
                        !work -> null
                        status == SegmentStatus.UNFINISHED -> ExcludedReason.UNFINISHED
                        else -> excluded[segment.index]
                    }
                val repetition = (segment.index - 1) / 2
                val ratio =
                    when {
                        status != SegmentStatus.DONE || reason != null -> null
                        segment.kind == SegmentKind.FAST -> fastRatios[repetition]
                        segment.kind == SegmentKind.RECOVERY -> recoveryRatios[repetition]
                        else -> null
                    }
                val heartRatio =
                    if (user.heartRateBasis != null && work && status == SegmentStatus.DONE && segment.index !in heartRateGapSegments) {
                        0.8
                    } else {
                        null
                    }
                if (status == SegmentStatus.PLANNED) {
                    segment.toPlannedInterval()
                } else {
                    val from = starts[segment.index]
                    val to = minOf(starts[segment.index + 1], totalMovingMs)
                    segment.toPlannedInterval().copy(
                        startedAt = wall(from),
                        endedAt = wall(to),
                        movingMs = to - from,
                        averagePaceSecPerKm = paceOf(plan.variant, segment.kind),
                        inRangeTimeRatio = ratio,
                        inHeartRateRangeRatio = heartRatio,
                        excluded = reason != null,
                        excludedReason = reason,
                    )
                }
            }

        val summary = summary(plan, intervals, config)
        val distanceMeters =
            round1(
                intervals.sumOf { interval ->
                    val moving = interval.movingMs ?: 0
                    interval.averagePaceSecPerKm?.let { moving / it } ?: 0.0
                },
            )
        val tracking =
            Tracking.empty().copy(
                endedAt = wall(totalMovingMs),
                elapsedMs = totalMovingMs,
                movingMs = totalMovingMs,
                distanceMeters = distanceMeters,
                averagePaceSecPerKm = round1(totalMovingMs / distanceMeters),
                heartRateSamples = user.heartRateBasis?.let { heartRateSamples(intervals, heartRateGapSegments) },
                intervals = intervals,
                trackingEndReason = TrackingEndReason.USER,
                segments =
                    trackSegments.mapIndexed { seq, gap ->
                        val from = starts[gap.segmentIndex] + gap.offsetMs
                        TrackSegment(seq, gap.kind, wall(from), wall(from + gap.durationMs), null, null, announced = false)
                    },
                completed = summary.completed,
                trackingRuleVersion = SampleVersions.TRACKING,
                intervalSummary = summary,
            )
        val placement = RunCalendar.placementOf(STARTED_AT, ZONE)
        val goal = Goal(Axis.DURATION, durationMs = 20 * 60_000L)
        return RunRecord(
            id = runId,
            userId = owner,
            kind = RunKind.INTERVAL,
            goalSnapshot = GoalSnapshot(GoalSnapshotKind.STAGE, goal, ladderId, STAGE_NUMBER, null, null),
            mode = user.mode,
            startedAt = STARTED_AT,
            start =
                RunStartSnapshot(
                    runId = runId,
                    axis = Axis.DURATION,
                    targetDistanceMeters = null,
                    ladderId = ladderId,
                    currentStageNumber = STAGE_NUMBER,
                    selectedStageNumber = STAGE_NUMBER,
                    challengeStageNumber = null,
                    challengeGoal = null,
                    targetPace = STAGE_PACE,
                    zoneId = ZONE,
                    localDate = placement.localDate,
                    belongingWeek = placement.belongingWeek,
                    weightKg = RunStartSnapshot.DEFAULT_WEIGHT_KG,
                    weightSource = WeightSource.DEFAULT,
                    aiConsentId = null,
                    trainingConsentId = null,
                    autoPause = false,
                ),
            phonePosition = PhonePosition.POCKET,
            checkIn = null,
            tracking = tracking,
            report = null,
            judgement = Judgement.initial(),
            syncState = SyncState.PENDING,
        )
    }

    // 표본 요약. research 7절 규칙을 그대로 따른 값이다.
    private fun summary(
        plan: IntervalPlan,
        intervals: List<Interval>,
        config: IntervalRuleConfig,
    ): IntervalSummary {
        val finished = intervals.filter { it.endedAt != null && it.excludedReason != ExcludedReason.UNFINISHED }
        val finishedWork = finished.filter { it.kind == SegmentKind.FAST || it.kind == SegmentKind.RECOVERY }
        val finishedFast = finishedWork.filter { it.kind == SegmentKind.FAST }
        val planned = config.plannedWorkSegments
        val completed = finishedWork.size >= planned * config.completionRatio
        val fastAverage = finishedFast.mapNotNull { it.inRangeTimeRatio }.averageOrNull()
        val recoveryAverage = finishedWork.filter { it.kind == SegmentKind.RECOVERY }.mapNotNull { it.inRangeTimeRatio }.averageOrNull()
        val excludedFast = finishedFast.count { it.excluded }
        val judgeable = excludedFast < finishedFast.size * config.excludedLimitRatio && fastAverage != null
        return IntervalSummary(
            variant = plan.variant,
            source = plan.source,
            stageTargetPace = plan.stageTargetPace,
            maxHeartRate = plan.heartRateBasis?.maxHeartRate,
            maxHeartRateEstimated = plan.heartRateBasis?.estimated,
            plannedWorkSegments = planned,
            finishedWorkSegments = finishedWork.size,
            completed = completed,
            fastAverageRatio = fastAverage,
            recoveryAverageRatio = recoveryAverage,
            judgeable = judgeable,
            passed = if (completed && judgeable) fastAverage!! >= config.passRatio else null,
            adjustmentCount = 0,
            adjustments = emptyList(),
            finishSuggestedAt = null,
            ruleVersion = plan.ruleVersion,
        )
    }

    // 끊긴 구간을 뺀 5초 간격 실시간 심박.
    private fun heartRateSamples(
        intervals: List<Interval>,
        gapSegments: Set<Int>,
    ): List<HeartRateSample> =
        intervals
            .filter { it.startedAt != null && it.index !in gapSegments }
            .flatMap { interval -> secondsOf(interval, HEART_RATE_STEP_MS).map { it to interval.kind } }
            .mapIndexed { seq, (at, kind) -> HeartRateSample(seq, at, bpmOf(kind), trusted = true, HeartRateSource.WATCH_LIVE) }

    private fun secondsOf(
        interval: Interval,
        stepMs: Long,
    ): List<Instant> {
        val from = requireNotNull(interval.startedAt)
        val moving = requireNotNull(interval.movingMs)
        return (0 until moving step stepMs).map { from.plusMillis(it) }
    }

    private fun bpmOf(kind: SegmentKind): Int =
        when (kind) {
            SegmentKind.FAST -> 160
            SegmentKind.RECOVERY -> 125
            else -> 120
        }

    private fun paceOf(
        variant: IntervalVariant,
        kind: SegmentKind,
    ): Double =
        when (kind) {
            SegmentKind.FAST -> 405.0
            SegmentKind.RECOVERY -> if (variant == IntervalVariant.WALK_RUN) 900.0 else 540.0
            else -> 480.0
        }

    private fun wall(movingMs: Long): Instant = STARTED_AT.plusMillis(movingMs)

    private fun IntervalRuleConfig.plannedMsOf(kind: SegmentKind): Long =
        when (kind) {
            SegmentKind.WARMUP -> warmupMs
            SegmentKind.FAST -> fastMs
            SegmentKind.RECOVERY -> recoveryMs
            SegmentKind.COOLDOWN -> cooldownMs
        }

    private fun List<Double>.averageOrNull(): Double? = if (isEmpty()) null else average()

    private const val HEART_RATE_STEP_MS = 5_000L
}

/** 표본 사용자. 스테이지 목표는 모두 7:00~7:30이다. */
data class IntervalSampleUser(
    val name: String,
    val experience: Experience,
    val mode: RunMode,
    val heartRateBasis: HeartRateBasis?,
)

// [index]번 구간 안 [movingMs] 지점에서 달리기를 끝냈다.
private data class SegmentEnd(
    val index: Int,
    val movingMs: Long,
)

// [segmentIndex]번 구간 시작 뒤 [offsetMs]부터 [durationMs] 동안 006이 남긴 추적 구간.
private data class TrackGap(
    val kind: TrackSegmentKind,
    val segmentIndex: Int,
    val offsetMs: Long,
    val durationMs: Long,
)
