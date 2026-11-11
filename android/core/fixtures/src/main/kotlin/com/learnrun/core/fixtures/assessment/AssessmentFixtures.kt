package com.learnrun.core.fixtures.assessment

import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.LadderRecommendation
import com.learnrun.core.domain.assessment.model.MeasurementComputation
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.stage.JourneyGoalRange
import com.learnrun.core.domain.stage.JourneyGoalUnit
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import java.time.Instant
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * 003 측정 golden 표본. 같은 seed·clock·owner면 같은 run을 만든다(FR-010, SC-002).
 * 006 추적 없이 경로 점·멈춤·앱 종료 공백·정확도를 지정한 측정 run을 만든다.
 * 수치는 표본 값이고 006·009 계산 규칙이 아니다.
 */
object AssessmentFixtures {
    // 위치 표본 간격. 이동 구간 안에서 이 간격으로 점을 남긴다.
    const val POINT_INTERVAL_MS = 5_000L

    // quickstart US1 표본(T018). 페이스 400초/km는 초당 2.5m라 거리가 딱 떨어진다.

    /** 1-6: 12분 지점 "더 이상 못 뛰겠어요". 이동 10분 기준을 넘긴 유효 측정이다. */
    val USER_12MIN =
        GoldenSample(
            name = "USER_12MIN",
            spec = AssessmentRunSpec(legs = listOf(Leg.Move(12 * MIN, PACE_400))),
            expected = valid(sustainedMs = 12 * MIN, distanceMeters = 1_800.0, pace = 400.0, endReason = MeasurementEndReason.USER),
        )

