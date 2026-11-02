package com.learnrun.core.domain.report.chart

import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.chart.ChartRuns.START
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.math.abs
import kotlin.math.sin

// T061: 지표 그래프 데이터(FR-022~FR-026, data-model 2절, research 4절). SC-007 띠 시작·끝 일치.
class ChartSeriesBuilderTest {
    private fun at(second: Long): Instant = START.plusSeconds(second)

    private fun tracking(
        legs: List<Leg>,
        build: Tracking.() -> Tracking = { this },
    ): Tracking = ReportTracks.tracking(ReportTracks.route(START, legs)).build()

    private fun flatProfile(totalMeters: Double): ElevationProfile =
        ElevationProfile(
            dataset = "copernicus-glo30",
            points = (0..(totalMeters / 10).toInt() + 1).map { ElevationPoint(it * 10.0, 50.0) },
            fetchedAt = ReportGoldenSamples.CLOCK_INSTANT,
        )

    // 2시간, 페이스가 조금씩 흔들리는 1Hz 기록. 심박 1Hz, 케이던스 5초.
    private fun twoHours(): Tracking {
        val legs = (0 until 720).map { Leg(10, 380.0 + 30 * sin(it / 7.0)) }
        return tracking(legs) {
            copy(
                heartRateSamples = ChartRuns.heartRates(0, 7_200, bpm = { 140 + (it % 37).toInt() }),
                cadenceSamples =
                    (0 until 1_440).map {
                        CadenceSample(it, at(it * 5L), 170.0 + it % 11, CadenceSource.PHONE)
                    },
            )
        }
    }

    // 평활화

    @Test
    fun `페이스는 5초 이동 평균으로 짧은 변화를 보존한다`() {
        // 0~30초 360초/km, 30~60초 300초/km.
        val data = ChartSeriesBuilder.build(ChartRuns.run(tracking(listOf(Leg(30, 360.0), Leg(30, 300.0)))))
        val raw = data.series.getValue(Metric.PACE).raw

        // 첫 점은 앞 점이 없어 값이 없다.
        assertEquals(at(1), raw.first().at)
        assertEquals(360.0, raw.single { it.at == at(5) }.value, 1e-6)
        assertEquals(360.0, raw.single { it.at == at(30) }.value, 1e-6)
        // 32초: 28~30초 3칸은 360, 31~32초 2칸은 300. 5초 이동 시간 ÷ 거리.
        val expected = 5_000.0 / (3 * 1_000.0 / 360 + 2 * 1_000.0 / 300)
        assertEquals(expected, raw.single { it.at == at(32) }.value, 1e-6)
        assertEquals(300.0, raw.single { it.at == at(35) }.value, 1e-6)
    }

    @Test
    fun `5초 가속의 최고 변화와 복귀를 10초 평균보다 선명하게 보존한다`() {
        val run = ChartRuns.run(tracking(listOf(Leg(30, 360.0), Leg(5, 300.0), Leg(30, 360.0))))
        val current = ChartSeriesBuilder.build(run).series.getValue(Metric.PACE)
        val previous = ChartSeriesBuilder.build(run, rules = ReportRules(paceSmoothingMs = 10_000)).series.getValue(Metric.PACE)
        assertEquals(300.0, current.raw.single { it.at == at(35) }.value, 1e-6)
        assertTrue(current.raw.single { it.at == at(35) }.value < previous.raw.single { it.at == at(35) }.value)
        assertEquals(360.0, current.raw.single { it.at == at(40) }.value, 1e-6)
        assertEquals(360.0, current.raw.single { it.at == at(30) }.value, 1e-6)
    }

    @Test
    fun `평활화 구간은 규칙 값을 따른다`() {
        val run = ChartRuns.run(tracking(listOf(Leg(30, 360.0), Leg(30, 300.0))))

        val data = ChartSeriesBuilder.build(run, rules = ReportRules(paceSmoothingMs = 2_000))

        assertEquals(
            300.0,
            data.series
                .getValue(Metric.PACE)
                .raw
                .single { it.at == at(32) }
                .value,
            1e-6,
        )
    }

