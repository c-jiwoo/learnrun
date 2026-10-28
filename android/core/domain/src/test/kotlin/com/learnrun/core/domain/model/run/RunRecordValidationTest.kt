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
                    autoPause = true,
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

        @Test
        fun `인터벌 전체 inRangeTimeRatio는 null이다`() {
            val run = maintenanceRun().copy(kind = RunKind.INTERVAL, report = report(null))
            assertEquals(ValidationCodes.NOT_ALLOWED, run.validate().validationCode())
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
        fun `excludedReason은 정해진 코드만 받는다`() {
            assertEquals(
                listOf("PAUSED", "SIGNAL_LOST", "STOPPED_EXCLUDED", "APP_GAP", "UNFINISHED"),
                IntervalExcludedReason.entries.map { it.name },
            )
            assertEquals(DomainResult.Success(IntervalExcludedReason.APP_GAP), IntervalExcludedReason.parse("APP_GAP"))
            assertEquals(ValidationCodes.UNKNOWN_CODE, IntervalExcludedReason.parse("HEADWIND").validationCode())
        }

        @Test
        fun `진행 중 run은 trackingEndReason이 없다`() {
            val inProgress = assessmentRun().copy(tracking = Tracking.empty().copy(trackingEndReason = TrackingEndReason.USER))
            assertEquals(ValidationCodes.NOT_ALLOWED, inProgress.validate().validationCode())
        }

        @Test
        fun `제외되지 않은 인터벌 구간은 excludedReason이 없다`() {
            val interval =
                Interval(
                    index = 0,
                    kind = IntervalKind.FAST,
                    plannedMs = 60_000,
                    targetPace = PaceRange(300.0, 330.0),
                    targetHeartRateMin = null,
                    targetHeartRateMax = null,
                    adjusted = false,
                    originalTargetPace = null,
                    startedAt = at(0),
                    endedAt = at(60),
                    movingMs = 60_000,
                    averagePaceSecPerKm = 320.0,
                    inRangeTimeRatio = 0.9,
                    inHeartRateRangeRatio = null,
                    excluded = false,
                    excludedReason = IntervalExcludedReason.PAUSED,
                )
            assertEquals(ValidationCodes.NOT_ALLOWED, interval.validate().validationCode())
            assertInstanceOf(DomainResult.Success::class.java, interval.copy(excludedReason = null).validate())
            assertInstanceOf(DomainResult.Success::class.java, interval.copy(excluded = true).validate())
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
