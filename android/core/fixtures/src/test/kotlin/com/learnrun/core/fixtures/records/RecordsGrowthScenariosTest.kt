package com.learnrun.core.fixtures.records

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.InMemoryRepositories
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class RecordsGrowthScenariosTest {
    // quickstart §3 목록을 독립적으로 적어 enum과 builder가 함께 빠진 경우도 잡는다.
    private val growthNames =
        listOf(
            "DISTANCE_LINE",
            "RECORD_SPLIT",
            "RECORD_CALCULATING",
            "DURATION_SPLIT",
            "CONFIG_SPLIT",
            "SINGLE_POINT",
            "MISSING_INFO",
            "INVALID_REASSESS",
            "KEEP_LADDER",
            "LOWER_STAGE_KEEP",
            "LATE_OLD_LADDER",
            "AXIS_CHANGED",
        )

    private fun fixture(name: String) = RecordsScenarios.generate(RecordsScenario.valueOf(name))

    @Test
    fun `all quickstart section 3 inputs are registered deterministic and valid`() {
        growthNames.forEach { name ->
            val first = fixture(name)
            assertEquals(first, fixture(name), name)
            // 저장 직후의 AXIS_CHANGED는 bundle 검증의 profile·stage 축 일치 조건과 다르다.
            if (name != "AXIS_CHANGED") {
                assertTrue(first.foundation.validate() is DomainResult.Success, "$name: ${first.foundation.validate()}")
            }
            assertEquals(RecordsScenarios.NOW, first.foundation.generatedAt)
            assertTrue(first.foundation.runs.all { it.endedAt != null }, name)
            assertTrue(first.foundation.measurements.all { m -> first.foundation.runs.any { it.id == m.runId } }, name)
        }
    }

    @Test
    fun `growth run consent references belong to the returned bundle across seeds and owners`() {
        listOf(RecordsScenarios.SEED, RecordsScenarios.SEED + 1).forEach { seed ->
            listOf(RecordsScenarios.OWNER, RecordsScenarios.OTHER_OWNER).forEach { owner ->
                growthNames.forEach { name ->
                    val bundle = RecordsScenarios.generate(RecordsScenario.valueOf(name), seed, owner).foundation
                    bundle.runs.forEach { run ->
                        listOf(
                            ConsentKind.AI_FEEDBACK to run.start.aiConsentId,
                            ConsentKind.TRAINING to run.start.trainingConsentId,
                        ).forEach { (kind, id) ->
                            val consent = bundle.consents.single { it.id == id }
                            assertEquals(kind, consent.kind, name)
                            assertEquals(owner, consent.userId, name)
                            assertTrue(consent.agreedAt <= run.startedAt, name)
                        }
                    }
                    if (name != "AXIS_CHANGED") {
                        assertTrue(bundle.validate() is DomainResult.Success, "$name: ${bundle.validate()}")
                    }
                }
            }
        }
    }

    @Test
    fun `growth inputs seed through existing repositories and preserve raw legacy rows`() =
        runTest {
            growthNames.forEach { name ->
                val fixture = fixture(name)
                val bundle = fixture.foundation
                val repositories =
                    InMemoryRepositories(
                        bundle.owner,
                        RecordsScenarios.clock(),
                        SeededIdGenerator(bundle.seed),
                        bundle.consentVersions,
                    )
                var received: RecordsFixture? = null
                val result =
                    fixture.seedInto(repositories.asSampleRepositories()) { input ->
                        received = input
                        DomainResult.Success(Unit)
                    }
                assertTrue(result is DomainResult.Success, "$name: $result")
                assertEquals(fixture, received, name)
                assertEquals(fixture.legacyMeasurements, received!!.legacyMeasurements, name)
            }
        }

    @Test
    fun `CHALLENGE selects current while lower stage stays MAINTENANCE`() {
        val fixtures = listOf("LATE_RPE", "WEEK_4_OF_3", "DISTANCE_LINE", "RECORD_SPLIT", "DURATION_SPLIT")
        fixtures.forEach { name ->
            val challenges = fixture(name).foundation.runs.filter { it.kind == RunKind.CHALLENGE }
            assertTrue(challenges.isNotEmpty(), name)
            challenges.forEach { run ->
                assertEquals(run.start.currentStageNumber, run.start.selectedStageNumber, name)
                assertEquals(run.start.currentStageNumber!! + 1, run.start.challengeStageNumber, name)
                assertEquals(run.start.challengeStageNumber, run.goalSnapshot.stageNumber, name)
                assertEquals(run.start.challengeGoal, run.goalSnapshot.goal, name)
            }
        }
        val lower = fixture("LOWER_STAGE_KEEP").foundation.runs.single { it.kind == RunKind.MAINTENANCE }
        assertEquals(6, lower.start.currentStageNumber)
        assertEquals(5, lower.start.selectedStageNumber)
        assertNull(lower.start.challengeStageNumber)
        assertFalse(lower.judgement.promotionApplied)
        val past = fixture("PAST_LOWER_STAGE").foundation.runs.single { it.kind == RunKind.MAINTENANCE }
        assertEquals(6, past.start.currentStageNumber)
        assertEquals(5, past.start.selectedStageNumber)
    }

    @Test
    fun `DISTANCE_LINE starts with 2km measurement and retains three challenge inputs`() {
        val bundle = fixture("DISTANCE_LINE").foundation
        assertEquals(listOf(2_000.0, 2_400.0, 2_800.0, 3_000.0), bundle.runs.map { it.tracking.distanceMeters })
        assertEquals(MeasurementType.FIRST, bundle.measurements.single().type)
        assertEquals(3, bundle.runs.count { it.kind == RunKind.CHALLENGE })
    }

    @Test
    fun `RECORD_SPLIT retains saved estimate measured finish and incomplete challenge`() {
        val bundle = fixture("RECORD_SPLIT").foundation
        val measurement = bundle.measurements.single()
        assertEquals(3_000.0, measurement.distanceMeters)
        assertEquals(1_930_000L, measurement.estimatedTargetTimeMs)
        assertEquals(5_000.0, measurement.goal!!.distanceMeters)
        val measured = bundle.runs.single { it.tracking.distanceMeters == 5_000.0 }
        assertEquals(1_880_000L, measured.report!!.targetDistanceMeasurement!!.movingMs)
        assertEquals(measured.id, measured.report!!.targetDistanceMeasurement!!.runId)
        val incomplete = bundle.runs.single { it.tracking.distanceMeters == 4_000.0 }
        assertNull(incomplete.report!!.targetDistanceMeasurement)
        assertEquals(JudgementStatus.FAILED, incomplete.judgement.status)
        assertFalse(incomplete.tracking.completed!!)
    }

    @Test
    fun `RECORD_CALCULATING has completed watch tracking but no report or final judgement`() {
        val run = fixture("RECORD_CALCULATING").foundation.runs.single { it.kind == RunKind.CHALLENGE }
        assertEquals(RunMode.PHONE_WATCH, run.mode)
        assertEquals(Axis.RECORD, run.start.axis)
        assertTrue(run.tracking.completed!!)
        assertNull(run.report)
        assertEquals(JudgementStatus.PENDING, run.judgement.status)
        assertFalse(run.judgement.promotionApplied)
    }

    @Test
    fun `DURATION_SPLIT stores 10min assessment and 20min moving with 5min rest`() {
        val bundle = fixture("DURATION_SPLIT").foundation
        val measurement = bundle.measurements.single()
        assertEquals(600_000L, measurement.sustainedMs)
        assertEquals(AssessmentConfiguration.COMFORTABLE, measurement.configuration)
        val run = bundle.runs.single { it.kind == RunKind.CHALLENGE }
        assertEquals(1_200_000L, run.tracking.movingMs)
        assertEquals(1_500_000L, run.tracking.elapsedMs)
        assertEquals(600_000L, run.tracking.maxContinuousMovingMs)
        assertEquals(false, run.tracking.durationGoalAchieved)
        assertEquals(
            300_000L,
            java.time.Duration
                .between(
                    run.tracking.pauses
                        .single()
                        .startedAt,
                    run.tracking.pauses
                        .single()
                        .endedAt,
                ).toMillis(),
        )
    }

    @Test
    fun `CONFIG_SPLIT retains configurations times and applied ladder history`() {
        val bundle = fixture("CONFIG_SPLIT").foundation
        assertEquals(
            listOf(AssessmentConfiguration.WALK_RUN, AssessmentConfiguration.COMFORTABLE),
            bundle.measurements.map { it.configuration },
        )
        assertEquals(listOf(600_000L, 720_000L), bundle.measurements.map { it.sustainedMs })
        val history = bundle.ladderReplacements.single()
        assertEquals(history.previousLastStageNumber + 1, history.newStartStageNumber)
        assertEquals(history.newLadderId, bundle.stageState!!.ladderId)
        assertEquals(RecordsScenarios.WEEK_START, history.appliedWeek)
        assertTrue(bundle.runs.any { it.start.ladderId == history.previousLadderId })
        assertTrue(bundle.runs.any { it.start.ladderId == history.newLadderId })
    }

    @Test
    fun `CONFIG_SPLIT applies replacement at the next stage start after reassessment and selection`() {
        val bundle = fixture("CONFIG_SPLIT").foundation
        val history = bundle.ladderReplacements.single()
        val reassessment = bundle.measurements.single { it.type == MeasurementType.REASSESSMENT }
        val reservation = bundle.ladderReservations.single { it.measurementId == reassessment.id }
        val before = bundle.runs.single { it.start.ladderId == history.previousLadderId }
        val after = bundle.runs.single { it.start.ladderId == history.newLadderId }
        val initial = bundle.ladderReservations.single { it.boundary == ReservationBoundary.INITIAL_SELECTION }
        val first = bundle.measurements.single { it.type == MeasurementType.FIRST }

        assertTrue(first.measuredAt < initial.selectedAt!!)
        assertTrue(initial.appliedAt!! <= before.startedAt)
        assertTrue(before.endedAt!! < reassessment.measuredAt)
        assertEquals(reassessment.runId, history.referenceRunId)
        assertTrue(reassessment.measuredAt < history.selectedAt)
        assertTrue(history.selectedAt < after.startedAt)
        assertEquals(history.selectedAt, reservation.selectedAt)
        assertEquals(after.startedAt, history.appliedAt)
        assertEquals(history.appliedAt, reservation.appliedAt)
        assertEquals(history.appliedAt, bundle.stageState!!.reachedAt)
        assertEquals(after.start.belongingWeek, history.appliedWeek)
        assertEquals(history.appliedWeek, reservation.appliedWeek)
        assertEquals(LadderReservationStatus.APPLIED, reservation.status)
        assertEquals(history.newLadderId, reservation.appliedLadderId)
        assertTrue(after.endedAt!! <= RecordsScenarios.NOW)

        val source = SampleRunGenerator.generate(SampleScenario.LADDER_REPLACED, bundle.seed, RecordsScenarios.clock(), bundle.owner)
        listOf(before, after).forEach { run ->
            val original = source.runs.single { it.id == run.id }
            val shift = Duration.between(original.startedAt, run.startedAt)
            assertEquals(Duration.ofDays(7), shift)
            assertEquals(original.tracking.movingMs, run.tracking.movingMs)
            assertEquals(original.tracking.distanceMeters, run.tracking.distanceMeters)
            assertEquals(original.judgement.copy(finalizedAt = original.judgement.finalizedAt!!.plus(shift)), run.judgement)
            assertEquals(original.endedAt!!.plus(shift), run.endedAt)
            assertEquals(original.checkIn!!.recordedAt.plus(shift), run.checkIn!!.recordedAt)
            assertEquals(original.tracking.routePoints.map { it.copy(at = it.at.plus(shift)) }, run.tracking.routePoints)
            assertEquals(original.tracking.cadenceSamples.map { it.copy(at = it.at.plus(shift)) }, run.tracking.cadenceSamples)
            assertEquals(original.tracking.weather.map { it.copy(at = it.at.plus(shift)) }, run.tracking.weather)
            assertEquals(
                original.report!!
                    .calories!!
                    .calculatedAt
                    .plus(shift),
                run.report!!.calories!!.calculatedAt,
            )
        }
    }

    @Test
    fun `SINGLE_POINT has one valid duration measurement without challenge or reassessment`() {
        val bundle = fixture("SINGLE_POINT").foundation
        assertEquals(1, bundle.runs.size)
        assertEquals(MeasurementType.FIRST, bundle.measurements.single().type)
        assertEquals(Axis.DURATION, bundle.measurements.single().axis)
        assertTrue(bundle.measurements.single().valid)
    }

    @Test
    fun `MISSING_INFO keeps raw nulls without substituting profile configuration or moving time`() {
        val fixture = fixture("MISSING_INFO")
        assertEquals(2, fixture.legacyMeasurements.size)
        assertTrue(fixture.foundation.measurements.isEmpty())
        assertNull(fixture.foundation.stageState)
        val noConfiguration = fixture.legacyMeasurements.single { it.configuration == null }
        val noSustained = fixture.legacyMeasurements.single { it.sustainedMs == null }
        assertEquals(600_000L, noConfiguration.sustainedMs)
        assertEquals(AssessmentConfiguration.COMFORTABLE, noSustained.configuration)
        fixture.legacyMeasurements.forEach { row ->
            assertTrue(row.valid)
            assertTrue(
                fixture.foundation.runs
                    .single { it.id == row.runId }
                    .tracking.movingMs > 0,
            )
        }
    }

    @Test
    fun `INVALID_REASSESS preserves valid basis and invalid source reason`() {
        val bundle = fixture("INVALID_REASSESS").foundation
        val first = bundle.measurements.single { it.type == MeasurementType.FIRST }
        val invalid = bundle.measurements.single { it.type == MeasurementType.REASSESSMENT }
        assertTrue(first.valid)
        assertFalse(invalid.valid)
        assertEquals("SHORT_MOVING_TIME", invalid.invalidReason)
        assertNull(invalid.perceivedExertion)
        assertEquals(first.id, bundle.stageState!!.assessmentId)
        assertTrue(bundle.ladderReservations.none { it.measurementId == invalid.id })
    }

    @Test
    fun `KEEP_LADDER saves a new measurement and terminal KEEP without replacement`() {
        val bundle = fixture("KEEP_LADDER").foundation
        val first = bundle.measurements.single { it.type == MeasurementType.FIRST }
        val reassessment = bundle.measurements.single { it.type == MeasurementType.REASSESSMENT }
        val keep = bundle.ladderReservations.single { it.measurementId == reassessment.id }
        assertTrue(reassessment.valid)
        assertTrue(reassessment.measuredAt > first.measuredAt)
        assertEquals(LadderChoice.KEEP, keep.choice)
        assertEquals(LadderReservationStatus.KEPT, keep.status)
        assertNull(keep.appliedLadderId)
        assertTrue(bundle.ladderReplacements.isEmpty())
        assertEquals(first.id, bundle.stageState!!.assessmentId)
    }

    @Test
    fun `LOWER_STAGE_KEEP and LATE_OLD_LADDER reuse foundation snapshots and judgements`() {
        listOf(
            "LOWER_STAGE_KEEP" to SampleScenario.STAGE_LOWER_SELECTION,
            "LATE_OLD_LADDER" to SampleScenario.STAGE_LATE_OLD_JOURNEY_PASS,
        ).forEach { (name, source) ->
            val expected = SampleRunGenerator.generate(source, RecordsScenarios.SEED, RecordsScenarios.clock(), RecordsScenarios.OWNER)
            val actual = fixture(name).foundation
            assertEquals(expected, actual)
        }
        val late = fixture("LATE_OLD_LADDER").foundation
        val oldRun = late.runs.single { it.kind == RunKind.CHALLENGE }
        val history = late.ladderReplacements.single()
        assertNotEquals(oldRun.start.ladderId, late.stageState!!.ladderId)
        assertEquals(JudgementStatus.PASSED, oldRun.judgement.status)
        assertFalse(oldRun.judgement.promotionApplied)
        assertTrue(oldRun.judgement.finalizedAt!! > history.appliedAt)
    }

    @Test
    fun `AXIS_CHANGED saves duration profile before reconciling the distance ladder`() {
        val bundle = fixture("AXIS_CHANGED").foundation
        val stage = bundle.stageState!!
        assertEquals(Axis.DURATION, bundle.profile.axis)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_200_000), bundle.profile.goal)
        assertTrue(bundle.profile.validate(2026) is DomainResult.Success)
        assertNull(bundle.profile.targetDistanceMeters)
        assertEquals(Axis.DISTANCE, stage.axis)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 3_000.0), stage.maintenanceGoal)
        assertEquals(stage.maintenanceGoal, stage.firstStageGoal)
        assertEquals(stage.maintenanceGoal, stage.challengeGoal)
        assertTrue(stage.validate() is DomainResult.Success)
        assertTrue(bundle.goalChangeReservations.isEmpty())
        assertTrue(bundle.ladderReplacements.isEmpty())
        assertTrue(bundle.runs.isNotEmpty())
        bundle.runs.forEach { run ->
            assertEquals(Axis.DISTANCE, run.start.axis)
            assertEquals(stage.maintenanceGoal, run.goalSnapshot.goal)
            assertTrue(run.validate() is DomainResult.Success)
        }
        assertEquals(Axis.DISTANCE, bundle.measurements.single().axis)
        assertEquals(stage.maintenanceGoal, bundle.measurements.single().goal)
    }
}