    @Test
    fun `일시정지 중에는 페이스 값을 만들지 않는다`() {
        val run =
            ChartRuns.run(
                tracking(listOf(Leg(60, 360.0), Leg(30, null), Leg(60, 360.0))) {
                    copy(pauses = listOf(ReportTracks.pause(START, 60, 90, PauseKind.AUTO)))
                },
            )

        val raw =
            ChartSeriesBuilder
                .build(run)
                .series
                .getValue(Metric.PACE)
                .raw

        assertTrue(raw.none { it.at > at(60) && it.at <= at(90) })
        raw.forEach { assertEquals(360.0, it.value, 1e-6) }
    }

    @Test
    fun `일시정지·멈춤 구간은 위치 지표의 값 없는 구간이라 커서 값이 없다`() {
        // 0~60초 달림, 60~90초 일시정지, 90~150초 달림, 150~180초 STOPPED_EXCLUDED, 180~240초 달림.
        val run =
            ChartRuns.run(
                tracking(listOf(Leg(60, 360.0), Leg(30, null), Leg(60, 360.0), Leg(30, null), Leg(60, 360.0))) {
                    copy(
                        pauses = listOf(ReportTracks.pause(START, 60, 90, PauseKind.MANUAL)),
                        segments = listOf(ReportTracks.segment(0, START, TrackSegmentKind.STOPPED_EXCLUDED, 150, 180)),
                    )
                },
            )

        val data = ChartSeriesBuilder.build(run, elevationProfile = flatProfile(2_000.0))

        val stops = listOf(TimeRange(at(60), at(90)), TimeRange(at(150), at(180)))
        listOf(Metric.PACE, Metric.GAP, Metric.ELEVATION).forEach { metric ->
            assertEquals(stops, data.series.getValue(metric).gaps, "$metric")
        }
        listOf(Metric.PACE, Metric.GAP).forEach { metric ->
            val series = data.series.getValue(metric)
            assertNull(series.valueAt(at(75)), "$metric")
            assertNull(series.valueAt(at(165)), "$metric")
            assertEquals(at(60), series.valueAt(at(60))!!.at, "$metric")
            assertEquals(at(91), series.valueAt(at(91))!!.at, "$metric")
        }
    }

    // 점 줄이기와 커서

    @Test
    fun `긴 기록은 지표마다 600점 이하로 줄이고 원본은 그대로 둔다`() {
        val data = ChartSeriesBuilder.build(ChartRuns.run(twoHours()), elevationProfile = flatProfile(20_000.0))

        listOf(Metric.PACE, Metric.GAP, Metric.CADENCE, Metric.ELEVATION, Metric.HEART_RATE).forEach { metric ->
            val series = data.series.getValue(metric)
            assertTrue(series.display.size <= 600, "$metric display ${series.display.size}")
            assertTrue(series.raw.size > 600, "$metric raw ${series.raw.size}")
            // 줄인 점은 원본 점 중에서 고르고 양 끝을 남긴다.
            assertTrue(series.raw.containsAll(series.display), "$metric")
            assertEquals(series.raw.first(), series.display.first())
            assertEquals(series.raw.last(), series.display.last())
        }
        assertEquals(
            7_200,
            data.series
                .getValue(Metric.HEART_RATE)
                .raw.size,
        )
        assertEquals(
            7_200,
            data.series
                .getValue(Metric.PACE)
                .raw.size,
        )
    }

    @Test
    fun `점 수 상한은 규칙 값을 따르고 짧은 기록은 줄이지 않는다`() {
        val run = ChartRuns.run(twoHours())

        assertTrue(
            ChartSeriesBuilder
                .build(run, rules = ReportRules(chartMaxPoints = 100))
                .series.values
                .all { it.display.size <= 100 },
        )
        val short = ChartSeriesBuilder.build(ChartRuns.run(tracking(listOf(Leg(300, 360.0)))))
        val pace = short.series.getValue(Metric.PACE)
        assertEquals(pace.raw, pace.display)
    }

    @Test
    fun `커서 값은 줄인 점이 아니라 원본에서 가장 가까운 점이다`() {
        val data = ChartSeriesBuilder.build(ChartRuns.run(twoHours()))

        data.series.values.forEach { series ->
            listOf(0L, 1_200_000L, 1_200_400L, 1_200_600L, 3_333_333L, 7_199_999L, 7_205_000L).forEach { offset ->
                val cursor = START.plusMillis(offset)
                val expected = series.raw.minBy { abs(it.at.toEpochMilli() - cursor.toEpochMilli()) }
                val found = series.valueAt(cursor)
                assertNotNull(found)
                assertEquals(
                    abs(expected.at.toEpochMilli() - cursor.toEpochMilli()),
                    abs(found!!.at.toEpochMilli() - cursor.toEpochMilli()),
                )
                assertTrue(found in series.raw)
            }
            // 가장 가까운 원본 점이 SAMPLE_GAP_MS보다 멀면 값이 없다.
            assertNull(series.valueAt(START.plusMillis(9_000_000L)))
        }
        // 20분 지점 심박은 원본 1,200초 값이다.
        assertEquals(
            140.0 + 1_200 % 37,
            data.series
                .getValue(Metric.HEART_RATE)
                .valueAt(at(1_200))!!
                .value,
        )
    }

