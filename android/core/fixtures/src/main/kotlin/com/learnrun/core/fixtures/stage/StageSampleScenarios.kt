package com.learnrun.core.fixtures.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleFactory
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.stageBundle

/** 004 샘플 등록 지점. 기존 측정·동의 표본에 실제 사다리 규칙과 주간 안내를 더한다. */
internal object StageSampleScenarios {
    fun week3xFresh(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(axis = Axis.DURATION, currentStage = 5)
        val calculator = LadderCalculator()
        val ladder =
            calculator.create(
                source = LadderSource.FIRST_ASSESSMENT,
                axis = setup.state.axis,
                targetDistanceMeters = null,
                firstGoal = setup.reservation.selectedFirstGoal!!,
                firstPace = setup.reservation.recommendedPace,
                firstStageNumber = 1,
                basis =
                    LadderBasis(
                        userId = f.owner,
                        ladderReservationId = setup.reservation.id,
                        basisMeasurementId = setup.assessment.measurement.id,
                    ),
                clock = FixedClock(setup.reservation.appliedAt!!, f.zone),
            )
        val current = checkNotNull(calculator.stepAt(ladder, 5))
        val frequency = requireNotNull(setup.profile.weeklyFrequency)
        val guide =
            WeeklyRunGuide(
                userId = f.owner,
                weekStart = WeekCalendar.weekOf(f.now, f.zone),
                zoneId = f.zone,
                weeklyFrequency = frequency,
                axis = ladder.axis,
                slotKinds = WeeklyPlanner().slotKinds(frequency),
                recognizedRunIds = emptySet(),
                lowerStageSuggestedAt = null,
                createdAt = f.now,
                revision = 0,
                updatedAt = f.now,
            )
        return f
            .stageBundle(
                setup = setup,
                stageRuns = emptyList(),
                state =
                    setup.state.copy(
                        ladderId = ladder.id,
                        firstStageGoal = ladder.firstStageGoal,
                        maintenanceGoal = current.maintenanceGoal,
                        challengeGoal = current.challengeGoal,
                        targetPace = current.paceRange,
                        belongingWeek = guide.weekStart,
                    ),
                reservations = listOf(setup.reservation.copy(appliedLadderId = ladder.id)),
            ).copy(stageLadders = listOf(ladder), weeklyRunGuides = listOf(guide))
    }
}