    /** 1-7: 거리 축 5km 목표 도달. */
    val GOAL_5KM =
        GoldenSample(
            name = "GOAL_5KM",
            spec =
                AssessmentRunSpec(
                    legs = listOf(Leg.Move(30 * MIN, 360.0)),
                    axis = Axis.DISTANCE,
                    goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0),
                    endReason = TrackingEndReason.GOAL,
                ),
            expected = valid(sustainedMs = 30 * MIN, distanceMeters = 5_000.0, pace = 360.0, endReason = MeasurementEndReason.GOAL),
        )

    /** 1-7: 목표 없이 90분 안전 상한. */
    val SAFETY_90MIN =
        GoldenSample(
            name = "SAFETY_90MIN",
            spec = AssessmentRunSpec(legs = listOf(Leg.Move(90 * MIN, 480.0)), endReason = TrackingEndReason.SAFETY_LIMIT),
            expected =
                valid(
                    sustainedMs = 90 * MIN,
                    distanceMeters = 11_250.0,
                    pace = 480.0,
                    endReason = MeasurementEndReason.SAFETY_LIMIT,
                ),
        )

    /** 1-8: 12분 지점부터 25초 정지(STOPPED_EXCLUDED). */
    val STOP_12MIN =
        GoldenSample(
            name = "STOP_12MIN",
            spec =
                AssessmentRunSpec(
                    legs = listOf(Leg.Move(12 * MIN, PACE_400), Leg.Stop(25 * SEC)),
                    endReason = TrackingEndReason.STOP,
                ),
            expected = valid(sustainedMs = 12 * MIN, distanceMeters = 1_800.0, pace = 400.0, endReason = MeasurementEndReason.STOP),
        )

    /** 1-9: 5분 지점 10초 정지 후 재개, 경과 15분에 USER 종료. 버틴 시간은 15분-10초. */
    val SHORT_STOP_10S =
        GoldenSample(
            name = "SHORT_STOP_10S",
            spec =
                AssessmentRunSpec(
                    legs = listOf(Leg.Move(5 * MIN, PACE_400), Leg.Stop(10 * SEC), Leg.Move(9 * MIN + 50 * SEC, PACE_400)),
                ),
            expected =
                valid(
                    sustainedMs = 15 * MIN - 10 * SEC,
                    distanceMeters = 2_225.0,
                    pace = 400.0,
                    endReason = MeasurementEndReason.USER,
                ),
        )

    /** 1-10: 앱 종료 공백 15초 뒤 이어서 측정. 공백은 버틴 시간에 넣지 않는다. */
    val APP_GAP_15S =
        GoldenSample(
            name = "APP_GAP_15S",
            spec =
                AssessmentRunSpec(
                    legs = listOf(Leg.Move(10 * MIN, PACE_400), Leg.AppGap(15 * SEC), Leg.Move(5 * MIN, PACE_400)),
                ),
            expected = valid(sustainedMs = 15 * MIN, distanceMeters = 2_250.0, pace = 400.0, endReason = MeasurementEndReason.USER),
        )

    /** 1-10: 앱 종료 공백 40초. 공백 시작(마지막 저장) 시점에 APP_EXIT로 끝나고 유효 기준으로 판정한다. 뒤에 붙은 이동은 넣지 않는다. */
    val APP_GAP_40S =
        GoldenSample(
            name = "APP_GAP_40S",
            spec =
                AssessmentRunSpec(
                    legs = listOf(Leg.Move(10 * MIN, PACE_400), Leg.AppGap(40 * SEC), Leg.Move(2 * MIN, PACE_400)),
                    endReason = TrackingEndReason.APP_EXIT,
                ),
            expected = valid(sustainedMs = 10 * MIN, distanceMeters = 1_500.0, pace = 400.0, endReason = MeasurementEndReason.APP_EXIT),
        )

    /** 1-1: 처음 달려요도 다른 경험과 같이 편한 속도로 쉬지 않고 달린다(2026-11-09). 10분에 1.1km, 앞 5분은 조금 천천히. */
    val NEW_COMFORTABLE_10MIN =
        GoldenSample(
            name = "NEW_COMFORTABLE_10MIN",
            experience = Experience.NEW,
            spec = AssessmentRunSpec(legs = listOf(Leg.Move(5 * MIN, 600.0), Leg.Move(5 * MIN, 500.0))),
            expected = valid(sustainedMs = 10 * MIN, distanceMeters = 1_100.0, pace = 545.0, endReason = MeasurementEndReason.USER),
        )

    /** 1-4: 거리 1km 목표를 이동 10분 전에 넘겨도 이동 10분까지 재고 GOAL로 끝난다(FR-002). */
    val GOAL_1KM_AT_10MIN =
        GoldenSample(
            name = "GOAL_1KM_AT_10MIN",
            experience = Experience.NEW,
            spec =
                AssessmentRunSpec(
                    legs = listOf(Leg.Move(10 * MIN, 375.0)),
                    axis = Axis.DISTANCE,
                    goal = Goal(Axis.DISTANCE, distanceMeters = 1_000.0),
                    endReason = TrackingEndReason.GOAL,
                ),
            expected = valid(sustainedMs = 10 * MIN, distanceMeters = 1_600.0, pace = 375.0, endReason = MeasurementEndReason.GOAL),
        )

    /**
     * 1-11: 2026-11-09 전 처음 달려요 측정(달리기 1분·걷기 1분) 표본. 걷기 구간 11분 30초 지점에 25초 정지.
     * 걷기는 멈춤이 아니다. 편한 페이스는 다른 측정과 같이 이동 시간 ÷ 거리다(T141).
     */
    val WALK_RUN_STOP_IN_WALK =
        GoldenSample(
            name = "WALK_RUN_STOP_IN_WALK",
            experience = Experience.NEW,
            spec =
                AssessmentRunSpec(
                    legs =
                        List(5) { listOf(Leg.Move(MIN, PACE_400), Leg.Move(MIN, PACE_WALK)) }.flatten() +
                            listOf(
                                Leg.Move(MIN, PACE_400),
                                Leg.Move(30 * SEC, PACE_WALK),
                                Leg.Stop(25 * SEC),
                            ),
                    configuration = AssessmentConfiguration.WALK_RUN,
                    safetyLimitMs = 30 * MIN,
                    endReason = TrackingEndReason.STOP,
                ),
            expected =
                valid(
                    sustainedMs = 11 * MIN + 30 * SEC,
                    distanceMeters = 1_266.7,
                    pace = 545.0,
                    endReason = MeasurementEndReason.STOP,
                ),
        )

    /**
     * 1-11: 2026-11-09 전 처음 달려요 측정 표본. 달리기 구간마다 5초씩 멈춰도 20초 미만 멈춤이라 이어서 잰다.
     * 편한 페이스는 이동 시간 ÷ 거리다(T141).
     */
    val WALK_RUN_RUN_INTERRUPTED =
        GoldenSample(
            name = "WALK_RUN_RUN_INTERRUPTED",
            experience = Experience.NEW,
            spec =
                AssessmentRunSpec(
                    legs =
                        listOf(20, 25, 30, 40, 35, 15).flatMap { first ->
                            listOf(
                                Leg.Move(first * SEC, PACE_400),
                                Leg.Stop(5 * SEC),
                                Leg.Move((55 - first) * SEC, PACE_400),
                                Leg.Move(MIN, PACE_WALK),
                            )
                        },
                    configuration = AssessmentConfiguration.WALK_RUN,
                    safetyLimitMs = 30 * MIN,
                ),
            expected =
                valid(
                    sustainedMs = 11 * MIN + 30 * SEC,
                    distanceMeters = 1_225.0,
                    pace = 563.0,
                    endReason = MeasurementEndReason.USER,
                ),
        )

    /** 2-5: 기록 줄이기 5km 목표에 3km를 18분에 측정. VDOT 환산 5km 예상 기록 30분 48초를 남긴다(research R7). */
    val RECORD_3KM =
        GoldenSample(
            name = "RECORD_3KM",
            spec =
                AssessmentRunSpec(
                    legs = listOf(Leg.Move(18 * MIN, 360.0)),
                    axis = Axis.RECORD,
                    goal = Goal(Axis.RECORD, distanceMeters = 5_000.0),
                    targetDistanceMeters = 5_000.0,
                ),
            expected =
                valid(
                    sustainedMs = 18 * MIN,
                    distanceMeters = 3_000.0,
                    pace = 360.0,
                    endReason = MeasurementEndReason.USER,
                    estimatedTargetTimeMs = 30 * MIN + 48 * SEC,
                ),
        )

    /** 1-13: 기록 줄이기 10km 목표에 4km를 26분에 측정. VDOT 환산 10km 예상 기록은 68분 23초다(research R7). */
    val RECORD_4KM_FOR_10KM =
        GoldenSample(
            name = "RECORD_4KM_FOR_10KM",
            spec =
                AssessmentRunSpec(
                    legs = listOf(Leg.Move(26 * MIN, 390.0)),
                    axis = Axis.RECORD,
                    goal = Goal(Axis.RECORD, distanceMeters = 10_000.0),
                    targetDistanceMeters = 10_000.0,
                ),
            expected =
                valid(
                    sustainedMs = 26 * MIN,
                    distanceMeters = 4_000.0,
                    pace = 390.0,
                    endReason = MeasurementEndReason.USER,
                    estimatedTargetTimeMs = 68 * MIN + 23 * SEC,
                ),
        )

    /** 2-5: 목표 거리 5km에 닿은 기록 줄이기 측정. 예상 기록은 남기지 않는다(009가 실측 기록을 보충). */
    val RECORD_5KM_REACHED =
        GoldenSample(
            name = "RECORD_5KM_REACHED",
            spec = RECORD_3KM.spec.copy(legs = listOf(Leg.Move(30 * MIN, 360.0)), endReason = TrackingEndReason.GOAL),
            expected = valid(sustainedMs = 30 * MIN, distanceMeters = 5_000.0, pace = 360.0, endReason = MeasurementEndReason.GOAL),
        )

    // quickstart US2 첫 여정 표본(T091). 기대값은 004 DefaultJourneyRules(stage-2.0.0)로 계산한 값이다.
    // 003 단위 테스트는 FakeJourneyRules로 옮기기만 확인하고, 이 수치는 T120이 실제 규칙으로 다시 확인한다.

    /** 2-2: 시간 고정 30분, 3km를 20분에 달림 → 늘리기 1단계 "30분 동안 3.97km". */
    val JOURNEY_EXTEND_30MIN =
        RecommendSample(
            name = "JOURNEY_EXTEND_30MIN",
            axis = Axis.DURATION,
            goal = Goal(Axis.DURATION, durationMs = 30 * MIN),
            sustainedMs = 20 * MIN,
            distanceMeters = 3_000.0,
            paceSecPerKm = 400.0,
            perceivedExertion = 3,
            expected = EXPECTED_EXTEND_30MIN,
        )

    /** 2-3: 거리 고정 10km, 4km를 26분에 달림 → 줄이기 1단계 "10km 75:59". */
    val JOURNEY_REDUCE_10KM =
        RecommendSample(
            name = "JOURNEY_REDUCE_10KM",
            axis = Axis.DISTANCE,
            goal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0),
            sustainedMs = 26 * MIN,
            distanceMeters = 4_000.0,
            paceSecPerKm = 390.0,
            perceivedExertion = 5,
            expected = EXPECTED_REDUCE_10KM,
        )

    /** 2-4: 시간 고정 30분, 1.1km를 10분에 달림. 1단계 페이스가 1km당 8분 30초보다 느려 버티기(10분 × 0.9)로 시작한다. */
    val JOURNEY_HOLD_SLOW =
        RecommendSample(
            name = "JOURNEY_HOLD_SLOW",
            axis = Axis.DURATION,
            goal = Goal(Axis.DURATION, durationMs = 30 * MIN),
            sustainedMs = 10 * MIN,
            distanceMeters = 1_100.0,
            paceSecPerKm = 545.0,
            perceivedExertion = 2,
            expected = EXPECTED_HOLD_SLOW,
        )

    /**
     * 2-4: 2026-11-09 전 처음 달려요(WALK_RUN) 측정도 구성과 관계없이 같은 규칙이다. [JOURNEY_HOLD_SLOW]와 같은 측정값이면
     * 같은 버티기 "쉬지 않고 9분"이다(T091).
     */
    val JOURNEY_HOLD_LEGACY_WALK_RUN =
        RecommendSample(
            name = "JOURNEY_HOLD_LEGACY_WALK_RUN",
            axis = Axis.DURATION,
            goal = Goal(Axis.DURATION, durationMs = 30 * MIN),
            sustainedMs = 10 * MIN,
            distanceMeters = 1_100.0,
            paceSecPerKm = 545.0,
            perceivedExertion = 4,
            configuration = AssessmentConfiguration.WALK_RUN,
            expected = EXPECTED_HOLD_SLOW,
        )

    /** 2-5: 쉬지 않고 3분(300m)을 달린 느린 측정. 버티기 1단계 2분 42초에서 30단계로 30분에 닿지 못해 중간 목표를 고른다(FR-024). */
    val JOURNEY_HOLD_INTERMEDIATE =
        RecommendSample(
            name = "JOURNEY_HOLD_INTERMEDIATE",
            axis = Axis.DURATION,
            goal = Goal(Axis.DURATION, durationMs = 30 * MIN),
            sustainedMs = 3 * MIN,
            distanceMeters = 300.0,
            paceSecPerKm = 600.0,
            perceivedExertion = 4,
            expected = EXPECTED_HOLD_INTERMEDIATE,
        )

    /** 2-6: 체중 줄이기 프로필은 목표 없는 시간 고정 30분으로 첫 여정을 만든다. */
    val JOURNEY_WEIGHT =
        RecommendSample(
            name = "JOURNEY_WEIGHT",
            axis = Axis.WEIGHT,
            goal = Goal(Axis.WEIGHT, targetWeightKg = 63.0, periodWeeks = 8),
            sustainedMs = 20 * MIN,
            distanceMeters = 3_000.0,
            paceSecPerKm = 400.0,
            perceivedExertion = 3,
            expected = EXPECTED_EXTEND_30MIN,
        )

    /** quickstart US2 첫 여정 표본 전체. 체감 강도는 1~5를 섞어 두었고 결과에 쓰이지 않는다(US2 AS7). */
    val US2: List<RecommendSample> by lazy {
        listOf(
            JOURNEY_EXTEND_30MIN,
            JOURNEY_REDUCE_10KM,
            JOURNEY_HOLD_SLOW,
            JOURNEY_HOLD_LEGACY_WALK_RUN,
            JOURNEY_HOLD_INTERMEDIATE,
            JOURNEY_WEIGHT,
        )
    }

    /** 추천 표본의 유효 측정 결과. id·시각은 표본 값이다. */
    fun measurement(
        sample: RecommendSample,
        owner: UserId,
        id: Id,
        runId: Id,
        measuredAt: Instant,
        type: MeasurementType = MeasurementType.FIRST,
    ): MeasurementResult =
        MeasurementResult(
            id = id,
            userId = owner,
            runId = runId,
            type = type,
            configuration = sample.configuration,
            sustainedMs = sample.sustainedMs,
            distanceMeters = sample.distanceMeters,
            comfortablePaceSecPerKm = sample.paceSecPerKm,
            endReason = MeasurementEndReason.USER,
            perceivedExertion = sample.perceivedExertion,
            valid = true,
            invalidReason = null,
            measuredAt = measuredAt,
            axis = sample.axis,
            goal = sample.goal,
            estimatedTargetTimeMs = sample.estimatedTargetTimeMs,
        )

    // quickstart US3 무효 표본(T045).

    /** 3-1: 이동 9분 50초. 10분 기준 바로 아래 경계다. */
    val INVALID_SHORT_TIME =
        GoldenSample(
            name = "INVALID_SHORT_TIME",
            spec = AssessmentRunSpec(legs = listOf(Leg.Move(9 * MIN + 50 * SEC, PACE_400))),
            expected =
                invalid(
                    sustainedMs = 9 * MIN + 50 * SEC,
                    distanceMeters = 1_475.0,
                    pace = 400.0,
                    endReason = MeasurementEndReason.USER,
                    reason = InvalidReason.SHORT_MOVING_TIME,
                ),
        )

    /** 3-1: 10분 동안 280m. 이동 시간은 채웠고 거리만 모자란다. */
    val INVALID_SHORT_DISTANCE =
        GoldenSample(
            name = "INVALID_SHORT_DISTANCE",
            spec = AssessmentRunSpec(legs = listOf(Leg.Move(10 * MIN, 600_000.0 / 280))),
            expected =
                invalid(
                    sustainedMs = 10 * MIN,
                    distanceMeters = 280.0,
                    pace = 2_143.0,
                    endReason = MeasurementEndReason.USER,
                    reason = InvalidReason.SHORT_DISTANCE,
                ),
        )

    /** 3-2: 정확도 30m 점이 이동 시간의 60%. */
    val INVALID_POOR_GPS =
        GoldenSample(
            name = "INVALID_POOR_GPS",
            spec =
                AssessmentRunSpec(
                    legs = listOf(Leg.Move(4 * MIN, PACE_400), Leg.Move(6 * MIN, PACE_400, accuracyMeters = 30.0)),
                ),
            expected =
                invalid(
                    sustainedMs = 10 * MIN,
                    distanceMeters = 1_500.0,
                    pace = 400.0,
                    endReason = MeasurementEndReason.USER,
                    reason = InvalidReason.POOR_GPS,
                ),
        )

    /** 3-3: 측정 중 위치 권한 회수. 기록은 남기고 무효다. */
    val INVALID_PERMISSION_REVOKED =
        GoldenSample(
            name = "INVALID_PERMISSION_REVOKED",
            spec =
                AssessmentRunSpec(
                    legs = listOf(Leg.Move(5 * MIN, PACE_400)),
                    endReason = TrackingEndReason.PERMISSION_REVOKED,
                ),
            expected =
                invalid(
                    sustainedMs = 5 * MIN,
                    distanceMeters = 750.0,
                    pace = 400.0,
                    endReason = MeasurementEndReason.PERMISSION_REVOKED,
                    reason = InvalidReason.PERMISSION_REVOKED,
                ),
        )

    /** 3-4: 아주 느리게 10분 270m를 가다 25초 멈춤. STOP + SHORT_DISTANCE. 세 번 이어지면 안내를 강조한다. */
    val INVALID_STOP_SHORT_DISTANCE =
        GoldenSample(
            name = "INVALID_STOP_SHORT_DISTANCE",
            spec =
                AssessmentRunSpec(
                    legs = listOf(Leg.Move(10 * MIN, 600_000.0 / 270), Leg.Stop(25 * SEC)),
                    endReason = TrackingEndReason.STOP,
                ),
            expected =
                invalid(
                    sustainedMs = 10 * MIN,
                    distanceMeters = 270.0,
                    pace = 2_222.0,
                    endReason = MeasurementEndReason.STOP,
                    reason = InvalidReason.SHORT_DISTANCE,
                ),
        )

    /** quickstart US3 무효 표본 전체. */
    val US3_INVALID: List<GoldenSample> by lazy {
        listOf(
            INVALID_SHORT_TIME,
            INVALID_SHORT_DISTANCE,
            INVALID_POOR_GPS,
            INVALID_PERMISSION_REVOKED,
            INVALID_STOP_SHORT_DISTANCE,
        )
    }

    // quickstart US3 재측정 표본(T104). 수준·새 여정은 004 ReassessmentLevelRule이 정하고, 여기서는 측정값만 고정한다.
    // 첫 측정 USER_12MIN(12분 1.8km)으로 만든 늘리기 30분 여정 기준이다.

    /** 3-4: 30분에 5km. 지금 여정 1단계 목표 거리보다 길어 수준 안내만 한다. */
    val REASSESS_ABOVE_FIRST =
        GoldenSample(
            name = "REASSESS_ABOVE_FIRST",
            spec = AssessmentRunSpec(legs = listOf(Leg.Move(30 * MIN, 360.0))),
            expected = valid(sustainedMs = 30 * MIN, distanceMeters = 5_000.0, pace = 360.0, endReason = MeasurementEndReason.USER),
        )

    /** 3-5: 10분에 1km(1km당 10분). 지금 여정 1단계보다 낮아 측정 기준 버티기 새 여정을 제안한다. */
    val REASSESS_BELOW_FIRST =
        GoldenSample(
            name = "REASSESS_BELOW_FIRST",
            spec = AssessmentRunSpec(legs = listOf(Leg.Move(10 * MIN, 600.0))),
            expected = valid(sustainedMs = 10 * MIN, distanceMeters = 1_000.0, pace = 600.0, endReason = MeasurementEndReason.USER),
        )

    /** 3-4: 버티기 여정(쉬지 않고 9분) 중 재측정. 쉬지 않고 15분 1.5km를 달려 버티기 단계 목표를 시간으로 견준다. */
    val REASSESS_IN_HOLD =
        GoldenSample(
            name = "REASSESS_IN_HOLD",
            spec = AssessmentRunSpec(legs = listOf(Leg.Move(15 * MIN, 600.0))),
            expected = valid(sustainedMs = 15 * MIN, distanceMeters = 1_500.0, pace = 600.0, endReason = MeasurementEndReason.USER),
        )

    /** quickstart US3 재측정 표본 전체. */
    val US3_REASSESS: List<GoldenSample> by lazy { listOf(REASSESS_ABOVE_FIRST, REASSESS_BELOW_FIRST, REASSESS_IN_HOLD) }

    /** quickstart US1 표본 전체. */
    val US1: List<GoldenSample> by lazy {
        listOf(
            USER_12MIN,
            GOAL_5KM,
            SAFETY_90MIN,
            STOP_12MIN,
            SHORT_STOP_10S,
            APP_GAP_15S,
            APP_GAP_40S,
            WALK_RUN_STOP_IN_WALK,
            RECORD_3KM,
            RECORD_4KM_FOR_10KM,
            RECORD_5KM_REACHED,
            WALK_RUN_RUN_INTERRUPTED,
            NEW_COMFORTABLE_10MIN,
            GOAL_1KM_AT_10MIN,
        )
    }

    /** [spec]대로 종료된 측정 run 하나. 시작 시각은 [clock] 기준 7일 전 07:00(현지)이다. */
    fun run(
        spec: AssessmentRunSpec,
        seed: Long,
        clock: Clock,
        owner: UserId,
    ): RunRecord {
        val ids = SeededIdGenerator(seed)
        val random = Random(seed)
        val runId = ids.newId()
        val zone = clock.zoneId()
        val startedAt =
            RunCalendar
                .localDateOf(clock.now(), zone)
                .minusDays(7)
                .atTime(7, 0)
                .atZone(zone)
                .toInstant()
        val timeline = Timeline.build(spec, startedAt, random)
        val placement = RunCalendar.placementOf(startedAt, zone)
        val start =
            RunStartSnapshot(
                runId = runId,
                axis = spec.axis,
                targetDistanceMeters = spec.targetDistanceMeters,
                ladderId = null,
                currentStageNumber = null,
                selectedStageNumber = null,
                challengeStageNumber = null,
                challengeGoal = null,
                targetPace = null,
                zoneId = zone,
                localDate = placement.localDate,
                belongingWeek = placement.belongingWeek,
                weightKg = RunStartSnapshot.DEFAULT_WEIGHT_KG,
                weightSource = WeightSource.DEFAULT,
                aiConsentId = null,
                trainingConsentId = null,
            )
        return RunRecord(
            id = runId,
            userId = owner,
            kind = RunKind.ASSESSMENT,
            goalSnapshot =
                GoalSnapshot(
                    kind = GoalSnapshotKind.ASSESSMENT,
                    goal = spec.goal,
                    ladderId = null,
                    stageNumber = null,
                    assessmentConfiguration = spec.configuration,
                    safetyLimitMs = spec.safetyLimitMs,
                ),
            mode = RunMode.PHONE,
            startedAt = startedAt,
            start = start,
            phonePosition = PhonePosition.POCKET,
            checkIn = null,
            tracking = timeline.tracking(spec.endReason),
            report = null,
            judgement = Judgement.initial(),
            syncState = SyncState.PENDING,
        )
    }
}

