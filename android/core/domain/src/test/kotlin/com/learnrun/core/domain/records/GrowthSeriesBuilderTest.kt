package com.learnrun.core.domain.records

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.FixedTimeDistanceMeasurement
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

class GrowthSeriesBuilderTest {
    private val builder = GrowthSeriesBuilder()

    private fun view(name: String): GrowthView {
        val bundle = RecordsScenarios.generate(RecordsScenario.valueOf(name)).foundation
        return builder.build(bundle.runs, bundle.measurements, bundle.stageState, bundle.ladderReplacements)
    }

    @Test fun `SINGLE_POINT carries saved calendar metadata for the Seoul morning run`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.SINGLE_POINT).foundation
        val run = bundle.runs.single()
        val point =
            builder
                .build(bundle.runs, bundle.measurements, bundle.stageState, emptyList())
                .series
                .single()
                .points
                .single()
        assertEquals(run.start.localDate, point.localDate)
        assertEquals(run.start.zoneId, point.zoneId)
        assertEquals(run.start.localDate.minusDays(1), run.startedAt.atZone(java.time.ZoneOffset.UTC).toLocalDate())
    }

    @Test fun `DISTANCE_LINE uses existing Golden distances in chronological order`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.DISTANCE_LINE).foundation
        val series = builder.build(bundle.runs.reversed(), bundle.measurements, bundle.stageState, emptyList()).series.single()
        assertEquals(listOf(2000.0, 2400.0, 2800.0, 3000.0), series.points.map { it.value })
        assertTrue(series.connectPoints)
        assertTrue(series.points.first().isFirstValid)
        assertTrue(series.points.first().isLatestValid)
    }

    @Test fun `WEEK_4_OF_3 excludes real maintenance records from growth`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.WEEK_4_OF_3).foundation
        assertTrue(bundle.runs.any { it.kind == RunKind.MAINTENANCE })
        val result = builder.build(bundle.runs, bundle.measurements, bundle.stageState, emptyList())
        val allowed =
            bundle.runs
                .filter { it.kind == RunKind.CHALLENGE || it.kind == RunKind.ASSESSMENT }
                .map { it.id }
                .toSet()
        assertTrue(result.series.flatMap { it.points }.all { it.sourceRunId in allowed })
    }

    @Test fun `RECORD_SPLIT keeps stored estimate apart from measured finish and incomplete challenge`() {
        val result = view("RECORD_SPLIT")
        val estimate = result.series.single { it.key.metric == GrowthMetric.RECORD_ESTIMATE }
        assertFalse(estimate.connectPoints)
        assertEquals(1930000.0, estimate.points.single().value)
        assertEquals(3000.0, estimate.points.single().estimateSourceDistanceMeters)
        val actual = result.series.single { it.key.metric == GrowthMetric.RECORD_ACTUAL }
        assertEquals(listOf(1880000.0, null), actual.points.map { it.value })
        assertEquals(listOf(GrowthValueState.VALUE, GrowthValueState.INCOMPLETE), actual.points.map { it.valueState })
    }

    @Test fun `RECORD_CALCULATING preserves independent pending judgement`() {
        val point =
            view("RECORD_CALCULATING")
                .series
                .single { it.key.metric == GrowthMetric.RECORD_ACTUAL }
                .points
                .single()
        assertNull(point.value)
        assertEquals(GrowthValueState.CALCULATING, point.valueState)
        assertEquals(com.learnrun.core.domain.model.run.JudgementStatus.PENDING, point.judgementState)
    }

    @Test fun `DURATION_SPLIT and CONFIG_SPLIT never mix duration meanings or configurations`() {
        val duration = view("DURATION_SPLIT")
        assertEquals(
            600000.0,
            duration.series
                .single { it.key.metric == GrowthMetric.ASSESSMENT_SUSTAINED }
                .points
                .single()
                .value,
        )
        assertEquals(
            1200000.0,
            duration.series
                .single { it.key.metric == GrowthMetric.CHALLENGE_MOVING }
                .points
                .single()
                .value,
        )
        val configs = view("CONFIG_SPLIT").series.filter { it.key.metric == GrowthMetric.ASSESSMENT_SUSTAINED }
        assertEquals(
            setOf(AssessmentConfiguration.WALK_RUN, AssessmentConfiguration.COMFORTABLE),
            configs.map { it.key.configuration }.toSet(),
        )
        assertTrue(configs.all { it.points.single().isLatestValid })
        assertTrue(view("CONFIG_SPLIT").ladderHistory.isNotEmpty())
    }

    @Test fun `SINGLE_POINT INVALID_REASSESS and KEEP_LADDER retain valid measurement basis`() {
        assertEquals(
            1,
            view("SINGLE_POINT")
                .series
                .single()
                .points.size,
        )
        assertEquals(
            1,
            view("INVALID_REASSESS")
                .series
                .single()
                .points.size,
        )
        val kept = view("KEEP_LADDER").series.single().points
        assertEquals(2, kept.size)
        assertTrue(kept.first().isFirstValid)
        assertFalse(kept.first().isLatestValid)
        assertTrue(kept.last().isLatestValid)
    }

    @Test fun `MISSING_INFO preserves Golden legacy nulls without borrowing moving time or configuration`() {
        val fixture = RecordsScenarios.generate(RecordsScenario.MISSING_INFO)
        val stored =
            fixture.legacyMeasurements.map {
                GrowthSeriesBuilder.Measurement(
                    it.id,
                    it.userId,
                    it.runId,
                    it.valid,
                    it.axis,
                    it.goal,
                    it.configuration,
                    it.sustainedMs,
                    it.distanceMeters,
                    it.estimatedTargetTimeMs,
                )
            }
        val result = builder.buildStored(fixture.foundation.runs, stored, null, emptyList())
        assertEquals(Axis.DURATION, result.axis)
        val points = result.series.flatMap { it.points }
        assertEquals(2, points.size)
        assertTrue(points.all { it.value == null && it.valueState == GrowthValueState.MISSING_MEASUREMENT_INFO })
        assertTrue(points.none { it.isFirstValid || it.isLatestValid })
    }

    @Test fun `RECORD_SPLIT null estimate is not recomputed and full assessment needs stored 009 result`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.RECORD_SPLIT).foundation
        val measurement = bundle.measurements.single().copy(estimatedTargetTimeMs = null)
        val withoutEstimate = builder.build(bundle.runs, listOf(measurement), bundle.stageState, emptyList())
        assertTrue(withoutEstimate.series.none { it.key.metric == GrowthMetric.RECORD_ESTIMATE })
        val assessment = bundle.runs.single { it.kind == RunKind.ASSESSMENT }
        val measuredSource = bundle.runs.first { it.report?.targetDistanceMeasurement != null }
        val target = measuredSource.report!!.targetDistanceMeasurement!!.copy(runId = assessment.id, movingMs = 1900000)
        val completedAssessment = assessment.copy(report = assessment.report!!.copy(targetDistanceMeasurement = target))
        val full = measurement.copy(distanceMeters = 5500.0)
        val result = builder.build(listOf(completedAssessment), listOf(full), null, emptyList())
        assertEquals(
            1900000.0,
            result.series
                .single()
                .points
                .single()
                .value,
        )
        val old = builder.build(listOf(assessment), listOf(full), null, emptyList())
        assertNull(
            old.series
                .single()
                .points
                .single()
                .value,
        )
        assertEquals(
            GrowthValueState.INCOMPLETE,
            old.series
                .single()
                .points
                .single()
                .valueState,
        )
    }

    @Test fun `RECORD_SPLIT offers previous target distances without connecting them`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.RECORD_SPLIT).foundation
        val source = bundle.runs.last()
        val olderTarget = source.copy(start = source.start.copy(targetDistanceMeters = 3000.0))
        val runs = bundle.runs.dropLast(1) + olderTarget
        val result = builder.build(runs.reversed(), bundle.measurements, bundle.stageState, emptyList(), Axis.RECORD, 3000.0)
        assertEquals(listOf(3000.0, 5000.0), result.availableTargetDistancesMeters)
        assertTrue(result.series.all { it.key.targetDistanceMeters == 3000.0 })
        assertEquals(
            source.id,
            result.series
                .single()
                .points
                .single()
                .sourceRunId,
        )
    }

    @Test fun `RECORD_SPLIT applied target with no points stays selectable after viewing history`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.RECORD_SPLIT).foundation
        val stage = bundle.stageState!!
        val current =
            stage.copy(
                maintenanceGoal = stage.maintenanceGoal.copy(distanceMeters = 10000.0),
                challengeGoal = stage.challengeGoal?.copy(distanceMeters = 10000.0),
                firstStageGoal = stage.firstStageGoal.copy(distanceMeters = 10000.0),
            )
        assertTrue(current.validate() is DomainResult.Success)
        val initial = builder.build(bundle.runs, bundle.measurements, current, emptyList())
        assertEquals(10000.0, initial.targetDistanceMeters)
        assertTrue(initial.series.isEmpty())
        val history = builder.build(bundle.runs, bundle.measurements, current, emptyList(), Axis.RECORD, 5000.0)
        assertEquals(listOf(5000.0, 10000.0), history.availableTargetDistancesMeters)
        assertTrue(history.series.isNotEmpty())
        val returned = builder.build(bundle.runs, bundle.measurements, current, emptyList(), Axis.RECORD, 10000.0)
        assertEquals(initial, returned)
    }

    @Test fun `RECORD_SPLIT short measurement without stored estimate keeps choices without inventing a point`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.RECORD_SPLIT).foundation
        val run = bundle.runs.single { it.kind == RunKind.ASSESSMENT }
        val measurement = bundle.measurements.single().copy(estimatedTargetTimeMs = null)
        assertTrue(measurement.validate() is DomainResult.Success)
        val result = builder.build(listOf(run), listOf(measurement), null, emptyList())
        assertEquals(Axis.RECORD, result.axis)
        assertEquals(5000.0, result.targetDistanceMeters)
        assertEquals(listOf(Axis.RECORD), result.availableAxes)
        assertEquals(listOf(5000.0), result.availableTargetDistancesMeters)
        assertTrue(result.series.isEmpty())
    }

    @Test fun `LOWER_STAGE_KEEP and LATE_OLD_LADDER preserve owner snapshots and decisions`() {
        assertTrue(view("LOWER_STAGE_KEEP").series.flatMap { it.points }.all { it.measurementId != null })
        val bundle = RecordsScenarios.generate(RecordsScenario.LATE_OLD_LADDER).foundation
        val run = bundle.runs.single { it.kind == RunKind.CHALLENGE }
        val result = builder.build(bundle.runs, bundle.measurements, bundle.stageState, bundle.ladderReplacements, run.start.axis)
        // 늘리기 여정 도전은 이동 시간과 고정 시간 안 거리 두 점을 만든다. 두 점 모두 당시 snapshot을 그대로 든다.
        val points = result.series.flatMap { it.points }.filter { it.sourceRunId == run.id }
        assertTrue(points.isNotEmpty())
        points.forEach { point ->
            assertEquals(run.start.ladderId, point.ladderId)
            assertEquals(run.start.currentStageNumber, point.stageNumbers!!.current)
            assertEquals(run.start.challengeGoal, point.challengeGoal)
            assertEquals(run.judgement.status, point.judgementState)
            assertEquals(run.judgement.promotionApplied, point.promotionApplied)
            assertEquals(run.start.journeyId, point.journeyId)
        }
    }

    @Test fun `AXIS_CHANGED uses applied stage despite saved profile and supports earlier axes`() {
        assertEquals(Axis.DISTANCE, view("AXIS_CHANGED").axis)
        val bundle = RecordsScenarios.generate(RecordsScenario.RECORD_SPLIT).foundation
        val durationGoal = Goal(Axis.DURATION, durationMs = 1200000)
        val applied =
            bundle.stageState!!.copy(
                axis = Axis.DURATION,
                maintenanceGoal = durationGoal,
                challengeGoal = durationGoal,
                firstStageGoal = durationGoal,
            )
        assertTrue(applied.validate() is DomainResult.Success)
        val result =
            builder.build(
                bundle.runs,
                bundle.measurements,
                applied,
                emptyList(),
                Axis.RECORD,
                5000.0,
            )
        assertEquals(Axis.RECORD, result.axis)
        assertEquals(listOf(5000.0), result.availableTargetDistancesMeters)
        assertEquals(setOf(Axis.DURATION, Axis.RECORD), result.availableAxes.toSet())
        assertEquals(Axis.RECORD, builder.build(bundle.runs, bundle.measurements, null, emptyList()).axis)
    }

    // ---- 스테이지 규칙 개편 반영(001 1.6.0, 2026-11-06) ----

    @Test fun `EXTEND challenges plot stored fixed time distance per fixed duration without connecting pending points`() {
        val runs =
            listOf(
                extendRun(1, FIXED_30, stored = 4_200.0),
                extendRun(2, FIXED_30, calculating = true),
                extendRun(3, FIXED_30),
                extendRun(4, FIXED_30, stored = 4_500.0),
                extendRun(5, FIXED_20, stored = 3_100.0),
            )
        val result = builder.build(runs, emptyList(), null, emptyList(), Axis.DURATION, null, FIXED_30)
        assertEquals(Axis.DURATION, result.axis)
        assertEquals(FIXED_30, result.fixedDurationMs)
        assertEquals(listOf(FIXED_20, FIXED_30), result.availableFixedDurationsMs)
        val fixed = result.series.single { it.key.metric == GrowthMetric.FIXED_TIME_DISTANCE }
        assertEquals(FIXED_30, fixed.key.fixedDurationMs)
        assertEquals(listOf(4_200.0, null, null, 4_500.0), fixed.points.map { it.value })
        assertEquals(
            listOf(GrowthValueState.VALUE, GrowthValueState.CALCULATING, GrowthValueState.INCOMPLETE, GrowthValueState.VALUE),
            fixed.points.map { it.valueState },
        )
        // 이동 시간 계열은 그대로 따로 남는다. 고정 시간 안 거리를 이동 시간이나 평균 페이스로 채우지 않는다.
        assertTrue(result.series.any { it.key.metric == GrowthMetric.CHALLENGE_MOVING })
        assertTrue(fixed.points.filter { it.valueState != GrowthValueState.VALUE }.all { it.value == null })

        val other = builder.build(runs, emptyList(), null, emptyList(), Axis.DURATION, null, FIXED_20)
        val twenty = other.series.single { it.key.metric == GrowthMetric.FIXED_TIME_DISTANCE }
        assertEquals(FIXED_20, twenty.key.fixedDurationMs)
        assertEquals(listOf(3_100.0), twenty.points.map { it.value })
        assertTrue(fixed.key != twenty.key)
    }

    @Test fun `new rule distance runs and measurements join legacy RECORD runs on the same target distance`() {
        val legacy = RecordsScenarios.generate(RecordsScenario.RECORD_SPLIT).foundation
        val legacyRun = legacy.runs.first { it.report?.targetDistanceMeasurement != null }
        val (measurementRun, measurement) = distanceAssessment(day = 24, ruleVersion = NEW_RULE, distance = 3_000.0, estimated = 1_850_000)
        val reduce = reduceRun(25, NEW_RULE, movingMs = 1_820_000)
        val result =
            builder.build(listOf(legacyRun, measurementRun, reduce), listOf(measurement), null, emptyList(), Axis.RECORD, 5_000.0)
        assertEquals(Axis.RECORD, result.axis)
        val actual = result.series.single { it.key.metric == GrowthMetric.RECORD_ACTUAL }
        assertEquals(listOf(legacyRun.id, reduce.id), actual.points.map { it.sourceRunId })
        assertEquals(listOf(1_880_000.0, 1_820_000.0), actual.points.map { it.value })
        assertEquals(5_000.0, actual.key.targetDistanceMeters)
        val estimate = result.series.single { it.key.metric == GrowthMetric.RECORD_ESTIMATE }
        assertFalse(estimate.connectPoints)
        assertEquals(1_850_000.0, estimate.points.single().value)
        assertEquals(3_000.0, estimate.points.single().estimateSourceDistanceMeters)
        // journeyId가 없는 새 규칙 측정도 저장된 규칙 버전만으로 거리 고정에 들어간다.
        assertNull(measurementRun.start.journeyId)
        assertEquals(NEW_RULE, estimate.points.single().ruleVersion)
        assertTrue(result.series.none { it.key.metric == GrowthMetric.DISTANCE })
    }

    @Test fun `older or missing rule version keeps distance records on the previous DISTANCE series regardless of date or journey`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.DISTANCE_LINE).foundation
        val (lateLegacy, lateMeasurement) = distanceAssessment(day = 30, ruleVersion = "stage-1.0.0", distance = 3_200.0)
        val legacyWithJourney = reduceRun(28, "stage-1.0.0", movingMs = 1_700_000)
        val newWithoutJourney =
            reduceRun(29, NEW_RULE, movingMs = 1_750_000).let { it.copy(start = it.start.copy(journeyId = null, journeyKind = null)) }
        val measurements = bundle.measurements + lateMeasurement
        val runs = bundle.runs + lateLegacy + legacyWithJourney + newWithoutJourney
        val previous = builder.build(runs, measurements, null, emptyList(), Axis.DISTANCE, null)
        val distance = previous.series.single { it.key.metric == GrowthMetric.DISTANCE }
        assertEquals(Axis.DISTANCE, distance.key.axis)
        assertEquals(bundle.runs.map { it.id } + lateLegacy.id + legacyWithJourney.id, distance.points.map { it.sourceRunId })
        assertTrue(newWithoutJourney.id !in distance.points.map { it.sourceRunId })
        val fixed = builder.build(runs, measurements, null, emptyList(), Axis.RECORD, 5_000.0)
        assertEquals(listOf(newWithoutJourney.id), fixed.series.flatMap { it.points }.map { it.sourceRunId })
        assertEquals(setOf(Axis.DISTANCE, Axis.RECORD), previous.availableAxes.toSet())
    }

    @Test fun `remeasurement that keeps the journey stage marks only the measurement as latest`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.KEEP_LADDER).foundation
        val between = extendRun(20, FIXED_30, stored = 4_100.0)
        val result =
            builder.build(bundle.runs + between, bundle.measurements, bundle.stageState, emptyList(), Axis.DURATION, null, FIXED_30)
        val sustained = result.series.single { it.key.metric == GrowthMetric.ASSESSMENT_SUSTAINED }.points
        assertEquals(2, sustained.size)
        assertTrue(sustained.first().isFirstValid)
        assertFalse(sustained.first().isLatestValid)
        assertTrue(sustained.last().isLatestValid)
        val challenges = result.series.filter { it.key.metric != GrowthMetric.ASSESSMENT_SUSTAINED }.flatMap { it.points }
        assertTrue(challenges.isNotEmpty())
        assertTrue(challenges.none { it.isFirstValid || it.isLatestValid })
    }

    @Test fun `journey transitions keep the same axis and fixed value on one line with journey on every point`() {
        val first = extendRun(1, FIXED_30, stored = 4_000.0, journeyId = JOURNEY_A)
        val second = extendRun(10, FIXED_30, stored = 4_300.0, journeyId = JOURNEY_B)
        val third = extendRun(20, FIXED_30, stored = 4_400.0, journeyId = JOURNEY_C)
        val base =
            RecordsScenarios
                .generate(RecordsScenario.CONFIG_SPLIT)
                .foundation.ladderReplacements
                .single()
        val history =
            listOf(
                base.copy(
                    id = id(11),
                    reason = LadderReplacementReason.NEXT_JOURNEY,
                    previousJourneyId = JOURNEY_A,
                    newJourneyId = JOURNEY_B,
                    newJourneyKind = JourneyKind.EXTEND,
                    previousLastStageNumber = 30,
                    newStartStageNumber = 1,
                ),
                base.copy(
                    id = id(12),
                    reason = LadderReplacementReason.REASSESSMENT,
                    appliedAt = base.appliedAt.plus(Duration.ofDays(7)),
                    previousJourneyId = JOURNEY_B,
                    newJourneyId = JOURNEY_C,
                    newJourneyKind = JourneyKind.EXTEND,
                    previousLastStageNumber = 4,
                    newStartStageNumber = 1,
                ),
                base.copy(
                    id = id(13),
                    reason = LadderReplacementReason.GOAL_CHANGE,
                    appliedAt = base.appliedAt.plus(Duration.ofDays(14)),
                    previousJourneyId = JOURNEY_C,
                    newJourneyId = JOURNEY_D,
                    newJourneyKind = JourneyKind.REDUCE,
                    previousLastStageNumber = 2,
                    newStartStageNumber = 1,
                ),
            )
        val journeys = listOf(journey(JOURNEY_A, JourneyKind.EXTEND, ended = true), journey(JOURNEY_C, JourneyKind.EXTEND, ended = true))
        val result = builder.build(listOf(first, second, third), emptyList(), null, history, Axis.DURATION, null, FIXED_30, journeys)
        val fixed = result.series.single { it.key.metric == GrowthMetric.FIXED_TIME_DISTANCE }
        assertEquals(listOf(4_000.0, 4_300.0, 4_400.0), fixed.points.map { it.value })
        assertEquals(listOf(JOURNEY_A, JOURNEY_B, JOURNEY_C), fixed.points.map { it.journeyId })
        assertTrue(fixed.points.all { it.journeyKind == JourneyKind.EXTEND && it.ruleVersion == NEW_RULE })
        assertEquals(history.map { it.id }, result.ladderHistory.map { it.id })
        assertEquals(JourneyKind.EXTEND, result.journeyKinds[JOURNEY_A])
        assertEquals(JourneyKind.EXTEND, result.journeyKinds[JOURNEY_C])
    }

    @Test fun `default axis follows the current journey and its fixed value`() {
        val runs = listOf(extendRun(1, FIXED_20, stored = 3_000.0), reduceRun(5, NEW_RULE, movingMs = 1_800_000))
        val reduceNow = builder.build(runs, emptyList(), null, emptyList(), journeys = listOf(journey(JOURNEY_D, JourneyKind.REDUCE)))
        assertEquals(Axis.RECORD, reduceNow.axis)
        assertEquals(5_000.0, reduceNow.targetDistanceMeters)
        val extendNow =
            builder.build(
                runs + extendRun(6, FIXED_30, stored = 4_000.0),
                emptyList(),
                null,
                emptyList(),
                journeys = listOf(journey(JOURNEY_A, JourneyKind.EXTEND)),
            )
        assertEquals(Axis.DURATION, extendNow.axis)
        assertEquals(FIXED_30, extendNow.fixedDurationMs)
        val fixed = extendNow.series.single { it.key.metric == GrowthMetric.FIXED_TIME_DISTANCE }
        assertEquals(listOf(4_000.0), fixed.points.map { it.value })
    }

    @Test fun `stored journeys and the first stage goal pass through unchanged`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.DISTANCE_LINE).foundation
        val stage = bundle.stageState!!
        val ended = journey(JOURNEY_A, JourneyKind.EXTEND, ended = true)
        val current = journey(JOURNEY_D, JourneyKind.REDUCE)
        val result = builder.build(bundle.runs, bundle.measurements, stage, emptyList(), journeys = listOf(ended, current))
        assertEquals(
            GrowthJourney(ended.id, ended.kind, ended.axis, ended.fixedGoal, ended.startedAt, ended.endedAt),
            result.journeys[JOURNEY_A],
        )
        assertEquals(
            GrowthJourney(current.id, current.kind, current.axis, current.fixedGoal, current.startedAt, null),
            result.journeys[JOURNEY_D],
        )
        assertEquals(GrowthStartGoal(stage.firstStageNumber, stage.firstStageGoal), result.startGoal)
        assertTrue(builder.build(bundle.runs, bundle.measurements, null, emptyList()).journeys.isEmpty())
        assertNull(builder.build(bundle.runs, bundle.measurements, null, emptyList()).startGoal)
    }

    @Test fun `journey bests keep the longest fixed time distance and the fastest finish per journey from challenge values only`() {
        val longest = extendRun(1, FIXED_30, stored = 4_300.0, journeyId = JOURNEY_A)
        val shorter = extendRun(2, FIXED_30, stored = 4_000.0, journeyId = JOURNEY_A)
        val incomplete = extendRun(3, FIXED_30, journeyId = JOURNEY_A)
        val calculating = extendRun(4, FIXED_30, calculating = true, journeyId = JOURNEY_A)
        val otherJourney = extendRun(5, FIXED_30, stored = 3_800.0, journeyId = JOURNEY_B)
        val noValues =
            listOf(
                extendRun(6, FIXED_30, journeyId = JOURNEY_C),
                extendRun(7, FIXED_30, calculating = true, journeyId = JOURNEY_C),
            )
        val slow = reduceRun(10, NEW_RULE, movingMs = 1_800_000)
        val fast = reduceRun(11, NEW_RULE, movingMs = 1_750_000)
        // 같은 여정의 측정 완주가 더 빨라도 측정 점이라 최고 기록에 넣지 않는다.
        val (assessmentRun, measurement) = distanceAssessment(12, NEW_RULE, 5_200.0)
        val measured =
            assessmentRun.copy(
                start = assessmentRun.start.copy(journeyId = JOURNEY_D),
                report =
                    fast.report!!.copy(
                        targetDistanceMeasurement =
                            TargetDistanceMeasurement(
                                assessmentRun.id,
                                5_000.0,
                                1_500_000,
                                assessmentRun.startedAt,
                                assessmentRun.startedAt,
                                "fixture-009",
                            ),
                    ),
            )
        val runs = listOf(longest, shorter, incomplete, calculating, otherJourney, slow, fast, measured) + noValues
        val result = builder.build(runs, listOf(measurement), null, emptyList())
        val measuredPoint =
            result.series
                .flatMap { it.points }
                .single { it.sourceRunId == measured.id && it.metric == GrowthMetric.RECORD_ACTUAL }
        assertEquals(1_500_000.0, measuredPoint.value)
        assertEquals(
            mapOf(
                JOURNEY_A to GrowthJourneyBest(GrowthMetric.FIXED_TIME_DISTANCE, 4_300.0),
                JOURNEY_B to GrowthJourneyBest(GrowthMetric.FIXED_TIME_DISTANCE, 3_800.0),
                JOURNEY_D to GrowthJourneyBest(GrowthMetric.RECORD_ACTUAL, 1_750_000.0),
            ),
            result.journeyBests,
        )
        assertFalse(JOURNEY_C in result.journeyBests)
        assertTrue(builder.build(noValues, emptyList(), null, emptyList()).journeyBests.isEmpty())
    }

    @Test fun `fixed time distance carries the run distance only while the stored value is incomplete`() {
        val stored = extendRun(1, FIXED_30, stored = 4_000.0)
        val incomplete = extendRun(2, FIXED_30, movingMs = FIXED_30 - 60_000)
        val calculating = extendRun(3, FIXED_30, calculating = true, movingMs = FIXED_30 - 60_000)
        val result = builder.build(listOf(stored, incomplete, calculating), emptyList(), null, emptyList(), Axis.DURATION, null, FIXED_30)
        val points = result.series.single { it.key.metric == GrowthMetric.FIXED_TIME_DISTANCE }.points
        assertEquals(
            listOf(GrowthValueState.VALUE, GrowthValueState.INCOMPLETE, GrowthValueState.CALCULATING),
            points.map { it.valueState },
        )
        assertEquals(listOf(null, incomplete.tracking.distanceMeters, null), points.map { it.partialDistanceMeters })
        assertNull(points[1].value)
        val moving = result.series.single { it.key.metric == GrowthMetric.CHALLENGE_MOVING }.points
        assertTrue(moving.all { it.partialDistanceMeters == null })
    }

    @Test fun `fixed time distance leaves partial distance empty when the run reached the fixed time but the stored row is missing`() {
        val reached = extendRun(1, FIXED_30, movingMs = FIXED_30)
        val over = extendRun(2, FIXED_30, movingMs = FIXED_30 + 120_000)
        val result = builder.build(listOf(reached, over), emptyList(), null, emptyList(), Axis.DURATION, null, FIXED_30)
        val points = result.series.single { it.key.metric == GrowthMetric.FIXED_TIME_DISTANCE }.points
        assertEquals(listOf(GrowthValueState.INCOMPLETE, GrowthValueState.INCOMPLETE), points.map { it.valueState })
        assertEquals(listOf(null, null), points.map { it.partialDistanceMeters })
        assertTrue(points.all { it.value == null })
    }

    @Test fun `hold journey challenges on fixed time plot the stored continuous moving time and keep the longest as best`() {
        val runs =
            listOf(
                holdRun(40, Axis.DURATION, maxMovingMs = 580_000),
                holdRun(41, Axis.DURATION, maxMovingMs = 640_000),
                holdRun(42, Axis.DURATION, maxMovingMs = null),
            )
        val result = builder.build(runs, emptyList(), null, emptyList(), journeys = listOf(journey(JOURNEY_D, JourneyKind.HOLD)))

        assertEquals(Axis.DURATION, result.axis)
        assertTrue(result.series.none { it.key.metric == GrowthMetric.FIXED_TIME_DISTANCE })
        val line = result.series.single { it.key.metric == GrowthMetric.CONTINUOUS_TIME }
        assertEquals(listOf(580_000.0, 640_000.0, null), line.points.map { it.value })
        assertEquals(
            listOf(GrowthValueState.VALUE, GrowthValueState.VALUE, GrowthValueState.INCOMPLETE),
            line.points.map { it.valueState },
        )
        assertTrue(line.connectPoints)
        assertEquals(GrowthJourneyBest(GrowthMetric.CONTINUOUS_TIME, 640_000.0), result.journeyBests[JOURNEY_D])
    }

    @Test fun `hold journey challenges on fixed distance plot the stored continuous distance on one line across stage goals`() {
        val runs =
            listOf(
                holdRun(40, Axis.DISTANCE, target = 1_100.0, maxDistance = 1_220.0),
                holdRun(41, Axis.DISTANCE, target = 1_200.0, maxDistance = 1_280.0),
                holdRun(42, Axis.DISTANCE, target = 1_300.0, maxDistance = 1_600.0),
            )
        val hold = holdDistanceJourney(JOURNEY_D, 5_000.0)
        val result = builder.build(runs, emptyList(), null, emptyList(), journeys = listOf(hold))

        assertEquals(Axis.RECORD, result.axis)
        assertTrue(result.series.none { it.key.metric == GrowthMetric.RECORD_ACTUAL })
        val line = result.series.single { it.key.metric == GrowthMetric.CONTINUOUS_DISTANCE }
        assertEquals(5_000.0, line.key.targetDistanceMeters)
        assertEquals(listOf(1_220.0, 1_280.0, 1_600.0), line.points.map { it.value })
        assertEquals(GrowthJourneyBest(GrowthMetric.CONTINUOUS_DISTANCE, 1_600.0), result.journeyBests[JOURNEY_D])
    }

    @Test fun `hold journeys with different fixed values stay on separate lines and the current one is drawn`() {
        val tenKm = holdDistanceJourney(JOURNEY_C, 10_000.0, ended = true)
        val fiveKm = holdDistanceJourney(JOURNEY_D, 5_000.0)
        val runs =
            listOf(
                holdRun(40, Axis.DISTANCE, target = 2_000.0, maxDistance = 2_400.0, journeyId = JOURNEY_C),
                holdRun(41, Axis.DISTANCE, target = 1_100.0, maxDistance = 1_220.0, journeyId = JOURNEY_D),
                holdRun(42, Axis.DISTANCE, target = 1_200.0, maxDistance = 1_300.0, journeyId = JOURNEY_D),
            )
        val result = builder.build(runs, emptyList(), null, emptyList(), journeys = listOf(tenKm, fiveKm))

        val line = result.series.single()
        assertEquals(GrowthMetric.CONTINUOUS_DISTANCE, line.key.metric)
        assertEquals(5_000.0, line.key.targetDistanceMeters)
        assertEquals(listOf(1_220.0, 1_300.0), line.points.map { it.value })
        // 끝난 10km 여정은 그 고정값으로 따로 고르면 보인다.
        val past =
            builder.build(
                runs,
                emptyList(),
                null,
                emptyList(),
                axis = Axis.RECORD,
                targetDistanceMeters = 10_000.0,
                journeys = listOf(tenKm, fiveKm),
            )
        assertEquals(
            listOf(2_400.0),
            past.series
                .single()
                .points
                .map { it.value },
        )
    }

    @Test fun `hold challenges whose journey is missing from the list still join the current line`() {
        val current = journey(JOURNEY_D, JourneyKind.HOLD)
        val runs =
            listOf(
                holdRun(40, Axis.DURATION, maxMovingMs = 580_000),
                // 동기화가 늦어 여정 목록에 없는 여정의 기록이다.
                holdRun(41, Axis.DURATION, maxMovingMs = 640_000, journeyId = JOURNEY_C),
            )
        val result = builder.build(runs, emptyList(), null, emptyList(), journeys = listOf(current))

        val line = result.series.single { it.key.metric == GrowthMetric.CONTINUOUS_TIME }
        assertEquals(FIXED_30, line.key.fixedDurationMs)
        assertEquals(listOf(580_000.0, 640_000.0), line.points.map { it.value })
    }

    @Test fun `distance hold challenges whose journey is missing from the list still join the current line`() {
        val current = holdDistanceJourney(JOURNEY_D, 5_000.0)
        val runs =
            listOf(
                holdRun(40, Axis.DISTANCE, target = 1_100.0, maxDistance = 1_220.0),
                holdRun(41, Axis.DISTANCE, target = 1_200.0, maxDistance = 1_300.0, journeyId = JOURNEY_C),
            )
        val result = builder.build(runs, emptyList(), null, emptyList(), journeys = listOf(current))

        assertEquals(
            listOf(1_220.0, 1_300.0),
            result.series
                .single()
                .points
                .map { it.value },
        )
    }

    @Test fun `hold journeys on different fixed times stay on separate lines`() {
        val thirty = journey(JOURNEY_C, JourneyKind.HOLD, ended = true)
        val twenty = journey(JOURNEY_D, JourneyKind.HOLD).copy(fixedGoal = Goal(Axis.DURATION, durationMs = FIXED_20))
        val runs =
            listOf(
                holdRun(40, Axis.DURATION, maxMovingMs = 1_500_000, journeyId = JOURNEY_C),
                holdRun(41, Axis.DURATION, maxMovingMs = 600_000, journeyId = JOURNEY_D),
            )
        val result = builder.build(runs, emptyList(), null, emptyList(), journeys = listOf(thirty, twenty))

        assertEquals(FIXED_20, result.fixedDurationMs)
        val line = result.series.single { it.key.metric == GrowthMetric.CONTINUOUS_TIME }
        assertEquals(FIXED_20, line.key.fixedDurationMs)
        assertEquals(listOf(600_000.0), line.points.map { it.value })
    }

    private fun holdDistanceJourney(
        journeyId: Id,
        meters: Double,
        ended: Boolean = false,
    ): Journey =
        journey(journeyId, JourneyKind.HOLD, ended).copy(
            axis = Axis.DISTANCE,
            fixedGoal = Goal(Axis.DISTANCE, distanceMeters = meters),
            finalGoal = Goal(Axis.DISTANCE, distanceMeters = meters),
        )

    /** 버티기 여정 기록 도전. 009는 버티기에 목표 거리 실측·고정 시간 안 거리를 만들지 않는다. */
    private fun holdRun(
        day: Int,
        axis: Axis,
        target: Double? = null,
        maxMovingMs: Long? = null,
        maxDistance: Double? = null,
        journeyId: Id = JOURNEY_D,
    ): RunRecord {
        val base = reduceRun(day, NEW_RULE, movingMs = 1_000_000)
        val goal = if (axis == Axis.DURATION) Goal(axis, durationMs = 540_000) else Goal(axis, distanceMeters = target)
        return base.copy(
            start =
                base.start.copy(
                    axis = axis,
                    targetDistanceMeters = target,
                    journeyKind = JourneyKind.HOLD,
                    journeyId = journeyId,
                    challengeGoal = goal,
                ),
            goalSnapshot = base.goalSnapshot.copy(goal = goal),
            tracking = base.tracking.copy(maxContinuousMovingMs = maxMovingMs, maxContinuousDistanceMeters = maxDistance),
            report = base.report!!.copy(targetDistanceMeasurement = null, fixedTimeDistanceMeasurement = null),
        )
    }

    private fun extendRun(
        day: Int,
        fixedDurationMs: Long,
        stored: Double? = null,
        calculating: Boolean = false,
        journeyId: Id = JOURNEY_A,
        movingMs: Long? = null,
    ): RunRecord {
        val base =
            RecordsScenarios
                .generate(RecordsScenario.DURATION_SPLIT)
                .foundation.runs
                .single { it.kind == RunKind.CHALLENGE }
        val runId = id(day)
        val startedAt = base.startedAt.plus(Duration.ofDays(day.toLong()))
        val report =
            if (calculating) {
                null
            } else {
                base.report!!.copy(
                    targetDistanceMeasurement = null,
                    fixedTimeDistanceMeasurement =
                        stored?.let {
                            val reachedAt = startedAt.plusMillis(fixedDurationMs)
                            FixedTimeDistanceMeasurement(runId, fixedDurationMs, it, reachedAt, reachedAt, "report-1.3.0")
                        },
                )
            }
        return base.copy(
            id = runId,
            startedAt = startedAt,
            start =
                base.start.copy(
                    runId = runId,
                    axis = Axis.DURATION,
                    journeyId = journeyId,
                    journeyKind = JourneyKind.EXTEND,
                    stageRuleVersion = NEW_RULE,
                    currentStageNumber = 3,
                    selectedStageNumber = 3,
                    challengeStageNumber = 4,
                ),
            goalSnapshot = base.goalSnapshot.copy(goal = Goal(Axis.DURATION, durationMs = fixedDurationMs, distanceMeters = 4_600.0)),
            report = report,
            tracking = movingMs?.let { base.tracking.copy(movingMs = it) } ?: base.tracking,
        )
    }

    private fun reduceRun(
        day: Int,
        ruleVersion: String,
        movingMs: Long,
    ): RunRecord {
        val base =
            RecordsScenarios
                .generate(RecordsScenario.RECORD_SPLIT)
                .foundation.runs
                .first { it.report?.targetDistanceMeasurement != null }
        val runId = id(100 + day)
        val startedAt = base.startedAt.plus(Duration.ofDays(day.toLong()))
        return base.copy(
            id = runId,
            startedAt = startedAt,
            start =
                base.start.copy(
                    runId = runId,
                    axis = Axis.DISTANCE,
                    targetDistanceMeters = 5_000.0,
                    journeyId = JOURNEY_D,
                    journeyKind = JourneyKind.REDUCE,
                    stageRuleVersion = ruleVersion,
                ),
            goalSnapshot = base.goalSnapshot.copy(goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 1_800_000)),
            tracking = base.tracking.copy(distanceMeters = 5_100.0),
            report =
                base.report!!.copy(
                    targetDistanceMeasurement = TargetDistanceMeasurement(runId, 5_000.0, movingMs, startedAt, startedAt, "fixture-009"),
                ),
        )
    }

    private fun distanceAssessment(
        day: Int,
        ruleVersion: String?,
        distance: Double,
        estimated: Long? = null,
    ): Pair<RunRecord, MeasurementResult> {
        val bundle = RecordsScenarios.generate(RecordsScenario.DISTANCE_LINE).foundation
        val run = bundle.runs.single { it.kind == RunKind.ASSESSMENT }
        val measurement = bundle.measurements.single()
        val runId = id(200 + day)
        val newRule = ruleVersion == NEW_RULE
        val moved =
            run.copy(
                id = runId,
                startedAt = run.startedAt.plus(Duration.ofDays(day.toLong())),
                start = run.start.copy(runId = runId, axis = Axis.DISTANCE, targetDistanceMeters = if (newRule) 5_000.0 else null),
            )
        return moved to
            measurement.copy(
                id = id(300 + day),
                runId = runId,
                axis = Axis.DISTANCE,
                goal = if (newRule) Goal(Axis.DISTANCE, distanceMeters = 5_000.0) else measurement.goal,
                distanceMeters = distance,
                estimatedTargetTimeMs = estimated,
                stageRuleVersion = ruleVersion,
            )
    }

    private fun journey(
        journeyId: Id,
        kind: JourneyKind,
        ended: Boolean = false,
    ): Journey {
        val axis = if (kind == JourneyKind.REDUCE) Axis.DISTANCE else Axis.DURATION
        val fixed =
            if (axis == Axis.DURATION) Goal(axis, durationMs = FIXED_30) else Goal(axis, distanceMeters = 5_000.0)
        val finalGoal =
            if (kind == JourneyKind.EXTEND) {
                fixed.copy(distanceMeters = 5_000.0)
            } else if (kind == JourneyKind.REDUCE) {
                fixed.copy(targetTimeMs = 1_700_000)
            } else {
                fixed
            }
        val startedAt = RecordsScenarios.NOW.minus(Duration.ofDays(60))
        return Journey(
            journeyId,
            id(999),
            kind,
            axis,
            fixed,
            finalGoal,
            id(998),
            30,
            JourneyStartBasis.MEASUREMENT,
            null,
            startedAt,
            if (ended) startedAt.plus(Duration.ofDays(1)) else null,
            if (ended) JourneyEndReason.NEXT_JOURNEY else null,
        )
    }

    private fun id(n: Int) = Id(UUID.fromString("00000000-0000-4000-8000-%012d".format(n)))

    private companion object {
        const val NEW_RULE = "stage-2.0.0"
        const val FIXED_20 = 1_200_000L
        const val FIXED_30 = 1_800_000L
        val JOURNEY_A = Id(UUID.fromString("0a000000-0000-4000-8000-000000000001"))
        val JOURNEY_B = Id(UUID.fromString("0a000000-0000-4000-8000-000000000002"))
        val JOURNEY_C = Id(UUID.fromString("0a000000-0000-4000-8000-000000000003"))
        val JOURNEY_D = Id(UUID.fromString("0a000000-0000-4000-8000-000000000004"))
    }
}