    @Test
    fun `값 없는 구간 안의 커서는 값이 없다`() {
        val run =
            ChartRuns.run(
                tracking(listOf(Leg(600, 360.0))) {
                    copy(heartRateSamples = ChartRuns.heartRates(0, 600, skip = (300L until 360L).toSet()))
                },
            )

        val heart = ChartSeriesBuilder.build(run).series.getValue(Metric.HEART_RATE)

        assertNull(heart.valueAt(at(330)))
        assertEquals(at(299), heart.valueAt(at(299))!!.at)
    }

    @Test
    fun `가장 가까운 원본 점이 SAMPLE_GAP_MS보다 멀면 커서 값이 없다`() {
        val series = Series(Metric.CADENCE, emptyList(), listOf(ChartPoint(at(0), 170.0), ChartPoint(at(60), 172.0)), emptyList())

        assertEquals(at(0), series.valueAt(at(10))!!.at)
        assertNull(series.valueAt(at(30)))
        assertEquals(at(60), series.valueAt(at(50))!!.at)
        assertNull(series.valueAt(at(71)))
    }

    @Test
    fun `값 없는 구간이 여러 개여도 커서가 든 구간을 찾는다`() {
        val raw = (0L..100L).map { ChartPoint(at(it), it.toDouble()) }
        val gaps = (0L until 10L).map { TimeRange(at(it * 10 + 2), at(it * 10 + 5)) }
        val series = Series(Metric.CADENCE, raw, raw, gaps)

        (0L..100L).forEach { second ->
            val inside = second % 10 in 3L..4L
            assertEquals(inside, series.valueAt(at(second)) == null, "$second")
        }
    }

    // 심박

    @Test
    fun `심박은 신뢰 샘플만 쓰고 워치가 없으면 심박 그래프가 없다`() {
        val withWatch =
            ChartRuns.run(
                tracking(listOf(Leg(120, 360.0))) {
                    copy(heartRateSamples = ChartRuns.heartRates(0, 120, bpm = { 150 }, untrusted = setOf(10L, 11L, 12L)))
                },
            )
        val heart = ChartSeriesBuilder.build(withWatch).series.getValue(Metric.HEART_RATE)

        assertEquals(117, heart.raw.size)
        assertTrue(heart.raw.none { it.at in listOf(at(10), at(11), at(12)) })

        val phoneOnly = ChartSeriesBuilder.build(ChartRuns.run(tracking(listOf(Leg(120, 360.0)))))
        assertFalse(Metric.HEART_RATE in phoneOnly.series)
    }

    // 값 없는 구간

    @Test
    fun `SIGNAL_LOST·APP_GAP과 심박 끊김은 값 없는 구간이다`() {
        val run =
            ChartRuns.run(
                tracking(listOf(Leg(600, 360.0))) {
                    copy(
                        segments =
                            listOf(
                                ReportTracks.segment(0, START, TrackSegmentKind.SIGNAL_LOST, 100, 130),
                                ReportTracks.segment(1, START, TrackSegmentKind.APP_GAP, 200, 260),
                                ReportTracks.segment(2, START, TrackSegmentKind.HEADWIND, 400, 500),
                            ),
                        heartRateSamples = ChartRuns.heartRates(0, 600, skip = (300L until 360L).toSet()),
                    )
                },
            )

        val data = ChartSeriesBuilder.build(run, elevationProfile = flatProfile(2_000.0))

        val positionGaps = listOf(TimeRange(at(100), at(130)), TimeRange(at(200), at(260)))
        listOf(Metric.PACE, Metric.ELEVATION).forEach { metric ->
            val series = data.series.getValue(metric)
            assertEquals(positionGaps, series.gaps, "$metric")
            positionGaps.forEach { gap -> assertTrue(series.raw.none { it.at > gap.start && it.at < gap.end }, "$metric") }
        }
        // 심박은 앞뒤 샘플 사이가 비었다.
        assertEquals(listOf(TimeRange(at(299), at(360))), data.series.getValue(Metric.HEART_RATE).gaps)
    }