private const val SEC = 1_000L
private const val MIN = 60_000L
private const val PACE_400 = 400.0

// 걷기 4km/h
private const val PACE_WALK = 900.0

private fun valid(
    sustainedMs: Long,
    distanceMeters: Double,
    pace: Double,
    endReason: MeasurementEndReason,
    estimatedTargetTimeMs: Long? = null,
) = MeasurementComputation(
    sustainedMs = sustainedMs,
    distanceMeters = distanceMeters,
    comfortablePaceSecPerKm = pace,
    endReason = endReason,
    valid = true,
    invalidReason = null,
    estimatedTargetTimeMs = estimatedTargetTimeMs,
)

private fun invalid(
    sustainedMs: Long,
    distanceMeters: Double,
    pace: Double,
    endReason: MeasurementEndReason,
    reason: InvalidReason,
) = MeasurementComputation(
    sustainedMs = sustainedMs,
    distanceMeters = distanceMeters,
    comfortablePaceSecPerKm = pace,
    endReason = endReason,
    valid = false,
    invalidReason = reason,
    estimatedTargetTimeMs = null,
)

/** 표본 하나와 기대 측정값. [experience]는 측정 계획을 만들 때 쓰는 경험이다. */
data class GoldenSample(
    val name: String,
    val spec: AssessmentRunSpec,
    val expected: MeasurementComputation,
    val experience: Experience = Experience.CURRENT,
)

