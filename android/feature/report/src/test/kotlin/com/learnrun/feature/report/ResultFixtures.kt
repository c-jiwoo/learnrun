package com.learnrun.feature.report

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.CalorieEstimate
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.coaching.ImprovementSelector
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.FatigueSectionModel
import com.learnrun.core.domain.report.slot.XpBadge
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.report.ReportStarts
import com.learnrun.feature.report.navigation.ReportEntry
import com.learnrun.feature.report.usecase.MilestoneForRun
import java.time.Instant

/** 결과 화면 테스트용 기록. 숫자는 화면 문구를 바로 비교할 수 있게 고른 값이다. */
object ResultFixtures {
    val STARTED_AT: Instant = Instant.parse("2026-10-20T06:00:00Z")
    val RUN_ID = ReportStarts.RUN_ID

    /** 1Hz 경로 점 [count]개. [gapAfter] 다음 점은 [gapSeconds]초 뒤에 찍는다. */
    fun route(
        count: Int = 20,
        gapAfter: Int? = null,
        gapSeconds: Long = 15,
    ): List<RoutePoint> {
        var second = 0L
        return (0 until count).map { index ->
            if (index > 0) second += if (gapAfter != null && index == gapAfter + 1) gapSeconds else 1
            RoutePoint(
                seq = index,
                at = STARTED_AT.plusSeconds(second),
                latitude = 37.5 + index * 0.00005,
                longitude = 127.0 + index * 0.00003,
                altitudeMeters = null,
                accuracyMeters = 5.0,
            )
        }
    }

    fun tracking(
        distanceMeters: Double = 5_000.0,
        movingMs: Long = 1_800_000,
        route: List<RoutePoint> = route(),
        segments: List<TrackSegment> = emptyList(),
        cadence: Boolean = true,
        completed: Boolean? = true,
    ): Tracking =
        Tracking.empty().copy(
            endedAt = STARTED_AT.plusMillis(movingMs),
            elapsedMs = movingMs,
            movingMs = movingMs,
            distanceMeters = distanceMeters,
            averagePaceSecPerKm = if (distanceMeters > 0) movingMs / distanceMeters else null,
            routePoints = route,
            cadenceSamples =
                if (cadence) {
                    listOf(170.0, 172.0, 174.0).mapIndexed {
                        i,
                        spm,
                        ->
                        CadenceSample(i, STARTED_AT.plusSeconds(i * 60L), spm, CadenceSource.PHONE)
                    }
                } else {
                    emptyList()
                },
            stepCount = if (cadence) 5_160 else null,
            cadenceValid = if (cadence) true else null,
            segments = segments,
            completed = completed,
            trackingEndReason = TrackingEndReason.USER,
        )

    fun signalLost(
        seq: Int,
        fromSecond: Long,
        toSecond: Long,
    ): TrackSegment =
        TrackSegment(
            seq = seq,
            kind = TrackSegmentKind.SIGNAL_LOST,
            startedAt = STARTED_AT.plusSeconds(fromSecond),
            endedAt = STARTED_AT.plusSeconds(toSecond),
            headingDegrees = null,
            headwindMps = null,
            announced = false,
        )

    fun report(
        ratio: Double? = 0.88,
        cv: Double? = 0.03,
        passed: Boolean? = true,
        caloriesKcal: Double? = 324.7,
        measurement: TargetDistanceMeasurement? = null,
        improvement: Improvement = Improvement(ImprovementKind.NONE, ImprovementSelector.NONE_PHRASE_KEY, emptyMap()),
        recommendation: RecommendationKind? = RecommendationKind.MAINTENANCE,
        perceivedExertion: Int? = null,
    ): Report =
        @Suppress("DEPRECATION")
        Report(
            perceivedExertion = perceivedExertion,
            inRangeTimeRatio = ratio,
            splitPaceVariationSecPerKm = null,
            splitPaceCv = cv,
            passed = passed,
            calories =
                caloriesKcal?.let {
                    CalorieEstimate(RUN_ID, 70.0, WeightSource.PROFILE, 1_800_000, 360.0, "met-1.0.0", it, STARTED_AT)
                },
            targetDistanceMeasurement = measurement,
            recommendation = recommendation?.let { Recommendation(it, null, null, null) },
            ruleVersion = ReportRuleSet.VERSION,
            improvement = improvement,
            gapSource = GapSource.DEVICE,
            elevationProfile = null,
        )

    fun record(
        kind: RunKind = RunKind.MAINTENANCE,
        mode: RunMode = RunMode.PHONE,
        axis: Axis = Axis.DISTANCE,
        tracking: Tracking = tracking(),
        report: Report? = report(),
        judgement: JudgementStatus = if (report == null) JudgementStatus.PENDING else JudgementStatus.NOT_APPLICABLE,
    ): RunRecord {
        val start = ReportStarts.start(kind = kind, axis = axis)
        return RunRecord(
            id = RUN_ID,
            userId = ReportStarts.LADDER_ID,
            kind = kind,
            goalSnapshot =
                GoalSnapshot(
                    kind = if (kind == RunKind.ASSESSMENT) GoalSnapshotKind.ASSESSMENT else GoalSnapshotKind.STAGE,
                    goal = Goal(axis = axis, distanceMeters = 5_000.0),
                    ladderId = ReportStarts.LADDER_ID,
                    stageNumber = ReportStarts.STAGE,
                    assessmentConfiguration = null,
                    safetyLimitMs = null,
                ),
            mode = mode,
            startedAt = STARTED_AT,
            start = start,
            phonePosition = if (mode == RunMode.WATCH) null else PhonePosition.POCKET,
            checkIn = null,
            tracking = tracking,
            report = report,
            judgement =
                Judgement(
                    status = judgement,
                    finalizedAt = if (judgement == JudgementStatus.PENDING) null else STARTED_AT,
                    promotionApplied = false,
                    stageRunRecognized = null,
                ),
            syncState = SyncState.SYNCED,
        )
    }

    /** 007 표본(빠른 평균 0.775)을 빠른 구간 평균 [fastAverage]로 바꾼 인터벌 기록. 전체 비율은 쓰지 않는다. */
    fun intervalRecord(
        fastAverage: Double = 0.82,
        cv: Double? = 0.0817,
    ): RunRecord {
        val base = IntervalSamples.completed()
        val summary = requireNotNull(base.tracking.intervalSummary).copy(fastAverageRatio = fastAverage, passed = true)
        return base.copy(
            id = RUN_ID,
            tracking = base.tracking.copy(intervalSummary = summary, routePoints = route()),
            report = report(ratio = null, cv = cv, passed = true),
            judgement = Judgement(JudgementStatus.NOT_APPLICABLE, STARTED_AT, false, null),
        )
    }

    fun ready(
        record: RunRecord = record(),
        held: Boolean = false,
        entry: ReportEntry = ReportEntry.FINISH,
        answer: ShortRunAnswer? = null,
        fatigue: FatigueSectionModel? = null,
        aiFeedback: AiFeedbackSlot = AiFeedbackSlot.HIDDEN,
        xp: XpBadge? = null,
        celebration: MilestoneForRun? = null,
    ): ResultUiState =
        ResultUiStateFactory
            .create(
                record = record,
                detail = null,
                held = held,
                entry = entry,
                answer = answer,
                fatigue = fatigue,
                aiFeedback = aiFeedback,
                xp = xp,
            ).let { state -> if (state is ResultUiState.Ready) state.copy(celebration = celebration) else state }
}
