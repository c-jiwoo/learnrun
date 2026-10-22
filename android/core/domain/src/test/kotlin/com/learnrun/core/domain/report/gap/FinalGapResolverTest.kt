package com.learnrun.core.domain.report.gap

import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.tracking.gap.GapCalculator
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.time.Instant

// T006: 종료 GAP 확정(contracts/gap-elevation.md). GAP 식은 006 GapCalculator 하나다.
class FinalGapResolverTest {
    private val start = Instant.parse("2026-10-20T06:00:00Z")
    private val metersPerSecond = 1_000.0 / 360.0

    // 360초/km로 900초 = 2,500m. 기기 고도는 평지다.
    private val route = ReportTracks.route(start, listOf(Leg(900, 360.0, grade = 0.0)))

    // 006이 종료 때 기기 고도로 쓴 잠정 gapSplits.
    private val deviceGapSplits =
        listOf(Split(0, 1_000.0, 360_000, 360.0), Split(1, 1_000.0, 360_000, 360.0), Split(2, 500.0, 180_000, 360.0))

    /** 10m 간격 DEM. 전 구간 5% 오르막이다. */
    private fun slopeProfile(grade: Double = 0.05): ElevationProfile =
        ElevationProfile(
            dataset = "copernicus-glo30",
            points = (0..250).map { ElevationPoint(it * 10.0, 50.0 + it * 10.0 * grade) },
            fetchedAt = start.plusSeconds(905),
        )

    @Test
    fun `DEM 고도가 있으면 GapCalculator로 1km gapSplits와 점 사이 GAP 거리를 다시 만들고 DEM이다`() {
        val tracking = ReportTracks.tracking(route, gapSplits = deviceGapSplits)

        val result = FinalGapResolver.resolve(tracking, slopeProfile())

        assertEquals(GapSource.DEM, result.gapSource)
        val factor = GapCalculator.factor(0.05)
        assertEquals(listOf(0, 1, 2), result.gapSplits.map { it.index })
        assertEquals(listOf(1_000.0, 1_000.0, 500.0), result.gapSplits.map { it.distanceMeters }.map { Math.round(it * 1e6) / 1e6 })
        result.gapSplits.forEach { assertEquals(360.0 / factor, it.paceSecPerKm!!, 1e-6) }
        listOf(360_000L, 360_000L, 180_000L).zip(result.gapSplits).forEach { (want, got) ->
            assertEquals(want.toDouble(), got.movingMs.toDouble(), 1.0)
        }

        val distances = result.pointGapDistances!!
        assertEquals(route.size - 1, distances.size)
        distances.forEach { assertEquals(metersPerSecond * factor, it!!, 1e-6) }
    }

    @Test
    fun `DEM gapSplits는 GapCalculator splits에 DEM 고도를 넣은 값과 같다`() {
        val tracking = ReportTracks.tracking(route, gapSplits = deviceGapSplits)
        // 앞 1km는 평지, 그 뒤는 3% 오르막인 DEM.
        val profile =
            ElevationProfile(
                dataset = "copernicus-glo30",
                points =
                    (0..250).map {
                        val d = it * 10.0
                        ElevationPoint(d, 50.0 + maxOf(0.0, d - 1_000.0) * 0.03)
                    },
                fetchedAt = start,
            )

        val result = FinalGapResolver.resolve(tracking, profile)

        val expected =
            GapCalculator.splits(
                route.mapIndexed { index, point ->
                    val d = index * metersPerSecond
                    com.learnrun.core.domain.tracking.gap
                        .GapPoint(d, 50.0 + maxOf(0.0, d - 1_000.0) * 0.03, index * 1_000L)
                },
            )
        assertEquals(expected.size, result.gapSplits.size)
        expected.zip(result.gapSplits).forEach { (want, got) ->
            assertEquals(want.index, got.index)
            assertEquals(want.movingMs.toDouble(), got.movingMs.toDouble(), 1.0)
            assertEquals(want.paceSecPerKm!!, got.paceSecPerKm!!, 1e-6)
        }
        assertEquals(360.0, result.gapSplits[0].paceSecPerKm!!, 1e-6)
        assertTrue(result.gapSplits[2].paceSecPerKm!! < 360.0)
    }

    @Test
    fun `DEM이 없고 006 gapSplits가 있으면 그대로 두고 기기 고도로 점 사이 GAP 거리를 만들어 DEVICE다`() {
        // 기기 고도 3% 오르막.
        val hilly = ReportTracks.route(start, listOf(Leg(900, 360.0, grade = 0.03)))
        val tracking = ReportTracks.tracking(hilly, gapSplits = deviceGapSplits)

        val result = FinalGapResolver.resolve(tracking, null)

        assertEquals(GapSource.DEVICE, result.gapSource)
        assertSame(tracking.gapSplits, result.gapSplits)
        val distances = result.pointGapDistances!!
        assertEquals(hilly.size - 1, distances.size)
        // 006처럼 5점 중앙값으로 평활한 고도라 앞부분을 지나면 3% 경사가 그대로 나온다.
        distances.drop(40).forEach { assertEquals(metersPerSecond * GapCalculator.factor(0.03), it!!, 1e-6) }
    }

