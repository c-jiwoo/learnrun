package com.learnrun.core.domain.report.chart

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.core.fixtures.report.ReportStarts
import java.time.Instant
import java.util.UUID

/** 009 그래프 테스트용 기록. 판정·동기화 값은 그래프에 쓰지 않아 고정값이다. */
internal object ChartRuns {
    val START: Instant = ReportGoldenSamples.RUN_START

    fun run(
        tracking: Tracking,
        kind: RunKind = RunKind.MAINTENANCE,
        mode: RunMode = RunMode.PHONE,
        startedAt: Instant = START,
    ): RunRecord {
        val start = ReportStarts.start(kind)
        return RunRecord(
            id = start.runId,
            userId = Id(UUID.fromString("00000000-0000-4000-8000-000000009011")),
            kind = kind,
            goalSnapshot =
                if (kind == RunKind.ASSESSMENT) {
                    GoalSnapshot(GoalSnapshotKind.ASSESSMENT, null, null, null, null, 3_600_000)
                } else {
                    GoalSnapshot(
                        GoalSnapshotKind.STAGE,
                        Goal(Axis.DISTANCE, distanceMeters = 5_000.0),
                        start.ladderId,
                        ReportStarts.STAGE,
                        null,
                        null,
                    )
                },
            mode = mode,
            startedAt = startedAt,
            start = start,
            phonePosition = if (mode == RunMode.WATCH) null else PhonePosition.HAND,
            checkIn = null,
            tracking = tracking,
            report = null,
            judgement = Judgement(JudgementStatus.PENDING, null, false, null),
            syncState = SyncState.PENDING,
        )
    }

    /** [fromSecond]부터 [toSecond] 전까지 1초마다 [bpm] 심박. [skip] 초는 빼고 [untrusted] 초는 신뢰하지 않는 값이다. */
    fun heartRates(
        fromSecond: Long,
        toSecond: Long,
        bpm: (Long) -> Int = { 150 },
        skip: Set<Long> = emptySet(),
        untrusted: Set<Long> = emptySet(),
        source: HeartRateSource = HeartRateSource.WATCH_LIVE,
        seqOffset: Int = 0,
        at: (Long) -> Instant = { START.plusSeconds(it) },
    ): List<HeartRateSample> =
        (fromSecond until toSecond).filter { it !in skip }.map { second ->
            HeartRateSample(
                seq = seqOffset + second.toInt(),
                at = at(second),
                bpm = bpm(second),
                trusted = second !in untrusted,
                source = source,
            )
        }

    fun fatigue(
        kind: FatigueSignalKind,
        startSecond: Long,
        endSecond: Long?,
        seq: Int,
    ): FatigueSignal =
        FatigueSignal(
            id = Id(UUID.fromString("00000000-0008-4000-8000-%012d".format(seq))),
            kind = kind,
            startedAt = START.plusSeconds(startSecond),
            endedAt = endSecond?.let { START.plusSeconds(it) },
            causes = emptyList(),
            evidence = emptyMap(),
            sensitive = false,
            spoken = false,
            ruleVersion = "fatigue-test",
        )

    fun interval(
        index: Int,
        kind: IntervalKind,
        startSecond: Long?,
        endSecond: Long?,
    ): Interval =
        Interval(
            index = index,
            kind = kind,
            plannedMs = 60_000,
            targetPace = null,
            targetHeartRateMin = null,
            targetHeartRateMax = null,
            adjusted = false,
            originalTargetPace = null,
            startedAt = startSecond?.let { START.plusSeconds(it) },
            endedAt = endSecond?.let { START.plusSeconds(it) },
            movingMs = null,
            averagePaceSecPerKm = null,
            inRangeTimeRatio = null,
            inHeartRateRangeRatio = null,
            excluded = false,
            excludedReason = null,
        )
}
