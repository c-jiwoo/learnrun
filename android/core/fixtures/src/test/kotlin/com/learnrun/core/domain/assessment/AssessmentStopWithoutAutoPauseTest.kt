package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.AssessmentLiveState
import com.learnrun.core.domain.assessment.model.EndDecision
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * T017: 12분 지점 25초 정지 표본을 자동 일시정지 꺼짐·켜짐으로 기록해도 종료 판정과 측정값이 같다(FR-006).
 * core:domain 테스트는 core:fixtures를 쓰지 않아 이 테스트는 core:fixtures 테스트에 둔다.
 */
class AssessmentStopWithoutAutoPauseTest {
    private val owner = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000017"))
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), ZoneId.of("Asia/Seoul"))

    private val off = AssessmentFixtures.run(AssessmentFixtures.STOP_12MIN.spec, seed = 17, clock = clock, owner = owner)
    private val on = AssessmentFixtures.run(AssessmentFixtures.STOP_12MIN_AUTO_PAUSE.spec, seed = 17, clock = clock, owner = owner)

    @Test
    fun `두 표본은 멈춤을 다르게 기록한다`() {
        assertEquals(listOf(TrackSegmentKind.STOPPED_EXCLUDED), off.tracking.segments.map { it.kind })
        assertEquals(1, on.tracking.pauses.size)
        assertFalse(off.start.autoPause!!)
    }

    @Test
    fun `멈춘 지 20초가 되는 tick에서 둘 다 같은 시점에 STOP으로 끝난다`() {
        val plan = AssessmentPlanFactory.fromRun(off)

        val offDecision = AssessmentEndPolicy.evaluate(plan, liveAt(off, elapsedMs = 740_000))
        val onDecision = AssessmentEndPolicy.evaluate(plan, liveAt(on, elapsedMs = 740_000))

        assertEquals(EndDecision.End(MeasurementEndReason.STOP, 720_000, AssessmentPhrases.STOPPED), offDecision)
        assertEquals(offDecision, onDecision)
    }

    @Test
    fun `측정값도 같다`() {
        val offResult = MeasurementCalculator.compute(off, AssessmentPlanFactory.fromRun(off))
        val onResult = MeasurementCalculator.compute(on, AssessmentPlanFactory.fromRun(on))

        assertEquals(AssessmentFixtures.STOP_12MIN.expected, offResult)
        assertEquals(offResult, onResult)
    }

    // 006이 넘길 진행 상태를 기록에서 만든다. 멈춤은 자동 일시정지 여부와 상관없이 STOPPED_EXCLUDED 또는 Pause 시작 시각으로 본다.
    private fun liveAt(
        run: RunRecord,
        elapsedMs: Long,
    ): AssessmentLiveState {
        val stopStart =
            (
                run.tracking.segments
                    .filter { it.kind == TrackSegmentKind.STOPPED_EXCLUDED }
                    .map { it.startedAt } +
                    run.tracking.pauses.map { it.startedAt }
            ).single()
        val stoppedSinceMs = Duration.between(run.startedAt, stopStart).toMillis()
        return AssessmentLiveState(
            elapsedMs = elapsedMs,
            movingMs = stoppedSinceMs,
            distanceMeters = run.tracking.distanceMeters,
            currentPaceSecPerKm = null,
            stoppedSinceMs = stoppedSinceMs,
            permissionRevoked = false,
            resumedGapMs = null,
        )
    }
}
