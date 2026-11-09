package com.learnrun.core.fixtures

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.consent.ConsentSnapshot
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.fixtures.scenario.CalendarScenarios
import com.learnrun.core.fixtures.scenario.DeviceScenarios
import com.learnrun.core.fixtures.scenario.FatigueSampleScenarios
import com.learnrun.core.fixtures.scenario.StageRunScenarios
import com.learnrun.core.fixtures.stage.StageSampleScenarios

/**
 * 샘플 기록 생성기(android-interfaces.md). 같은 seed·clock·owner면 같은 id·수치·시각을 만든다.
 * debug 빌드와 테스트에서만 쓰며 서버 sample endpoint는 없다.
 */
object SampleRunGenerator {
    fun generate(
        scenario: SampleScenario,
        seed: Long,
        clock: Clock,
        owner: UserId,
    ): SampleBundle {
        val factory = SampleFactory(scenario, seed, clock, owner)
        return when (scenario) {
            SampleScenario.FIRST_VALID -> firstValid(factory)
            SampleScenario.INVALID_ASSESSMENT -> invalidAssessment(factory)
            SampleScenario.MAINTENANCE -> StageRunScenarios.maintenance(factory)
            SampleScenario.CHALLENGE_PASS -> StageRunScenarios.challengePass(factory)
            SampleScenario.CHALLENGE_FAIL -> StageRunScenarios.challengeFail(factory)
            SampleScenario.FATIGUE -> FatigueSampleScenarios.fatigue(factory)
            SampleScenario.HIGH_HEART_RATE -> FatigueSampleScenarios.highHeartRate(factory)
            SampleScenario.WATCH_ONLY -> DeviceScenarios.watchOnly(factory)
            SampleScenario.NO_CADENCE -> DeviceScenarios.noCadence(factory)
            SampleScenario.PERMISSION_REVOKED -> DeviceScenarios.permissionRevoked(factory)
            SampleScenario.NO_WEIGHT -> CalendarScenarios.noWeight(factory)
            SampleScenario.TARGET_DISTANCE_REACHED -> CalendarScenarios.targetDistanceReached(factory)
            SampleScenario.TARGET_DISTANCE_INCOMPLETE -> CalendarScenarios.targetDistanceIncomplete(factory)
            SampleScenario.WEEK_BOUNDARY -> CalendarScenarios.weekBoundary(factory)
            SampleScenario.TIMEZONE_CHANGED -> CalendarScenarios.timezoneChanged(factory)
            SampleScenario.LADDER_REPLACED -> CalendarScenarios.ladderReplaced(factory)
            SampleScenario.JOURNEY_SWITCHED -> CalendarScenarios.journeySwitched(factory)
            SampleScenario.EXTEND_FIXED_TIME_REACHED -> StageRunScenarios.extendFixedTime(factory, reached = true)
            SampleScenario.EXTEND_FIXED_TIME_SHORT -> StageRunScenarios.extendFixedTime(factory, reached = false)
            SampleScenario.REDUCE_TARGET_TIME -> StageRunScenarios.reduceTargetTime(factory)
            SampleScenario.HOLD_DISTANCE -> StageRunScenarios.holdDistance(factory)
            SampleScenario.OFFLINE_PENDING -> SyncConsentScenarios.offlinePending(factory)
            SampleScenario.DUPLICATE_MUTATION -> SyncConsentScenarios.duplicateMutation(factory)
            SampleScenario.SAME_TIME_DIFFERENT_IDS -> SyncConsentScenarios.sameTimeDifferentIds(factory)
            SampleScenario.CONSENT_WITHDRAWN -> SyncConsentScenarios.consentWithdrawn(factory)
            SampleScenario.CONSENT_VERSION_CHANGED -> SyncConsentScenarios.consentVersionChanged(factory)
            SampleScenario.RECONSENTED -> SyncConsentScenarios.reconsented(factory)
            SampleScenario.STAGE_WEEK_3X_FRESH -> StageSampleScenarios.week3xFresh(factory)
            SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS -> StageSampleScenarios.secondRunChallengePass(factory)
            SampleScenario.STAGE_REDUCE_PENDING -> StageSampleScenarios.reducePending(factory)
            SampleScenario.STAGE_EXTEND_COMPLETE_NOT_PASSED -> StageSampleScenarios.extendCompleteNotPassed(factory)
            SampleScenario.STAGE_RESULT_LEVEL_HIGHER -> StageSampleScenarios.resultLevelHigher(factory)
            SampleScenario.STAGE_LATE_OLD_JOURNEY_PASS -> StageSampleScenarios.lateOldJourneyPass(factory)
            SampleScenario.STAGE_JOURNEY_COMPLETE -> StageSampleScenarios.journeyComplete(factory)
            SampleScenario.STAGE_FIRST_JOURNEY_EXTEND -> StageSampleScenarios.firstJourneyExtend(factory)
            SampleScenario.STAGE_FIRST_JOURNEY_REDUCE -> StageSampleScenarios.firstJourneyReduce(factory)
            SampleScenario.STAGE_FIRST_JOURNEY_HOLD -> StageSampleScenarios.firstJourneyHold(factory)
            SampleScenario.STAGE_FIRST_JOURNEY_INTERMEDIATE -> StageSampleScenarios.firstJourneyIntermediate(factory)
            SampleScenario.STAGE_NEXT_JOURNEY -> StageSampleScenarios.nextJourney(factory)
            SampleScenario.STAGE_NEXT_GOAL_LONG_BREAK -> StageSampleScenarios.nextGoalLongBreak(factory)
            SampleScenario.STAGE_LOWER_SELECTION -> StageSampleScenarios.lowerSelection(factory)
            SampleScenario.STAGE_GOAL_CHANGE_IMMEDIATE -> StageSampleScenarios.goalChangeImmediate(factory)
            SampleScenario.STAGE_STREAK_BROKEN_3_3_2 -> StageSampleScenarios.streakBroken332(factory)
            SampleScenario.STAGE_STREAK_4_WEEKS_THIS_WEEK_2 -> StageSampleScenarios.streakFourWeeksThisWeekTwo(factory)
            SampleScenario.STAGE_STREAK_5TH_WEEK_DONE -> StageSampleScenarios.streakFifthWeekDone(factory)
            SampleScenario.STAGE_STREAK_GAP_3_WEEKS -> StageSampleScenarios.streakGapThreeWeeks(factory)
            SampleScenario.STAGE_STREAK_LADDER_REPLACED -> StageSampleScenarios.lateOldJourneyPass(factory, streakWeeks = 2)
        }
    }