/** 추천 표본. 측정값·체감 강도와 기대 추천. */
data class RecommendSample(
    val name: String,
    val axis: Axis,
    val goal: Goal?,
    val sustainedMs: Long,
    val distanceMeters: Double,
    val paceSecPerKm: Double,
    val perceivedExertion: Int,
    val expected: LadderRecommendation,
    val targetDistanceMeters: Double? = null,
    val estimatedTargetTimeMs: Long? = null,
    val configuration: AssessmentConfiguration = AssessmentConfiguration.COMFORTABLE,
) {
    /** 표본 측정의 계산 결과. */
    val computation: MeasurementComputation
        get() =
            MeasurementComputation(
                sustainedMs = sustainedMs,
                distanceMeters = distanceMeters,
                comfortablePaceSecPerKm = paceSecPerKm,
                endReason = MeasurementEndReason.USER,
                valid = true,
                invalidReason = null,
                estimatedTargetTimeMs = estimatedTargetTimeMs,
            )

    /** 표본 프로필의 스테이지 목표. 체중 줄이기는 ProfileStageTarget대로 목표 없는 시간 고정이다. */
    val target: ProfileStageTarget
        get() = ProfileStageTarget.of(axis, goal, targetDistanceMeters)
}

/** 측정 run 표본 입력. [legs]를 순서대로 이어 붙인 것이 출발부터 종료까지의 시간 축이다. */
data class AssessmentRunSpec(
    val legs: List<Leg>,
    val axis: Axis = Axis.DURATION,
    val goal: Goal? = null,
    val targetDistanceMeters: Double? = null,
    val configuration: AssessmentConfiguration = AssessmentConfiguration.COMFORTABLE,
    val safetyLimitMs: Long = 90L * 60_000,
    val endReason: TrackingEndReason = TrackingEndReason.USER,
)