    @Test
    fun `DEM이 없고 기기 고도도 없으면 006 gapSplits만 두고 점 사이 GAP 거리는 null이다`() {
        val flatNoAltitude = ReportTracks.route(start, listOf(Leg(900, 360.0)), baseAltitude = null)
        val tracking = ReportTracks.tracking(flatNoAltitude, gapSplits = deviceGapSplits)

        val result = FinalGapResolver.resolve(tracking, null)

        assertEquals(GapSource.DEVICE, result.gapSource)
        assertEquals(deviceGapSplits, result.gapSplits)
        assertNull(result.pointGapDistances)
    }

    @Test
    fun `DEM도 006 gapSplits도 없으면 NONE이고 비어 있다`() {
        val tracking = ReportTracks.tracking(route, gapSplits = emptyList())

        val result = FinalGapResolver.resolve(tracking, null)

        assertEquals(GapSource.NONE, result.gapSource)
        assertEquals(emptyList<Split>(), result.gapSplits)
        assertNull(result.pointGapDistances)
    }

    @Test
    fun `DEM 고도가 전부 없으면(바다) DEM이 없는 것과 같다`() {
        val tracking = ReportTracks.tracking(route, gapSplits = deviceGapSplits)
        val sea = ElevationProfile("copernicus-glo30", (0..250).map { ElevationPoint(it * 10.0, null) }, start)

        val result = FinalGapResolver.resolve(tracking, sea)

        assertEquals(GapSource.DEVICE, result.gapSource)
        assertEquals(deviceGapSplits, result.gapSplits)
    }

    @Test
    fun `저장된 출처가 DEVICE면 처음 DEM 실패 때 만든 FinalGap과 같다`() {
        val tracking = ReportTracks.tracking(route, gapSplits = deviceGapSplits)

        assertEquals(FinalGapResolver.resolve(tracking, null), FinalGapResolver.restore(tracking, GapSource.DEVICE))
    }

    @Test
    fun `저장된 출처가 DEM이면 DEM을 다시 조회하지 않고 저장된 gapSplits와 DEM 출처를 그대로 쓴다`() {
        val dem = FinalGapResolver.resolve(ReportTracks.tracking(route, gapSplits = deviceGapSplits), slopeProfile())
        // GAP 묶음을 쓴 뒤의 tracking. gapSplits가 DEM 값으로 바뀌어 있다.
        val stored = ReportTracks.tracking(route, gapSplits = dem.gapSplits)

        val restored = FinalGapResolver.restore(stored, GapSource.DEM)

        assertEquals(GapSource.DEM, restored.gapSource)
        assertEquals(dem.gapSplits, restored.gapSplits)
        // DEM 고도는 저장하지 않아 점 사이 GAP 거리는 기기 고도로 만든다.
        assertEquals(FinalGapResolver.resolve(stored, null).pointGapDistances, restored.pointGapDistances)
    }

    @Test
    fun `저장된 출처가 NONE이면 빈 gapSplits와 null이다`() {
        val tracking = ReportTracks.tracking(route, gapSplits = emptyList())

        val restored = FinalGapResolver.restore(tracking, GapSource.NONE)

        assertEquals(GapSource.NONE, restored.gapSource)
        assertTrue(restored.gapSplits.isEmpty())
        assertNull(restored.pointGapDistances)
    }

    @Test
    fun `저장된 출처가 없으면 저장된 gapSplits로 DEVICE나 NONE을 정한다`() {
        val withSplits = ReportTracks.tracking(route, gapSplits = deviceGapSplits)
        val empty = ReportTracks.tracking(route, gapSplits = emptyList())

        assertEquals(FinalGapResolver.resolve(withSplits, null), FinalGapResolver.restore(withSplits, null))
        assertEquals(GapSource.NONE, FinalGapResolver.restore(empty, null).gapSource)
    }

    @Test
    fun `009 report 코드에는 GAP 식을 따로 두지 않는다`() {
        val sources =
            File("src/main/kotlin/com/learnrun/core/domain/report")
                .walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .toList()
        assertTrue(sources.isNotEmpty())
        // Minetti 다항식 계수와 경사 상한을 009 안에 다시 쓰지 않는다.
        val forbidden = listOf("155.4", "30.4", "43.3", "46.3", "19.5", "0.25", "Minetti", "GradeAdjustedPace")
        sources.forEach { file ->
            val text = file.readText()
            forbidden.forEach { token -> assertTrue(token !in text, "${file.name}에 GAP 식 흔적 $token") }
        }
    }
}
