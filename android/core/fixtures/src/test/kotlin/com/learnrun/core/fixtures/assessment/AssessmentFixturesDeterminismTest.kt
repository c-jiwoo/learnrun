package com.learnrun.core.fixtures.assessment

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T010
class AssessmentFixturesDeterminismTest {
    private val owner = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000003"))
    private val spec =
        AssessmentRunSpec(
            legs =
                listOf(
                    Leg.Move(durationMs = 300_000, paceSecPerKm = 420.0),
                    Leg.Stop(durationMs = 10_000),
                    Leg.AppGap(durationMs = 15_000),
                    Leg.Move(durationMs = 120_000, paceSecPerKm = 420.0, accuracyMeters = 30.0),
                ),
        )

    private fun clock() = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), ZoneId.of("Asia/Seoul"))

    @Test
    fun `같은 seed와 시계면 같은 run을 만든다`() {
        val first = AssessmentFixtures.run(spec, seed = 3, clock = clock(), owner = owner)
        val second = AssessmentFixtures.run(spec, seed = 3, clock = clock(), owner = owner)

        assertEquals(first, second)
    }

    @Test
    fun `seed가 다르면 run id가 다르다`() {
        val first = AssessmentFixtures.run(spec, seed = 3, clock = clock(), owner = owner)
        val other = AssessmentFixtures.run(spec, seed = 4, clock = clock(), owner = owner)

        assertNotEquals(first.id, other.id)
    }

    @Test
    fun `만든 run은 001 검증을 통과하고 시간 축이 표본대로다`() {
        val run = AssessmentFixtures.run(spec, seed = 3, clock = clock(), owner = owner)

        assertTrue(run.validate() is DomainResult.Success, run.validate().toString())
        assertEquals(445_000, run.tracking.elapsedMs)
        // 앱 공백만 이동 시간에서 빠진다. 자동 일시정지가 꺼져 있으면 멈춤은 STOPPED_EXCLUDED로 남는다.
        assertEquals(430_000, run.tracking.movingMs)
        assertEquals(1_000.0, run.tracking.distanceMeters, 0.1)
        assertEquals(
            listOf(TrackSegmentKind.STOPPED_EXCLUDED, TrackSegmentKind.APP_GAP),
            run.tracking.segments.map { it.kind },
        )
        assertTrue(run.tracking.pauses.isEmpty())
        assertEquals(false, run.start.autoPause)
    }

    @Test
    fun `자동 일시정지가 켜져 있으면 멈춤을 AUTO 일시정지로 남긴다`() {
        val run = AssessmentFixtures.run(spec.copy(autoPause = true), seed = 3, clock = clock(), owner = owner)

        assertEquals(listOf(PauseKind.AUTO), run.tracking.pauses.map { it.kind })
        assertEquals(listOf(TrackSegmentKind.APP_GAP), run.tracking.segments.map { it.kind })
        assertEquals(420_000, run.tracking.movingMs)
        assertTrue(run.validate() is DomainResult.Success)
    }
}
