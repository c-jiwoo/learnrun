package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.MeasurementComputation
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.AssessmentRunSpec
import com.learnrun.core.fixtures.assessment.GoldenSample
import com.learnrun.core.fixtures.assessment.Leg
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * T019: 버틴 시간·거리·편한 페이스·예상 기록·유효성 golden 테스트(FR-008~010, SC-002, research R4~R7).
 * core:domain 테스트는 core:fixtures를 쓰지 않아 이 테스트는 core:fixtures 테스트에 둔다.
 */
class MeasurementCalculatorTest {
    private val owner = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000019"))
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), ZoneId.of("Asia/Seoul"))

    private fun run(
        spec: AssessmentRunSpec,
        seed: Long = 19,
    ) = AssessmentFixtures.run(spec, seed, clock, owner)

    private fun compute(run: RunRecord) = MeasurementCalculator.compute(run, AssessmentPlanFactory.fromRun(run))

    @Test
    fun `US1 표본은 기대 측정값과 같다`() {
        assertAll(
            AssessmentFixtures.US1.map { sample ->
                {
                    val actual = compute(run(sample.spec))
                    assertMatches(sample, actual)
                }
            },
        )
    }

    @Test
    fun `US3 무효 표본은 기대 측정값과 무효 사유가 같다`() {
        assertAll(
            AssessmentFixtures.US3_INVALID.map { sample ->
                {
                    val actual = compute(run(sample.spec))
                    assertMatches(sample, actual)
                }
            },
        )
    }

    @Test
    fun `US3 재측정 표본은 기대 측정값과 같다`() {
        assertAll(
            AssessmentFixtures.US3_REASSESS.map { sample ->
                {
                    val actual = compute(run(sample.spec))
                    assertMatches(sample, actual)
                }
            },
        )
    }

    @Test
    fun `같은 run을 두 번 계산하면 같은 결과다`() {
        AssessmentFixtures.US1.forEach { sample ->
            val run = run(sample.spec)
            assertEquals(compute(run), compute(run), sample.name)
        }
    }

    @Test
    fun `seed가 달라도 같은 표본이면 측정값이 같다`() {
        AssessmentFixtures.US1.forEach { sample ->
            assertEquals(compute(run(sample.spec, seed = 1)), compute(run(sample.spec, seed = 2)), sample.name)
        }
    }

    @Test
    fun `20초 미만 멈춤은 버틴 시간에서 빼고 측정을 끊지 않는다`() {
        val result = compute(run(AssessmentFixtures.SHORT_STOP_10S.spec))

        assertEquals(15L * 60_000 - 10_000, result.sustainedMs)
        assertEquals(MeasurementEndReason.USER, result.endReason)
    }

    // 2026-11-13(FR-006, 019 FR-008): 화면은 일시정지 중 멈춤 시간을 세지 않는데 결과 계산만 일시정지를 멈춤으로 봐서 측정이 잘렸다.
    @Test
    fun `20초 넘게 일시정지해도 측정을 자르지 않고 일시정지 시간만 버틴 시간에서 뺀다`() {
        val base = run(AssessmentFixtures.SHORT_STOP_10S.spec)
        val result = compute(base.withPause(fromSec = 8 * 60, toSec = 8 * 60 + 30))

        assertEquals(15L * 60_000 - 10_000 - 30_000, result.sustainedMs)
        assertEquals(MeasurementEndReason.USER, result.endReason)
        assertEquals(base.tracking.distanceMeters, result.distanceMeters)
    }

    @Test
    fun `멈춤에 이어 일시정지해도 둘을 합쳐 20초 멈춤으로 보지 않는다`() {
        // 5분부터 10초 멈춤, 그 끝에서 바로 15초 일시정지. 006은 멈춘 채 일시정지하면 멈춤을 일시정지 시각에 닫는다.
        val result = compute(run(AssessmentFixtures.SHORT_STOP_10S.spec).withPause(fromSec = 5 * 60 + 10, toSec = 5 * 60 + 25))

        assertEquals(15L * 60_000 - 25_000, result.sustainedMs)
        assertEquals(MeasurementEndReason.USER, result.endReason)
    }

    private fun RunRecord.withPause(
        fromSec: Long,
        toSec: Long,
    ) = copy(
        tracking = tracking.copy(pauses = listOf(Pause(startedAt.plusSeconds(fromSec), startedAt.plusSeconds(toSec), PauseKind.MANUAL))),
    )

    @Test
    fun `20초 이하 앱 공백은 연속을 끊지 않되 공백 시간은 더하지 않고 넘으면 공백 시작에서 끝낸다`() {
        val short = compute(run(AssessmentFixtures.APP_GAP_15S.spec))
        val long = compute(run(AssessmentFixtures.APP_GAP_40S.spec))

        assertEquals(15L * 60_000, short.sustainedMs)
        assertEquals(MeasurementEndReason.USER, short.endReason)
        assertEquals(10L * 60_000, long.sustainedMs)
        assertEquals(MeasurementEndReason.APP_EXIT, long.endReason)
        assertEquals(true, long.valid)
    }

    // T141: 2026-11-09 전 처음 달려요(WALK_RUN) 측정도 구간을 나누지 않고 이동 시간 ÷ 거리로 편한 페이스를 낸다.
    @Test
    fun `이전 처음 달려요 측정의 편한 페이스도 이동 시간 나누기 거리다`() {
        val result = compute(run(AssessmentFixtures.WALK_RUN_STOP_IN_WALK.spec))

        // 11분 30초 동안 1266.7m(걷기 900초/km가 섞임).
        assertEquals(545.0, result.comfortablePaceSecPerKm)
    }

    @Test
    fun `예상 기록은 기록 줄이기 축에서 목표 거리보다 짧게 잰 유효 측정에만 남긴다`() {
        // 4km/26분의 VDOT로 환산한 10km 예상 기록(초 올림).
        assertEquals((68L * 60 + 23) * 1_000, compute(run(AssessmentFixtures.RECORD_4KM_FOR_10KM.spec)).estimatedTargetTimeMs)
        assertNull(compute(run(AssessmentFixtures.RECORD_5KM_REACHED.spec)).estimatedTargetTimeMs)
        assertNull(compute(run(AssessmentFixtures.USER_12MIN.spec)).estimatedTargetTimeMs)
        val shortRecord = AssessmentFixtures.RECORD_3KM.spec.copy(legs = listOf(Leg.Move(150_000, 360.0)))
        assertNull(compute(run(shortRecord)).estimatedTargetTimeMs)
    }

    @Test
    fun `무효 사유는 권한 회수, 신호 불량, 이동 시간 부족, 거리 부족 순으로 하나만 남긴다`() {
        val permission =
            AssessmentRunSpec(
                legs = listOf(Leg.Move(60_000, 900.0, accuracyMeters = 40.0)),
                endReason = TrackingEndReason.PERMISSION_REVOKED,
            )
        val poorGps = AssessmentRunSpec(legs = listOf(Leg.Move(60_000, 900.0, accuracyMeters = 40.0)))
        val shortBoth = AssessmentRunSpec(legs = listOf(Leg.Move(60_000, 900.0)))
        val shortDistance = AssessmentRunSpec(legs = listOf(Leg.Move(600_000, 2_400.0)))

        assertEquals(InvalidReason.PERMISSION_REVOKED, compute(run(permission)).invalidReason)
        assertEquals(InvalidReason.POOR_GPS, compute(run(poorGps)).invalidReason)
        assertEquals(InvalidReason.SHORT_MOVING_TIME, compute(run(shortBoth)).invalidReason)
        assertEquals(InvalidReason.SHORT_DISTANCE, compute(run(shortDistance)).invalidReason)
        listOf(permission, poorGps, shortBoth, shortDistance).forEach {
            val result = compute(run(it))
            assertEquals(false, result.valid)
            assertNull(result.estimatedTargetTimeMs)
        }
    }

    @Test
    fun `신호 불량은 이동 시간 기준 절반 이상일 때만 무효다`() {
        val half = AssessmentRunSpec(legs = listOf(Leg.Move(300_000, 400.0), Leg.Move(300_000, 400.0, accuracyMeters = 30.0)))
        val less = AssessmentRunSpec(legs = listOf(Leg.Move(330_000, 400.0), Leg.Move(270_000, 400.0, accuracyMeters = 30.0)))
        val lost = AssessmentRunSpec(legs = listOf(Leg.Move(300_000, 400.0), Leg.Move(300_000, 400.0, signalLost = true)))

        assertEquals(InvalidReason.POOR_GPS, compute(run(half)).invalidReason)
        assertEquals(true, compute(run(less)).valid)
        assertEquals(InvalidReason.POOR_GPS, compute(run(lost)).invalidReason)
    }

    private fun assertMatches(
        sample: GoldenSample,
        actual: MeasurementComputation,
    ) {
        val expected = sample.expected
        // 거리는 경로 점을 보간해 자른 경우 0.1m 단위 반올림 차이가 날 수 있다.
        assertEquals(expected.distanceMeters, actual.distanceMeters, 0.2, sample.name)
        assertEquals(expected.copy(distanceMeters = actual.distanceMeters), actual, sample.name)
    }
}