    @Test
    fun `위치를 못 받은 긴 점 사이도 값 없는 구간이다`() {
        val run = ChartRuns.run(tracking(listOf(Leg(60, 360.0), Leg(30, 360.0, emitPoints = false), Leg(60, 360.0))))

        val pace = ChartSeriesBuilder.build(run).series.getValue(Metric.PACE)

        assertEquals(listOf(TimeRange(at(60), at(90))), pace.gaps)
        // 끊긴 뒤 평활 창은 새로 시작한다.
        assertEquals(360.0, pace.raw.single { it.at == at(91) }.value, 1e-6)
    }

    @Test
    fun `값 없는 지표는 빠지고 시간축은 모든 지표가 같이 쓴다`() {
        val run = ChartRuns.run(tracking(listOf(Leg(300, 360.0))))

        val data = ChartSeriesBuilder.build(run)

        // 고도 프로필이 없으면 고도는 "없음", 006 gapSplits도 없으면 GAP도 없다.
        assertEquals(setOf(Metric.PACE), data.series.keys)
        assertEquals(TimeRange(START, at(300)), data.timeAxis)
    }

    // 고도·GAP

    @Test
    fun `고도는 DEM 프로필을 누적 거리로 보간해 경로 점 시각에 놓는다`() {
        // 360초/km라 1초에 1000/360m. 고도는 거리 10m마다 1m씩 오른다.
        val profile =
            ElevationProfile("copernicus-glo30", (0..100).map { ElevationPoint(it * 10.0, 100.0 + it) }, ReportGoldenSamples.CLOCK_INSTANT)
        val run = ChartRuns.run(tracking(listOf(Leg(300, 360.0))))

        val elevation = ChartSeriesBuilder.build(run, elevationProfile = profile).series.getValue(Metric.ELEVATION)

        assertEquals(at(0), elevation.raw.first().at)
        assertEquals(100.0 + 36 * (1_000.0 / 360) / 10, elevation.raw.single { it.at == at(36) }.value, 1e-6)
    }

    @Test
    fun `GAP은 DEM 고도로 만든 점 사이 GAP 거리로 같은 평활화를 한다`() {
        val run = ChartRuns.run(tracking(listOf(Leg(600, 360.0))))

        val flat = ChartSeriesBuilder.build(run, elevationProfile = flatProfile(2_000.0)).series.getValue(Metric.GAP)
        flat.raw.forEach { assertEquals(360.0, it.value, 1e-6) }

        val uphill =
            ElevationProfile(
                "copernicus-glo30",
                (0..200).map { ElevationPoint(it * 10.0, 100.0 + it * 0.5) },
                ReportGoldenSamples.CLOCK_INSTANT,
            )
        val gap = ChartSeriesBuilder.build(run, elevationProfile = uphill).series.getValue(Metric.GAP)
        // 오르막이라 GAP 페이스가 원 페이스보다 빠르다.
        assertTrue(gap.raw.last().value < 360.0, "${gap.raw.last().value}")
    }

    // 띠(SC-007)

