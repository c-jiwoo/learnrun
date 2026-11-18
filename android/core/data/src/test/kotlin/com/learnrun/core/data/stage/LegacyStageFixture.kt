package com.learnrun.core.data.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.fake.FixedClock

/**
 * `stage-1.x` 사다리만 있는 계정(004 FR-043) 표본. 새 주 샘플은 stage-2.0.0 여정이라 같은 측정·예약으로
 * 1.6.0 전 고정 폭 사다리(1단계 12분)를 다시 만들고 여정 필드를 뗀다. 004 LegacyResetTest와 003 LegacyStageRebuildTest가 같이 쓴다.
 */
internal object LegacyStageFixture {
    fun legacySample(
        journey: SampleBundle,
        clock: FixedClock,
    ): SampleBundle {
        val state = requireNotNull(journey.stageState)
        val firstGoal = Goal(Axis.DURATION, durationMs = 12L * 60_000)
        val reservation =
            journey.ladderReservations
                .single { it.appliedLadderId == state.ladderId }
                .copy(recommendedFirstGoal = firstGoal, selectedFirstGoal = firstGoal, appliedJourneyId = null, journeyKind = null)
        val calculator = LadderCalculator()
        val ladder =
            calculator.create(
                source = LadderSource.FIRST_ASSESSMENT,
                axis = Axis.DURATION,
                targetDistanceMeters = null,
                firstGoal = firstGoal,
                firstPace = reservation.recommendedPace,
                firstStageNumber = 1,
                basis =
                    LadderBasis(
                        userId = journey.profile.userId,
                        ladderReservationId = reservation.id,
                        basisMeasurementId = reservation.measurementId,
                    ),
                clock = FixedClock(requireNotNull(reservation.appliedAt), clock.zoneId()),
            )
        val step = requireNotNull(calculator.stepAt(ladder, state.currentStageNumber))
        return journey.copy(
            journeys = emptyList(),
            stageLadders = listOf(ladder),
            ladderReservations =
                journey.ladderReservations.map {
                    if (it.id == reservation.id) reservation.copy(appliedLadderId = ladder.id) else it
                },
            measurements = journey.measurements.map { it.copy(stageRuleVersion = null) },
            runs = journey.runs.map { it.copy(start = it.start.copy(journeyId = null, journeyKind = null, stageRuleVersion = null)) },
            stageState =
                state.copy(
                    ladderId = ladder.id,
                    axis = ladder.axis,
                    firstStageGoal = ladder.firstStageGoal,
                    maintenanceGoal = step.maintenanceGoal,
                    challengeGoal = step.challengeGoal,
                    targetPace = step.paceRange,
                    journeyId = null,
                    journeyKind = null,
                ),
        )
    }
}
