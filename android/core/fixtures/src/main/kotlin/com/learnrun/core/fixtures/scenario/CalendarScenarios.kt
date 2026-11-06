package com.learnrun.core.fixtures.scenario

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.fixtures.JourneySpec
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleFactory
import com.learnrun.core.fixtures.TrackSpec
import com.learnrun.core.fixtures.challengeGoalAfter
import com.learnrun.core.fixtures.stageBundle
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.floor

/** 009·011·004·012가 읽는 체중·목표 거리·달력·사다리 표본. 시작 당시 값이 그대로 남는지 본다. */
internal object CalendarScenarios {
    private val ZONE_CANDIDATES = listOf(ZoneId.of("Asia/Seoul"), ZoneId.of("America/Los_Angeles"))

    // 프로필 체중이 없어 시작 조건에 기본 65kg·DEFAULT를 남긴다.
    fun noWeight(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3, weightKg = null)
        val run =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(1), 7),
                    distanceMeters = f.vary(3_300.0, 0.02),
                    paceSecPerKm = f.vary(425.0),
                ),
            )
        return f.stageBundle(setup, listOf(run.run))
    }

    fun targetDistanceReached(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(axis = Axis.RECORD, currentStage = 2)
        val run =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(2), 7),
                    distanceMeters = f.vary(5_200.0, 0.01),
                    paceSecPerKm = f.vary(400.0),
                ),
            )
        return f.stageBundle(setup, listOf(run.run))
    }

    // 목표 거리를 못 채워 실측 행이 없다. 측정 때 남긴 예상 기록으로 대체하지 않는다.
    fun targetDistanceIncomplete(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(axis = Axis.RECORD, currentStage = 2)
        val run =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(2), 7),
                    distanceMeters = f.vary(3_800.0, 0.02),
                    paceSecPerKm = f.vary(410.0),
                    completed = false,
                ),
            )
        return f.stageBundle(setup, listOf(run.run))
    }

    // 일요일 23:50에 시작해 월요일에 끝난 run은 시작한 날의 주에 남는다. 주간 빈도 변경도 그 월요일에 적용된다.
    fun weekBoundary(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val sunday = f.lastMonday.minusDays(1)
        val lateRun =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(startedAt = f.at(sunday, 23, 50), distanceMeters = f.vary(3_300.0, 0.01), paceSecPerKm = f.vary(420.0)),
            )
        val mondayRun =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(startedAt = f.at(f.lastMonday, 19), distanceMeters = f.vary(3_200.0, 0.02), paceSecPerKm = f.vary(425.0)),
            )
        val change =
            GoalChangeReservation
                .create(
                    id = f.newId(),
                    userId = f.owner,
                    previousValue = GoalChangeValue.WeeklyFrequency(3),
                    newValue = GoalChangeValue.WeeklyFrequency(4),
                    changedAt = f.at(sunday, 22),
                    zoneId = f.zone,
                ).let { it.copy(status = GoalChangeStatus.APPLIED, appliedAt = f.at(it.effectiveOn, 0)) }
        return f.stageBundle(
            setup,
            listOf(lateRun.run, mondayRun.run),
            goalChanges = listOf(change),
            profile = setup.profile.copy(weeklyFrequency = 4),
        )
    }

    // 기기 시간대와 크게 다른 곳에서 시작한 run. 저장된 날짜는 시작 당시 시간대 기준이다.
    fun timezoneChanged(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val day = f.lastMonday.plusDays(2)
        val deviceOffset =
            f.zone.rules
                .getOffset(f.at(day, 12))
                .totalSeconds
        val travelZone =
            ZONE_CANDIDATES.first {
                abs(it.rules.getOffset(f.at(day, 12)).totalSeconds - deviceOffset) >= 8 * 3600
            }
        val ahead = travelZone.rules.getOffset(f.at(day, 12)).totalSeconds > deviceOffset
        // 여행지가 앞서면 새벽, 뒤면 밤에 시작해 기기 시간대 날짜와 어긋나게 한다.
        val startedAt = f.at(day, if (ahead) 1 else 23, zoneId = travelZone)
        val run =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(startedAt = startedAt, distanceMeters = f.vary(3_300.0, 0.02), paceSecPerKm = f.vary(425.0)),
                zoneId = travelZone,
            )
        return f.stageBundle(setup, listOf(run.run), state = setup.state.copy(belongingWeek = run.run.start.belongingWeek))
    }

    /**
     * 1.6.0 전 기록. 재측정 예약(NEXT_STAGE_RUN)으로 사다리를 바꾸고 번호를 이어 붙였다. 이전 run은 이전 사다리 값을 그대로 둔다.
     * 1.6.0부터는 이렇게 새로 만들지 않지만 저장된 이전 행을 그대로 읽는지 보려고 남긴다(data-model 10·11절).
     */
    fun ladderReplaced(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val before =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(1), 7),
                    distanceMeters = f.vary(3_200.0, 0.02),
                    paceSecPerKm = f.vary(425.0),
                ),
            )
        val reassessment =
            f.assessment(
                type = MeasurementType.REASSESSMENT,
                axis = Axis.DISTANCE,
                startedAt = f.at(f.lastMonday.plusDays(2), 7),
                valid = true,
                distanceMeters = 3_000.0,
                consent = setup.consentSnapshot,
            )
        val newLadderId = f.newId()
        val newStart = setup.state.currentStageNumber + 1
        val newGoalFor = { stage: Int -> Goal(Axis.DISTANCE, distanceMeters = 3_300.0 + 400.0 * (stage - newStart)) }
        val newPace = PaceRange(f.vary(380.0), f.vary(440.0))
        val selectedAt = reassessment.track.endedAt!!.plusSeconds(600)
        val appliedAt = f.at(f.lastMonday.plusDays(4), 7)
        val appliedWeek = RunCalendar.belongingWeekOf(RunCalendar.localDateOf(appliedAt, f.zone))
        val reservation =
            LadderReservation(
                id = f.newId(),
                userId = f.owner,
                measurementId = reassessment.measurement.id,
                axis = Axis.DISTANCE,
                goal = setup.profile.goal,
                recommendedFirstGoal = newGoalFor(newStart),
                reason = "SAMPLE_REASSESSMENT",
                recommendedPace = newPace,
                choice = LadderChoice.DEFAULT,
                selectedFirstGoal = newGoalFor(newStart),
                selectedAt = selectedAt,
                boundary = ReservationBoundary.NEXT_STAGE_RUN,
                status = LadderReservationStatus.APPLIED,
                appliedLadderId = newLadderId,
                startStageNumber = newStart,
                appliedAt = appliedAt,
                appliedWeek = appliedWeek,
            )
        val history =
            LadderReplacementHistory(
                id = f.newId(),
                userId = f.owner,
                previousLadderId = setup.ladderId,
                newLadderId = newLadderId,
                reason = LadderReplacementReason.REASSESSMENT,
                referenceRunId = reassessment.run.id,
                goalChangeReservationId = null,
                selectedAt = selectedAt,
                appliedAt = appliedAt,
                appliedWeek = appliedWeek,
                previousLastStageNumber = setup.state.currentStageNumber,
                newStartStageNumber = newStart,
                newAxis = Axis.DISTANCE,
                newGoal = newGoalFor(newStart),
            )
        val state =
            setup.state.copy(
                currentStageNumber = newStart,
                reachedAt = appliedAt,
                maintenanceGoal = newGoalFor(newStart),
                challengeGoal = newGoalFor(newStart + 1),
                targetPace = newPace,
                ladderId = newLadderId,
                firstStageNumber = newStart,
                firstStageGoal = newGoalFor(newStart),
                assessmentId = reassessment.measurement.id,
            )
        // 교체는 다음 스테이지 달리기 출발 트랜잭션에서 적용된다.
        val after =
            f.stageRun(
                setup.copy(state = state, goalFor = newGoalFor),
                RunKind.MAINTENANCE,
                TrackSpec(startedAt = appliedAt, distanceMeters = f.vary(3_500.0, 0.02), paceSecPerKm = f.vary(415.0)),
            )
        return f.stageBundle(
            setup,
            listOf(before.run, after.run),
            state = state,
            extraRuns = listOf(reassessment.run),
            extraMeasurements = listOf(reassessment.measurement),
            reservations = listOf(setup.reservation, reservation),
            replacements = listOf(history),
        )
    }

    /**
     * 1.6.0 다음 여정. 30분 버티기 여정의 마지막 스테이지 도전을 통과하고 다음 목표를 정해 30분 늘리기 여정을 만든다.
     * 새 여정은 스테이지 1부터이고 1단계 목표 거리는 마지막으로 깬 run의 30분 안 거리다(004 FR-008·FR-039, 표본 값).
     * 이전 여정과 그 run은 바꾸지 않는다.
     */
    fun journeySwitched(f: SampleFactory): SampleBundle {
        val fixed = Goal(Axis.DURATION, durationMs = 30L * 60_000)
        val holdSpec = JourneySpec(JourneyKind.HOLD, fixed, stageCount = 6)
        val setup = f.stageSetup(currentStage = holdSpec.stageCount - 1, journeySpec = holdSpec)
        val previous = setup.journey!!
        val lastClear =
            f.stageRun(
                setup,
                RunKind.CHALLENGE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(1), 7),
                    distanceMeters = f.vary(4_900.0, 0.01),
                    paceSecPerKm = f.vary(410.0, 0.01),
                ),
            )
        val selectedAt = lastClear.track.endedAt!!.plusSeconds(600)
        val appliedAt = selectedAt
        val appliedWeek = RunCalendar.belongingWeekOf(RunCalendar.localDateOf(appliedAt, f.zone))
        // 직전 여정에서 마지막으로 깬 값(30분 안 거리)을 0.9 없이 10m 단위로 내려 쓴다.
        val lastClearedDistance = floor(lastClear.track.distanceAt(fixed.durationMs!!) / 10) * 10
        val extendSpec = JourneySpec(JourneyKind.EXTEND, fixed, stageCount = 12, firstValue = lastClearedDistance)
        val newLadderId = f.newId()
        val next =
            Journey(
                id = f.newId(),
                userId = f.owner,
                kind = extendSpec.kind,
                axis = extendSpec.axis,
                fixedGoal = extendSpec.fixedGoal,
                finalGoal = extendSpec.finalGoal,
                ladderId = newLadderId,
                stageCount = extendSpec.stageCount,
                startBasis = JourneyStartBasis.PREVIOUS_JOURNEY,
                startBasisId = previous.id,
                startedAt = appliedAt,
                endedAt = null,
                endReason = null,
            )
        val history =
            LadderReplacementHistory(
                id = f.newId(),
                userId = f.owner,
                previousLadderId = previous.ladderId,
                newLadderId = newLadderId,
                reason = LadderReplacementReason.NEXT_JOURNEY,
                referenceRunId = lastClear.run.id,
                goalChangeReservationId = null,
                selectedAt = selectedAt,
                appliedAt = appliedAt,
                appliedWeek = appliedWeek,
                previousLastStageNumber = previous.stageCount,
                newStartStageNumber = 1,
                newAxis = next.axis,
                newGoal = extendSpec.goalFor(1),
                previousJourneyId = previous.id,
                newJourneyId = next.id,
                newJourneyKind = next.kind,
            )
        val state =
            setup.state.copy(
                currentStageNumber = 1,
                reachedAt = appliedAt,
                maintenanceGoal = extendSpec.goalFor(1),
                challengeGoal = next.challengeGoalAfter(1, extendSpec::goalFor),
                ladderId = newLadderId,
                firstStageNumber = 1,
                firstStageGoal = extendSpec.goalFor(1),
                journeyId = next.id,
                journeyKind = next.kind,
            )
        val after =
            f.stageRun(
                setup.copy(state = state, goalFor = extendSpec::goalFor, journey = next),
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(3), 7),
                    distanceMeters = f.vary(5_000.0, 0.01),
                    paceSecPerKm = f.vary(385.0, 0.01),
                ),
            )
        return f.stageBundle(
            setup,
            listOf(lastClear.run, after.run),
            state = state,
            replacements = listOf(history),
            journeys = listOf(previous.copy(endedAt = appliedAt, endReason = JourneyEndReason.NEXT_JOURNEY), next),
        )
    }
}
