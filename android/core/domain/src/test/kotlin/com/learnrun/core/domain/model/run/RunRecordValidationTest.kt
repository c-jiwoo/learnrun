package com.learnrun.core.domain.model.run

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.JourneyKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

class RunRecordValidationTest {
    private val seoul = ZoneId.of("Asia/Seoul")
    private val userId = id("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b")
    private val runId = id("0b5f8e1a-2c3d-4e4f-9a0b-1c2d3e4f5a6b")
    private val ladderId = id("2c3d4e5f-6a7b-4c8d-9e0f-1a2b3c4d5e6f")
    private val startedAt = Instant.parse("2026-10-21T22:00:00Z")
    private val endedAt = startedAt.plusSeconds(1_800)

    private fun id(text: String): Id = Id.parse(text).getOrNull()!!

    private fun at(seconds: Long): Instant = startedAt.plusSeconds(seconds)

    private fun DomainResult<*>.validationCode(): String? = (errorOrNull() as? DomainError.Validation)?.code

    private fun DomainResult<*>.validationField(): String? = (errorOrNull() as? DomainError.Validation)?.field

    private fun assessmentRun(): RunRecord {
        val placement = RunCalendar.placementOf(startedAt, seoul)
        return RunRecord(
            id = runId,
            userId = userId,
            kind = RunKind.ASSESSMENT,
            goalSnapshot =
                GoalSnapshot(
                    kind = GoalSnapshotKind.ASSESSMENT,
                    goal = null,
                    ladderId = null,
                    stageNumber = null,
                    assessmentConfiguration = AssessmentConfiguration.COMFORTABLE,
                    safetyLimitMs = 2_400_000,
                ),
            mode = RunMode.PHONE,
            startedAt = startedAt,
            start =
                RunStartSnapshot(
                    runId = runId,
                    axis = Axis.DURATION,
                    targetDistanceMeters = null,
                    ladderId = null,
                    currentStageNumber = null,
                    selectedStageNumber = null,
                    challengeStageNumber = null,
                    challengeGoal = null,
                    targetPace = null,
                    zoneId = seoul,
                    localDate = placement.localDate,
                    belongingWeek = placement.belongingWeek,
                    weightKg = 65.0,
                    weightSource = WeightSource.DEFAULT,
                    aiConsentId = null,
                    trainingConsentId = null,
                ),
            phonePosition = PhonePosition.POCKET,
            checkIn = null,
            tracking = finishedTracking(),
            report = null,
            judgement = Judgement.initial(),
            syncState = SyncState.PENDING,
        )
    }

    private fun maintenanceRun(): RunRecord {
        val base = assessmentRun()
        return base.copy(
            kind = RunKind.MAINTENANCE,
            goalSnapshot =
                GoalSnapshot(
                    kind = GoalSnapshotKind.STAGE,
                    goal = Goal(Axis.DURATION, durationMs = 1_200_000),
                    ladderId = ladderId,
                    stageNumber = 3,
                    assessmentConfiguration = null,
                    safetyLimitMs = null,
                ),
            start =
                base.start.copy(
                    ladderId = ladderId,
                    currentStageNumber = 3,
                    selectedStageNumber = 3,
                    targetPace = PaceRange(390.0, 450.0),
                ),
        )
    }

    private fun finishedTracking(): Tracking =
        Tracking
            .empty()
            .copy(
                endedAt = endedAt,
                elapsedMs = 1_800_000,
                movingMs = 1_700_000,
                distanceMeters = 4_200.0,
                averagePaceSecPerKm = 404.7,
                trackingEndReason = TrackingEndReason.USER,
            )

    private fun segment(
        seq: Int,
        kind: TrackSegmentKind,
        from: Long,
        to: Long?,
    ) = TrackSegment(
        seq = seq,
        kind = kind,
        startedAt = at(from),
        endedAt = to?.let(::at),
        headingDegrees = null,
        headwindMps = null,
        announced = false,
    )

    @Test
    fun `기본 표본은 검증을 통과한다`() {
        assertInstanceOf(DomainResult.Success::class.java, assessmentRun().validate())
        assertInstanceOf(DomainResult.Success::class.java, maintenanceRun().validate())
    }

