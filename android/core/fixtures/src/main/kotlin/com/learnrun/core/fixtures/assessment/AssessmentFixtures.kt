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
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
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

    /**
     * 1-11: 처음 달려요(달리기 1분·걷기 1분)에서 걷기 구간 11분 30초 지점에 25초 정지.
     * 걷기는 멈춤이 아니고, 편한 페이스는 달리기 구간만 본다.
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
                    pace = 400.0,
                    endReason = MeasurementEndReason.STOP,
                    longestRunMs = MIN,
                    // 달리기 1분은 150m지만 경로 점 좌표를 소수 6자리로 남기고 전체를 기록 거리에 맞춰 0.1m 짧게 나온다.
                    longestRunMeters = 149.9,
                ),
        )

    /**
     * 1-11: 처음 달려요에서 달리기 구간마다 5초씩 멈춰 달리기가 두 조각으로 끊긴다. 가장 긴 연속 달리기는 4번째 달리기 구간
     * 앞 조각 40초(100m)다. 6번째 구간 뒤 조각도 40초지만 먼저 달린 조각을 쓴다(FR-013).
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
                    pace = 400.0,
                    endReason = MeasurementEndReason.USER,
                    longestRunMs = 40 * SEC,
                    longestRunMeters = 100.0,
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

    // quickstart US2 추천 표본(T031). 증가분·범위는 FakeLadderRules(004 초안 값)를 쓴다.

    /** 2-2: 시간 축, 20분을 쉬지 않고 달림, 체감 3, 편한 페이스 7:00/km. */
    val RECOMMEND_DURATION_20MIN_EX3 =
        RecommendSample(
            name = "RECOMMEND_DURATION_20MIN_EX3",
            axis = Axis.DURATION,
            goal = Goal(Axis.DURATION, durationMs = 30 * MIN),
            sustainedMs = 20 * MIN,
            distanceMeters = 2_857.1,
            paceSecPerKm = 420.0,
            perceivedExertion = 3,
            expected =
                LadderRecommendation(
                    firstGoal = Goal(Axis.DURATION, durationMs = 16 * MIN),
                    reason = "20분을 쉬지 않고 달렸으니 16분부터 시작해요",
                    pace = PaceRange(405.0, 435.0),
                    easedByExertion = false,
                    easierGoal = Goal(Axis.DURATION, durationMs = 14 * MIN),
                ),
        )

    /** 2-3: 2-2와 같고 체감 4라 한 칸 쉽게 잡는다. */
    val RECOMMEND_DURATION_20MIN_EX4 =
        RECOMMEND_DURATION_20MIN_EX3.copy(
            name = "RECOMMEND_DURATION_20MIN_EX4",
            perceivedExertion = 4,
            expected =
                LadderRecommendation(
                    firstGoal = Goal(Axis.DURATION, durationMs = 14 * MIN),
                    reason = "20분을 쉬지 않고 달렸으니 14분부터 시작해요. 힘들었다고 해서 한 칸 쉽게 잡았어요",
                    pace = PaceRange(405.0, 435.0),
                    easedByExertion = true,
                    easierGoal = Goal(Axis.DURATION, durationMs = 12 * MIN),
                ),
        )

    /**
     * 2-4: 거리 축 300m, 체감 5. 240m에서 300m를 줄이면 최저 100m로 맞춘다.
     * 추천 입력으로만 쓰는 표본이라 무효 판정(이동 10분)을 거치지 않는다. T091에서 VDOT 표본으로 바꾼다.
     */
    val RECOMMEND_DISTANCE_300M_EX5 =
        RecommendSample(
            name = "RECOMMEND_DISTANCE_300M_EX5",
            axis = Axis.DISTANCE,
            goal = Goal(Axis.DISTANCE, distanceMeters = 3_000.0),
            sustainedMs = 3 * MIN,
            distanceMeters = 300.0,
            paceSecPerKm = 600.0,
            perceivedExertion = 5,
            expected =
                LadderRecommendation(
                    firstGoal = Goal(Axis.DISTANCE, distanceMeters = 100.0),
                    reason = "300m를 쉬지 않고 달렸으니 100m부터 시작해요. 힘들었다고 해서 한 칸 쉽게 잡았어요",
                    pace = PaceRange(585.0, 615.0),
                    easedByExertion = true,
                    easierGoal = Goal(Axis.DISTANCE, distanceMeters = 100.0),
                ),
        )

    /** 2-5: 기록 줄이기 5km, 3km를 6:00/km로 측정, 체감 2. 예상 30:00 × 1.05 = 31:30. */
    val RECOMMEND_RECORD_3KM_EX2 =
        RecommendSample(
            name = "RECOMMEND_RECORD_3KM_EX2",
            axis = Axis.RECORD,
            goal = Goal(Axis.RECORD, distanceMeters = 5_000.0),
            targetDistanceMeters = 5_000.0,
            sustainedMs = 18 * MIN,
            distanceMeters = 3_000.0,
            paceSecPerKm = 360.0,
            perceivedExertion = 2,
            estimatedTargetTimeMs = 30 * MIN,
            expected =
                LadderRecommendation(
                    firstGoal = Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 31 * MIN + 30 * SEC),
                    reason = "편한 페이스로 5km를 달리면 30분쯤 걸려서 31분 30초부터 시작해요",
                    pace = PaceRange(345.0, 375.0),
                    easedByExertion = false,
                    easierGoal = Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 32 * MIN + 30 * SEC),
                ),
        )

    /** quickstart US2 추천 표본 전체. */
    val US2: List<RecommendSample> by lazy {
        listOf(
            RECOMMEND_DURATION_20MIN_EX3,
            RECOMMEND_DURATION_20MIN_EX4,
            RECOMMEND_DISTANCE_300M_EX5,
            RECOMMEND_RECORD_3KM_EX2,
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
            configuration = AssessmentConfiguration.COMFORTABLE,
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
    longestRunMs: Long? = null,
    longestRunMeters: Double? = null,
) = MeasurementComputation(
    sustainedMs = sustainedMs,
    distanceMeters = distanceMeters,
    comfortablePaceSecPerKm = pace,
    endReason = endReason,
    valid = true,
    invalidReason = null,
    estimatedTargetTimeMs = estimatedTargetTimeMs,
    longestRunMs = longestRunMs,
    longestRunMeters = longestRunMeters,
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
)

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