/** 시간 축의 한 조각. */
sealed interface Leg {
    val durationMs: Long

    /** 일정한 페이스로 이동. [accuracyMeters]는 이 구간 위치 점의 정확도다. [signalLost]면 점을 남기지 않고 SIGNAL_LOST 구간이 된다. */
    data class Move(
        override val durationMs: Long,
        val paceSecPerKm: Double,
        val accuracyMeters: Double = 5.0,
        val signalLost: Boolean = false,
    ) : Leg

    /** 멈춰 섬. 걷기는 [Move]로 둔다. */
    data class Stop(
        override val durationMs: Long,
    ) : Leg

    /** 앱이 꺼져 기록이 끊긴 공백(APP_GAP). 이동 시간·거리에 넣지 않는다. */
    data class AppGap(
        override val durationMs: Long,
    ) : Leg
}

/** [AssessmentRunSpec]을 시각·거리·점으로 펼친 결과. */
private class Timeline(
    private val spec: AssessmentRunSpec,
    private val startedAt: Instant,
    private val points: List<RoutePoint>,
    private val stops: List<Pair<Instant, Instant>>,
    private val gaps: List<Pair<Instant, Instant>>,
    private val signalLost: List<Pair<Instant, Instant>>,
    private val distanceMeters: Double,
) {
    private val elapsedMs = spec.legs.sumOf { it.durationMs }
    private val endedAt: Instant = startedAt.plusMillis(elapsedMs)

    fun tracking(endReason: TrackingEndReason): Tracking {
        val stopMs = spec.legs.filterIsInstance<Leg.Stop>().sumOf { it.durationMs }
        val gapMs = spec.legs.filterIsInstance<Leg.AppGap>().sumOf { it.durationMs }
        // 006 기준: 앱 공백은 이동 시간에서 빼고, 멈춤은 STOPPED_EXCLUDED 구간으로만 남긴다(시계는 멈추지 않는다).
        val movingMs = elapsedMs - gapMs
        val segmentRanges =
            buildList {
                stops.forEach { add(TrackSegmentKind.STOPPED_EXCLUDED to it) }
                gaps.forEach { add(TrackSegmentKind.APP_GAP to it) }
                signalLost.forEach { add(TrackSegmentKind.SIGNAL_LOST to it) }
            }.sortedWith(compareBy({ it.second.first }, { it.first.ordinal }))
        val segments =
            segmentRanges.mapIndexed { seq, (kind, range) ->
                TrackSegment(seq, kind, range.first, range.second, headingDegrees = null, headwindMps = null, announced = false)
            }
        return Tracking.empty().copy(
            endedAt = endedAt,
            elapsedMs = elapsedMs,
            movingMs = movingMs,
            distanceMeters = distanceMeters,
            averagePaceSecPerKm = if (distanceMeters > 0) Math.round(movingMs / distanceMeters * 10) / 10.0 else null,
            routePoints = points,
            pauses = emptyList(),
            trackingEndReason = endReason,
            segments = segments,
            trackingRuleVersion = "fixture-tracking-1",
        )
    }

    companion object {
        fun build(
            spec: AssessmentRunSpec,
            startedAt: Instant,
            random: Random,
        ): Timeline {
            val points = mutableListOf<RoutePoint>()
            val stops = mutableListOf<Pair<Instant, Instant>>()
            val gaps = mutableListOf<Pair<Instant, Instant>>()
            val lost = mutableListOf<Pair<Instant, Instant>>()
            // 경도는 seed마다 조금 다르게 두어 표본을 구분한다. 거리는 위도 방향 이동으로만 만든다.
            val lon = AssessmentFixturesGeo.round6(126.978 + random.nextInt(0, 1000) * 1e-6)
            var at = 0L
            var distance = 0.0

            fun point(
                atMs: Long,
                meters: Double,
                accuracy: Double,
            ) {
                val instant = startedAt.plusMillis(atMs)
                if (points.lastOrNull()?.at == instant) return
                points +=
                    RoutePoint(
                        seq = points.size,
                        at = instant,
                        latitude =
                            AssessmentFixturesGeo.round6(
                                AssessmentFixturesGeo.START_LAT + meters / AssessmentFixturesGeo.METERS_PER_DEGREE,
                            ),
                        longitude = lon,
                        altitudeMeters = 30.0,
                        accuracyMeters = accuracy,
                    )
            }

            spec.legs.forEach { leg ->
                val from = startedAt.plusMillis(at)
                val to = startedAt.plusMillis(at + leg.durationMs)
                when (leg) {
                    is Leg.Move -> {
                        val metersPerMs = 1.0 / leg.paceSecPerKm
                        if (leg.signalLost) {
                            lost += from to to
                        } else {
                            var t = 0L
                            while (t <= leg.durationMs) {
                                point(at + t, distance + t * metersPerMs, leg.accuracyMeters)
                                t += AssessmentFixtures.POINT_INTERVAL_MS
                            }
                            point(at + leg.durationMs, distance + leg.durationMs * metersPerMs, leg.accuracyMeters)
                        }
                        distance += leg.durationMs * metersPerMs
                    }

                    is Leg.Stop -> {
                        stops += from to to
                    }

                    is Leg.AppGap -> {
                        gaps += from to to
                    }
                }
                at += leg.durationMs
            }
            val roundedDistance = (distance * 10).roundToLong() / 10.0
            return Timeline(spec, startedAt, points, stops, gaps, lost, roundedDistance)
        }
    }
}