    // 첫 유효 측정. 기록 줄이기 축이고 측정 거리가 목표보다 짧아 예상 기록이 남는다.
    private fun firstValid(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(axis = Axis.RECORD, currentStage = 1)
        return f.bundle(setup.profile, setup.consents, listOf(setup.assessment.run), listOf(setup.assessment.measurement)).copy(
            stageState = setup.state,
            ladderReservations = listOf(setup.reservation),
        )
    }

    // 앱 종료로 끊긴 무효 측정. stage·예약을 만들지 않는다.
    private fun invalidAssessment(f: SampleFactory): SampleBundle {
        val consents = f.signupConsents(f.at(f.lastMonday.minusDays(8), 21))
        val assessment =
            f.assessment(
                type = MeasurementType.FIRST,
                axis = Axis.DURATION,
                startedAt = f.at(f.lastMonday.minusDays(7), 7),
                valid = false,
                distanceMeters = 450.0,
                consent = ConsentSnapshot(consents[0].id, consents[1].id),
                endReason = MeasurementEndReason.APP_EXIT,
                invalidReason = "APP_EXIT",
            )
        return f.bundle(f.profile(Axis.DURATION), consents, listOf(assessment.run), listOf(assessment.measurement))
    }
}

/** 공통 bundle 조립. 종료된 run의 보충 묶음 표시는 여기서 맞춘다. */
internal fun SampleFactory.bundle(
    profile: UserProfile,
    consents: List<ConsentRecord>,
    runs: List<RunRecord>,
    measurements: List<MeasurementResult>,
    stageState: StageState? = null,
    reservations: List<LadderReservation> = emptyList(),
    replacements: List<LadderReplacementHistory> = emptyList(),
    goalChanges: List<GoalChangeReservation> = emptyList(),
    consentVersions: Map<ConsentKind, String> = ConsentKind.entries.associateWith { SampleVersions.CONSENT_V1 },
    journeys: List<Journey> = emptyList(),
): SampleBundle =
    SampleBundle(
        scenario = scenario,
        seed = seed,
        owner = owner,
        generatedAt = now,
        deviceZone = zone,
        profile = profile,
        stageState = stageState,
        measurements = measurements,
        ladderReservations = reservations,
        ladderReplacements = replacements,
        goalChangeReservations = goalChanges,
        runs = runs.map { it.withSupplementGroups() }.sortedBy { it.startedAt },
        consents = consents,
        consentVersions = consentVersions,
        journeys = journeys,
    )

/** 첫 측정 바탕 + 스테이지 달리기들로 bundle을 만든다. */
internal fun SampleFactory.stageBundle(
    setup: StageSetup,
    stageRuns: List<RunRecord>,
    state: StageState = setup.state,
    consents: List<ConsentRecord> = setup.consents,
    extraRuns: List<RunRecord> = emptyList(),
    extraMeasurements: List<MeasurementResult> = emptyList(),
    reservations: List<LadderReservation> = listOf(setup.reservation),
    replacements: List<LadderReplacementHistory> = emptyList(),
    goalChanges: List<GoalChangeReservation> = emptyList(),
    profile: UserProfile = setup.profile,
    consentVersions: Map<ConsentKind, String> = ConsentKind.entries.associateWith { SampleVersions.CONSENT_V1 },
    journeys: List<Journey> = listOfNotNull(setup.journey),
): SampleBundle =
    bundle(
        profile = profile,
        consents = consents,
        runs = listOf(setup.assessment.run) + extraRuns + stageRuns,
        measurements = listOf(setup.assessment.measurement) + extraMeasurements,
        stageState =
            state.copy(
                weeklyCompletedRuns =
                    stageRuns.count {
                        it.judgement.stageRunRecognized == true &&
                            it.start.belongingWeek == state.belongingWeek
                    },
            ),
        reservations = reservations,
        replacements = replacements,
        goalChanges = goalChanges,
        consentVersions = consentVersions,
        journeys = journeys,
    )