    @Test
    fun `띠 시작·끝은 기록의 구간 목록과 같다`() {
        val run =
            ChartRuns.run(
                tracking(listOf(Leg(1_800, 360.0), Leg(30, null), Leg(600, 360.0))) {
                    copy(
                        pauses = listOf(ReportTracks.pause(START, 1_800, 1_830, PauseKind.AUTO)),
                        segments =
                            listOf(
                                ReportTracks.segment(0, START, TrackSegmentKind.HEADWIND, 1_380, 1_500),
                                ReportTracks.segment(1, START, TrackSegmentKind.STOPPED_EXCLUDED, 2_000, 2_030),
                                ReportTracks.segment(2, START, TrackSegmentKind.SIGNAL_LOST, 2_100, 2_110),
                            ),
                        fatigueSignals =
                            listOf(
                                ChartRuns.fatigue(FatigueSignalKind.DRIFT, 600, 700, 1),
                                ChartRuns.fatigue(FatigueSignalKind.FATIGUE, 900, 1_000, 2),
                                ChartRuns.fatigue(FatigueSignalKind.FATIGUE, 1_200, null, 3),
                            ),
                    )
                },
            )

        val bands = ChartSeriesBuilder.build(run).bands

        val end = at(2_430)
        assertEquals(TimeRange(START, end), ChartSeriesBuilder.build(run).timeAxis)
        assertEquals(
            listOf(Band(BandKind.TARGET_RANGE, START, end, ValueRange(360.0, 420.0))),
            bands.filter {
                it.kind ==
                    BandKind.TARGET_RANGE
            },
        )
        // 360초/km라 1km는 360초에 닿는다.
        val firstKm = bands.single { it.kind == BandKind.FIRST_KM }
        assertEquals(START, firstKm.start)
        assertTrue(abs(firstKm.end.toEpochMilli() - at(360).toEpochMilli()) <= 1, "${firstKm.end}")
        // 피로는 첫 FATIGUE 신호부터 끝까지. DRIFT는 보지 않는다.
        assertEquals(listOf(Band(BandKind.AFTER_FATIGUE, at(900), end)), bands.filter { it.kind == BandKind.AFTER_FATIGUE })
        assertEquals(listOf(Band(BandKind.HEADWIND, at(1_380), at(1_500))), bands.filter { it.kind == BandKind.HEADWIND })
        assertEquals(
            listOf(Band(BandKind.PAUSE, at(1_800), at(1_830)), Band(BandKind.PAUSE, at(2_000), at(2_030))),
            bands.filter { it.kind == BandKind.PAUSE },
        )
        assertTrue(bands.none { it.kind == BandKind.FAST || it.kind == BandKind.RECOVERY })
        // 시간 순이다.
        assertEquals(bands.sortedBy { it.start }, bands)
    }

    @Test
    fun `인터벌은 빠른·회복 구간 띠를 더하고 전체 목표 페이스 띠는 없다`() {
        val intervals =
            listOf(
                ChartRuns.interval(0, IntervalKind.WARMUP, 0, 300),
                ChartRuns.interval(1, IntervalKind.FAST, 300, 360),
                ChartRuns.interval(2, IntervalKind.RECOVERY, 360, 480),
                ChartRuns.interval(3, IntervalKind.FAST, 480, 540),
                ChartRuns.interval(4, IntervalKind.RECOVERY, 540, null),
                ChartRuns.interval(5, IntervalKind.FAST, null, null),
                ChartRuns.interval(6, IntervalKind.COOLDOWN, null, null),
            )
        val run = ChartRuns.run(tracking(listOf(Leg(600, 360.0))) { copy(intervals = intervals) }, kind = RunKind.INTERVAL)

        val bands = ChartSeriesBuilder.build(run).bands

        assertEquals(
            listOf(
                Band(BandKind.FAST, at(300), at(360)),
                Band(BandKind.RECOVERY, at(360), at(480)),
                Band(BandKind.FAST, at(480), at(540)),
                // 끝나지 않은 구간은 기록 끝까지다.
                Band(BandKind.RECOVERY, at(540), at(600)),
            ),
            bands.filter { it.kind == BandKind.FAST || it.kind == BandKind.RECOVERY },
        )
        assertTrue(bands.none { it.kind == BandKind.TARGET_RANGE })
    }

    @Test
    fun `피로 신호와 인터벌은 인자로 바꿔 줄 수 있다`() {
        val run = ChartRuns.run(tracking(listOf(Leg(600, 360.0))))

        val bands =
            ChartSeriesBuilder
                .build(
                    run,
                    fatigue = listOf(ChartRuns.fatigue(FatigueSignalKind.FATIGUE, 450, null, 1)),
                    intervals = listOf(ChartRuns.interval(1, IntervalKind.FAST, 60, 120)),
                ).bands

        assertEquals(Band(BandKind.AFTER_FATIGUE, at(450), at(600)), bands.single { it.kind == BandKind.AFTER_FATIGUE })
        assertEquals(Band(BandKind.FAST, at(60), at(120)), bands.single { it.kind == BandKind.FAST })
    }

    @Test
    fun `1km를 못 채운 기록과 목표 페이스가 없는 측정은 해당 띠가 없다`() {
        val run = ChartRuns.run(tracking(listOf(Leg(300, 360.0))), kind = RunKind.ASSESSMENT)

        val bands = ChartSeriesBuilder.build(run).bands

        assertTrue(bands.isEmpty(), "$bands")
    }
}