internal object AssessmentFixturesGeo {
    const val START_LAT = 37.5665
    const val METERS_PER_DEGREE = 111_320.0

    fun round6(value: Double): Double = Math.round(value * 1_000_000) / 1_000_000.0
}

// 004 DefaultJourneyRules(stage-2.0.0)로 계산한 첫 여정 기대값(T091). 표본 정의에서 참조한다.
private val EXPECTED_EXTEND_30MIN =
    LadderRecommendation(
        kind = JourneyKind.EXTEND,
        fixedValue = Goal(Axis.DURATION, durationMs = 30 * MIN),
        finalTarget = null,
        firstGoal = Goal(Axis.DURATION, durationMs = 30 * MIN, distanceMeters = 3_970.0),
        reason = "3km를 20분에 달렸으니 30분 동안 3.97km부터 시작해요",
        pace = PaceRange(438.4005037783375, 468.4005037783375),
        // 2026-11-09: 최종 목표가 비어도 닿을 수 있는 가장 먼 6.26km를 0.1km 내림한 6.2km 하나를 후보로 둔다(004 FR-010).
        intermediateOptions = listOf(Goal(Axis.DURATION, durationMs = 30 * MIN, distanceMeters = 6_200.0)),
        defaultIntermediate = Goal(Axis.DURATION, durationMs = 30 * MIN, distanceMeters = 6_200.0),
        goalInputRange =
            JourneyGoalRange(
                easiest = Goal(Axis.DURATION, durationMs = 30 * MIN, distanceMeters = 4_000.0),
                hardest = Goal(Axis.DURATION, durationMs = 30 * MIN, distanceMeters = 6_200.0),
                unit = JourneyGoalUnit.TENTH_KM,
            ),
    )

