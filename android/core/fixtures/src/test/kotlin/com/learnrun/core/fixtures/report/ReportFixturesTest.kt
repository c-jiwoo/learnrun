package com.learnrun.core.fixtures.report

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.report.elevation.ElevationSample
import com.learnrun.core.domain.tracking.Geo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

// T014·T015: 009 fixture 기본값과 FakeElevationRepository 동작.
class ReportFixturesTest {
    private val samples = listOf(ElevationSample(0.0, 37.5, 127.0), ElevationSample(10.0, 37.50009, 127.0))

    @Test
    fun `golden 표본은 G01부터 G10까지 하나씩이고 공통 기본값을 쓴다`() {
        assertEquals(ReportGoldenSampleId.entries, ReportGoldenSamples.all.map { it.id })
        assertEquals(9009L, ReportGoldenSamples.SEED)
        assertEquals(Instant.parse("2026-10-20T06:00:00Z"), ReportGoldenSamples.clock().now())
        assertEquals(PaceRange(360.0, 420.0), ReportGoldenSamples.DEFAULT_TARGET_PACE)
        ReportGoldenSamples.all.forEach { assertEquals(ReportGoldenSamples.DEFAULT_TARGET_PACE, it.targetPace) }
        assertEquals(0.0817, ReportGoldenSamples.of(ReportGoldenSampleId.G03_UNEVEN_SPLITS).expected.splitPaceCv)
    }

    @Test
    fun `경로 생성기는 페이스대로 1초마다 점을 찍는다`() {
        val start = ReportGoldenSamples.CLOCK_INSTANT
        val route = ReportTracks.route(start, listOf(ReportTracks.Leg(360, 360.0)))

        assertEquals(361, route.size)
        val meters = route.zipWithNext().sumOf { (a, b) -> Geo.distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude) }
        assertEquals(1_000.0, meters, 1e-6)
        assertEquals(start.plusSeconds(360), route.last().at)
    }

    @Test
    fun `고정 고도와 기울기를 고를 수 있고 요청을 남긴다`() =
        runTest {
            val fake = FakeElevationRepository(FakeElevationRepository.Behavior.Fixed(42.0))

            val fixed = fake.lookup(samples) as DomainResult.Success
            assertEquals(listOf(ElevationPoint(0.0, 42.0), ElevationPoint(10.0, 42.0)), fixed.value.points)
            assertEquals(FakeElevationRepository.DATASET, fixed.value.dataset)

            fake.behavior = FakeElevationRepository.Behavior.Slope(100.0, 0.05)
            val slope = fake.lookup(samples) as DomainResult.Success
            assertEquals(listOf(100.0, 100.5), slope.value.points.map { it.elevationMeters })
            assertEquals(2, fake.requests.size)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `Unavailable과 지연을 흉내 낸다`() =
        runTest {
            val fake = FakeElevationRepository(FakeElevationRepository.Behavior.Unavailable)
            assertEquals(DomainResult.Failure(DomainError.Unavailable()), fake.lookup(samples))

            fake.behavior = FakeElevationRepository.Behavior.Delayed(Duration.ofMillis(2_000), FakeElevationRepository.Behavior.Fixed(null))
            val delayed = fake.lookup(samples) as DomainResult.Success
            assertEquals(2_000L, currentTime)
            assertEquals(listOf(null, null), delayed.value.points.map { it.elevationMeters })
        }
}