    @Nested
    inner class JourneyContract {
        private fun currentRun(): RunRecord {
            val run = maintenanceRun()
            return run.copy(
                start = run.start.copy(journeyId = ladderId, journeyKind = JourneyKind.EXTEND, stageRuleVersion = "stage-2.0.0"),
                goalSnapshot = run.goalSnapshot.copy(goal = Goal(Axis.DURATION, durationMs = 1_200_000, distanceMeters = 2500.0)),
            )
        }

        @Test
        fun `새 스테이지는 여정 id와 종류가 필수이고 측정은 비운다`() {
            val run = currentRun()
            assertInstanceOf(DomainResult.Success::class.java, run.validate())
            assertInstanceOf(DomainResult.Failure::class.java, run.copy(start = run.start.copy(journeyId = null)).validate())
            assertInstanceOf(DomainResult.Failure::class.java, run.copy(start = run.start.copy(journeyKind = null)).validate())
            assertInstanceOf(
                DomainResult.Failure::class.java,
                run.copy(start = run.start.copy(journeyId = null, journeyKind = null)).validate(),
            )
            val assessment = assessmentRun()
            assertInstanceOf(
                DomainResult.Success::class.java,
                assessment.copy(start = assessment.start.copy(stageRuleVersion = "stage-2.0.0")).validate(),
            )
            assertInstanceOf(
                DomainResult.Failure::class.java,
                assessment.copy(start = assessment.start.copy(journeyId = ladderId, journeyKind = JourneyKind.EXTEND)).validate(),
            )
        }

        @Test
        fun `여정이 있는 새 기록은 RECORD 축을 쓰지 않고 거리 고정이면 목표 거리가 필수다`() {
            val run = currentRun()
            val goal = Goal(Axis.RECORD, distanceMeters = 5000.0, targetTimeMs = 1_800_000)
            val legacy =
                maintenanceRun().let {
                    it.copy(
                        start = it.start.copy(axis = Axis.RECORD, targetDistanceMeters = 5000.0),
                        goalSnapshot = it.goalSnapshot.copy(goal = goal),
                    )
                }
            assertInstanceOf(DomainResult.Success::class.java, legacy.validate())
            assertInstanceOf(
                DomainResult.Failure::class.java,
                legacy.copy(start = legacy.start.copy(journeyId = ladderId, journeyKind = JourneyKind.REDUCE)).validate(),
            )
            assertInstanceOf(
                DomainResult.Failure::class.java,
                run.start.copy(axis = Axis.DISTANCE, journeyKind = JourneyKind.REDUCE).validate(),
            )
            assertInstanceOf(
                DomainResult.Success::class.java,
                run.start.copy(axis = Axis.DISTANCE, journeyKind = JourneyKind.REDUCE, targetDistanceMeters = 5000.0).validate(),
            )
        }

        @Test
        fun `연속 거리는 유한한 0 이상 값이고 총 거리보다 클 수 없다`() {
            val base = currentRun()
            val run =
                base.copy(
                    start = base.start.copy(axis = Axis.DISTANCE, journeyKind = JourneyKind.HOLD, targetDistanceMeters = 3000.0),
                    goalSnapshot = base.goalSnapshot.copy(goal = Goal(Axis.DISTANCE, distanceMeters = 3000.0)),
                )
            listOf(0.0, run.tracking.distanceMeters).forEach {
                assertInstanceOf(
                    DomainResult.Success::class.java,
                    run.copy(tracking = run.tracking.copy(maxContinuousDistanceMeters = it)).validate(),
                )
            }
            listOf(-1.0, 4200.1, Double.NaN, Double.POSITIVE_INFINITY).forEach {
                assertInstanceOf(
                    DomainResult.Failure::class.java,
                    run.copy(tracking = run.tracking.copy(maxContinuousDistanceMeters = it)).validate(),
                )
            }
        }

        @Test
        fun `고정 시간 안 거리의 시간은 시작 목표와 같아야 한다`() {
            val run = currentRun()
            val measured = FixedTimeDistanceMeasurement(runId, 1_200_000, 3000.0, at(1200), endedAt, "report-1.3.0")
            val report =
                Report(
                    3,
                    0.8,
                    null,
                    null,
                    true,
                    null,
                    null,
                    null,
                    "report-1.3.0",
                    null,
                    null,
                    null,
                    fixedTimeDistanceMeasurement = measured,
                )
            assertInstanceOf(DomainResult.Success::class.java, run.copy(report = report).validate())
            assertInstanceOf(
                DomainResult.Failure::class.java,
                run.copy(report = report.copy(fixedTimeDistanceMeasurement = measured.copy(fixedDurationMs = 1_800_000))).validate(),
            )
        }

        @Test
        fun `수준 안내는 더 높은 단계 1부터 30 또는 단계 없는 재도전이다`() {
            listOf(1, 30).forEach {
                assertInstanceOf(DomainResult.Success::class.java, LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, it).validate())
            }
            listOf(null, 0, 31).forEach {
                assertInstanceOf(DomainResult.Failure::class.java, LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, it).validate())
            }
            assertInstanceOf(DomainResult.Success::class.java, LevelGuidance(LevelGuidanceKind.TRY_AGAIN, null).validate())
            assertInstanceOf(DomainResult.Failure::class.java, LevelGuidance(LevelGuidanceKind.TRY_AGAIN, 1).validate())
            val recommendation =
                Recommendation(RecommendationKind.CHALLENGE, null, null, null, LevelGuidance(LevelGuidanceKind.TRY_AGAIN, null))
            assertInstanceOf(DomainResult.Success::class.java, recommendation.validate())
            assertInstanceOf(DomainResult.Failure::class.java, recommendation.copy(kind = RecommendationKind.MAINTENANCE).validate())
        }
    }

    @Nested
    inner class GoalSnapshotRules {
        @Test
        fun `측정은 GoalSnapshot goal이 null이어도 된다`() {
            val run = assessmentRun()
            assertNull(run.goalSnapshot.goal)
            assertInstanceOf(DomainResult.Success::class.java, run.validate())
        }

        @Test
        fun `스테이지 달리기 snapshot은 goal이 필요하다`() {
            val run = maintenanceRun()
            val noGoal = run.copy(goalSnapshot = run.goalSnapshot.copy(goal = null))
            assertEquals(ValidationCodes.REQUIRED, noGoal.validate().validationCode())
            assertEquals("goalSnapshot.goal", noGoal.validate().validationField())
        }

        @Test
        fun `측정 snapshot은 구성과 안전 상한이 필요하다`() {
            val run = assessmentRun()
            assertEquals(
                ValidationCodes.REQUIRED,
                run.copy(goalSnapshot = run.goalSnapshot.copy(safetyLimitMs = null)).validate().validationCode(),
            )
        }

        @Test
        fun `kind와 snapshot 종류가 맞아야 한다`() {
            val run = assessmentRun()
            assertEquals(ValidationCodes.MISMATCH, run.copy(kind = RunKind.MAINTENANCE).validate().validationCode())
        }
    }

    @Nested
    inner class SegmentRules {
        @Test
        fun `seq가 겹치면 거절한다`() {
            val run =
                assessmentRun().withSegments(
                    segment(0, TrackSegmentKind.SIGNAL_LOST, 10, 20),
                    segment(0, TrackSegmentKind.APP_GAP, 30, 40),
                )
            assertEquals(ValidationCodes.DUPLICATE, run.validate().validationCode())
        }

        @Test
        fun `끝이 시작보다 앞서면 거절한다`() {
            val run = assessmentRun().withSegments(segment(0, TrackSegmentKind.SIGNAL_LOST, 20, 10))
            assertEquals(ValidationCodes.ORDER, run.validate().validationCode())
        }

        @Test
        fun `같은 kind끼리 겹치면 거절하고 다른 kind는 허용한다`() {
            val sameKind =
                assessmentRun().withSegments(
                    segment(0, TrackSegmentKind.STOPPED_EXCLUDED, 10, 30),
                    segment(1, TrackSegmentKind.STOPPED_EXCLUDED, 20, 40),
                )
            assertEquals(ValidationCodes.OVERLAP, sameKind.validate().validationCode())

            val touching =
                assessmentRun().withSegments(
                    segment(0, TrackSegmentKind.STOPPED_EXCLUDED, 10, 30),
                    segment(1, TrackSegmentKind.STOPPED_EXCLUDED, 30, 40),
                )
            assertInstanceOf(DomainResult.Success::class.java, touching.validate())

            val otherKind =
                assessmentRun().withSegments(
                    segment(0, TrackSegmentKind.STOPPED_EXCLUDED, 10, 30),
                    segment(1, TrackSegmentKind.SIGNAL_LOST, 20, 40),
                )
            assertInstanceOf(DomainResult.Success::class.java, otherKind.validate())
        }

        @Test
        fun `endedAt이 없는 구간은 진행 중 run에서만 허용한다`() {
            val open = segment(0, TrackSegmentKind.SIGNAL_LOST, 10, null)
            assertEquals(ValidationCodes.REQUIRED, assessmentRun().withSegments(open).validate().validationCode())

            val inProgress = assessmentRun().let { it.copy(tracking = Tracking.empty().copy(segments = listOf(open))) }
            assertInstanceOf(DomainResult.Success::class.java, inProgress.validate())
        }

        @Test
        fun `방향과 맞바람은 HEADWIND만 채운다`() {
            val headwind =
                segment(0, TrackSegmentKind.HEADWIND, 10, 20).copy(headingDegrees = 359.9, headwindMps = 4.5)
            assertInstanceOf(DomainResult.Success::class.java, assessmentRun().withSegments(headwind).validate())
            assertEquals(
                ValidationCodes.OUT_OF_RANGE,
                assessmentRun().withSegments(headwind.copy(headingDegrees = 360.0)).validate().validationCode(),
            )
            assertEquals(
                ValidationCodes.NOT_ALLOWED,
                assessmentRun()
                    .withSegments(segment(0, TrackSegmentKind.SIGNAL_LOST, 10, 20).copy(headwindMps = 1.0))
                    .validate()
                    .validationCode(),
            )
        }

        private fun RunRecord.withSegments(vararg segments: TrackSegment) = copy(tracking = tracking.copy(segments = segments.toList()))
    }

    @Nested
    inner class ReportRules {
        private fun report(splitPaceCv: Double?) =
            Report(
                perceivedExertion = 3,
                inRangeTimeRatio = 0.8,
                splitPaceVariationSecPerKm = null,
                splitPaceCv = splitPaceCv,
                passed = true,
                calories = null,
                targetDistanceMeasurement = null,
                recommendation = null,
                ruleVersion = "report-1.0.0",
                improvement = null,
                gapSource = null,
                elevationProfile = null,
            )

        @Test
        fun `splitPaceCv는 0에서 1 사이다`() {
            val run = maintenanceRun()
            assertInstanceOf(DomainResult.Success::class.java, run.copy(report = report(null)).validate())
            assertInstanceOf(DomainResult.Success::class.java, run.copy(report = report(0.0)).validate())
            assertInstanceOf(DomainResult.Success::class.java, run.copy(report = report(1.0)).validate())
            assertEquals(ValidationCodes.OUT_OF_RANGE, run.copy(report = report(1.2)).validate().validationCode())
            assertEquals(ValidationCodes.OUT_OF_RANGE, run.copy(report = report(-0.1)).validate().validationCode())
            assertEquals(ValidationCodes.NOT_FINITE, run.copy(report = report(Double.NaN)).validate().validationCode())
            assertEquals("report.splitPaceCv", run.copy(report = report(1.2)).validate().validationField())
        }
    }

    @Nested
    inner class CheckInRules {
        private val recordedAt = startedAt.minusSeconds(60)

        @Test
        fun `painAreas 중복은 거절한다`() {
            val checkIn = CheckIn(runId, pain = true, painArea = null, painAreas = listOf("KNEE", "KNEE"), fatigue = 2, recordedAt)
            assertEquals(ValidationCodes.DUPLICATE, checkIn.validate().validationCode())
            assertEquals(ValidationCodes.DUPLICATE, maintenanceRun().copy(checkIn = checkIn).validate().validationCode())
        }

        @Test
        fun `통증이 있으면 부위를 여러 개 고르거나 비워 둘 수 있다`() {
            val many = CheckIn(runId, pain = true, painArea = null, painAreas = listOf("KNEE", "ANKLE"), fatigue = 2, recordedAt)
            assertInstanceOf(DomainResult.Success::class.java, many.validate())
            assertInstanceOf(DomainResult.Success::class.java, many.copy(painAreas = emptyList()).validate())
        }

        @Test
        fun `통증이 없으면 부위는 빈 목록이다`() {
            val checkIn = CheckIn(runId, pain = false, painArea = null, painAreas = listOf("KNEE"), fatigue = 2, recordedAt)
            assertEquals(ValidationCodes.NOT_ALLOWED, checkIn.validate().validationCode())
        }

        @Test
        fun `fatigue는 1에서 5다`() {
            val checkIn = CheckIn(runId, pain = false, painArea = null, painAreas = emptyList(), fatigue = 6, recordedAt)
            assertEquals(ValidationCodes.OUT_OF_RANGE, checkIn.validate().validationCode())
        }

        @Test
        fun `1_0_0 painArea는 한 항목짜리 painAreas로 읽는다`() {
            val legacy = CheckIn.read(runId, pain = true, painArea = "KNEE", painAreas = null, fatigue = 3, recordedAt = recordedAt)
            assertEquals(listOf("KNEE"), legacy.painAreas)
            assertInstanceOf(DomainResult.Success::class.java, legacy.validate())

            val noPain = CheckIn.read(runId, pain = false, painArea = null, painAreas = null, fatigue = 1, recordedAt = recordedAt)
            assertEquals(emptyList<String>(), noPain.painAreas)

            val current =
                CheckIn.read(runId, pain = true, painArea = null, painAreas = listOf("ANKLE", "KNEE"), fatigue = 3, recordedAt = recordedAt)
            assertEquals(listOf("ANKLE", "KNEE"), current.painAreas)
        }
    }

    @Nested
    inner class CodeLists {
        @Test
        fun `trackingEndReason은 정해진 코드만 받는다`() {
            TrackingEndReason.entries.forEach { reason ->
                assertEquals(DomainResult.Success(reason), TrackingEndReason.parse(reason.name))
            }
            assertEquals(ValidationCodes.UNKNOWN_CODE, TrackingEndReason.parse("BATTERY").validationCode())
            assertEquals(
                listOf(
                    "USER",
                    "GOAL",
                    "SAFETY_LIMIT",
                    "STOP",
                    "APP_EXIT",
                    "PERMISSION_REVOKED",
                    "LOCATION_OFF",
                    "START_FAILED",
                    "PAUSE_TIMEOUT",
                ),
                TrackingEndReason.entries.map { it.name },
            )
        }

        @Test
        fun `진행 중 run은 trackingEndReason이 없다`() {
            val inProgress = assessmentRun().copy(tracking = Tracking.empty().copy(trackingEndReason = TrackingEndReason.USER))
            assertEquals(ValidationCodes.NOT_ALLOWED, inProgress.validate().validationCode())
        }
    }

    @Nested
    inner class TrackingNumbers {
        @Test
        fun `이동 시간은 경과 시간을 넘지 않는다`() {
            val run = assessmentRun()
            val bad = run.copy(tracking = run.tracking.copy(movingMs = 1_900_000))
            assertEquals(ValidationCodes.OUT_OF_RANGE, bad.validate().validationCode())
        }

        @Test
        fun `평균 페이스 null은 허용하고 0은 거절한다`() {
            val run = assessmentRun()
            assertInstanceOf(
                DomainResult.Success::class.java,
                run.copy(tracking = run.tracking.copy(averagePaceSecPerKm = null)).validate(),
            )
            assertEquals(
                ValidationCodes.OUT_OF_RANGE,
                run.copy(tracking = run.tracking.copy(averagePaceSecPerKm = 0.0)).validate().validationCode(),
            )
        }

        @Test
        fun `PHONE 방식은 휴대폰 위치가 필요하다`() {
            assertEquals(ValidationCodes.REQUIRED, assessmentRun().copy(phonePosition = null).validate().validationCode())
            assertInstanceOf(
                DomainResult.Success::class.java,
                assessmentRun().copy(mode = RunMode.PHONE_WATCH, phonePosition = null).validate(),
            )
        }

        @Test
        fun `측정은 completed가 null이다`() {
            val run = assessmentRun()
            assertEquals(
                ValidationCodes.NOT_ALLOWED,
                run.copy(tracking = run.tracking.copy(completed = true)).validate().validationCode(),
            )
        }
    }
}