private val EXPECTED_REDUCE_10KM =
    LadderRecommendation(
        kind = JourneyKind.REDUCE,
        fixedValue = Goal(Axis.DISTANCE, distanceMeters = 10_000.0),
        finalTarget = null,
        firstGoal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 75 * MIN + 59 * SEC),
        reason = "4km를 26분에 달렸으니 10km 75분 59초부터 시작해요",
        pace = PaceRange(440.9, 470.9),
        // 2026-11-09: 닿을 수 있는 가장 빠른 47분 45초를 1분 올린 48분 하나를 후보로 둔다(004 FR-010).
        intermediateOptions = listOf(Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 48 * MIN)),
        defaultIntermediate = Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 48 * MIN),
        goalInputRange =
            JourneyGoalRange(
                easiest = Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 75 * MIN),
                hardest = Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 48 * MIN),
                unit = JourneyGoalUnit.MINUTE,
            ),
    )

private val EXPECTED_HOLD_SLOW =
    LadderRecommendation(
        kind = JourneyKind.HOLD,
        fixedValue = Goal(Axis.DURATION, durationMs = 30 * MIN),
        finalTarget = null,
        firstGoal = Goal(Axis.DURATION, durationMs = 9 * MIN),
        reason = "10분을 쉬지 않고 달렸으니 9분부터 늘려 가요",
        pace = PaceRange(530.4545454545455, 560.4545454545455),
    )

