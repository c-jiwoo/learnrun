package com.learnrun.core.domain.records

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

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

    @Test fun `WEEK_4_OF_3 excludes real maintenance and interval records from growth`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.WEEK_4_OF_3).foundation
        assertTrue(bundle.runs.any { it.kind == RunKind.INTERVAL })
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
        val point = result.series.flatMap { it.points }.single { it.sourceRunId == run.id }
        assertEquals(run.start.ladderId, point.ladderId)
        assertEquals(run.start.currentStageNumber, point.stageNumbers!!.current)
        assertEquals(run.start.challengeGoal, point.challengeGoal)
        assertEquals(run.judgement.status, point.judgementState)
        assertEquals(run.judgement.promotionApplied, point.promotionApplied)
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
}