// 30단계로 30분에 못 닿아 중간 목표 5분·10분을 고를 수 있다. 기본은 가장 어려운 10분이다(FR-024).
private val EXPECTED_HOLD_INTERMEDIATE =
    LadderRecommendation(
        kind = JourneyKind.HOLD,
        fixedValue = Goal(Axis.DURATION, durationMs = 30 * MIN),
        finalTarget = null,
        firstGoal = Goal(Axis.DURATION, durationMs = 2 * MIN + 42 * SEC),
        reason = "3분을 쉬지 않고 달렸으니 2분 42초부터 늘려 가요",
        pace = PaceRange(585.0, 615.0),
        intermediateOptions = listOf(Goal(Axis.DURATION, durationMs = 5 * MIN), Goal(Axis.DURATION, durationMs = 10 * MIN)),
        defaultIntermediate = Goal(Axis.DURATION, durationMs = 10 * MIN),
        // 직접 입력은 2분 42초보다 긴 첫 정분 3분부터 닿을 수 있는 15분 18초를 내린 15분까지다(2026-11-09).
        goalInputRange =
            JourneyGoalRange(
                easiest = Goal(Axis.DURATION, durationMs = 3 * MIN),
                hardest = Goal(Axis.DURATION, durationMs = 15 * MIN),
                unit = JourneyGoalUnit.MINUTE,
            ),
    )
