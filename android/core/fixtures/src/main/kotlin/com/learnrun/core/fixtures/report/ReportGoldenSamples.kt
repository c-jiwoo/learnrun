package com.learnrun.core.fixtures.report

import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.fixtures.fake.FixedClock
import java.time.Instant
import java.time.ZoneId

/** 손계산 표본 번호(quickstart US1 표). */
enum class ReportGoldenSampleId {
    G01_IN_RANGE_88,
    G02_IN_RANGE_65,
    G03_UNEVEN_SPLITS,
    G04_BOUNDARY_70,
    G05_BOUNDARY_696,
    G06_RECORD_FAIL,
    G07_RECORD_PASS,
    G08_PAUSES,
    G09_NO_DEM,
    G10_SHORT_400M,
}

/** 손으로 계산한 기대값. null 필드는 기대값 자체가 null이다(표본의 [ReportGoldenSample.pending]이 false일 때). */
data class ReportGoldenExpectation(
    val inRangeTimeRatio: Double?,
    val splitPaceCv: Double?,
    val passed: Boolean?,
    // 화면 "목표 페이스로 달린 시간 N%"의 N(내림).
    val displayPercent: Int?,
    val targetDistanceMovingMs: Long? = null,
    val improvementKind: ImprovementKind? = null,
    val gapSource: GapSource? = null,
)

/**
 * 표본 하나. [tracking]은 T017에서 [ReportTracks]로 채운다. 아직 채우지 않은 표본은 null이다.
 * [splitPaceCvChecked]가 false면 변동계수를 비교하지 않는다(quickstart 표의 "-"·"구간 값대로").
 * [pending]이 true면 quickstart 표에 숫자가 없어 T017에서 손계산으로 기대값을 확정해야 한다.
 */
data class ReportGoldenSample(
    val id: ReportGoldenSampleId,
    val kind: RunKind,
    val summary: String,
    val expected: ReportGoldenExpectation,
    val splitPaceCvChecked: Boolean,
    val targetPace: PaceRange = ReportGoldenSamples.DEFAULT_TARGET_PACE,
    val tracking: Tracking? = null,
    val pending: Boolean = false,
)

/**
 * 009 손계산 표본 G01~G10 골격(quickstart, SC-002). 비율·변동계수는 소수 넷째 자리까지 비교한다.
 * 모든 표본은 seed [SEED], clock [CLOCK_INSTANT], [ZONE], 목표 페이스 [DEFAULT_TARGET_PACE]를 기본으로 한다.
 */
object ReportGoldenSamples {
    const val SEED = 9009L
    val CLOCK_INSTANT: Instant = Instant.parse("2026-10-20T06:00:00Z")
    val ZONE: ZoneId = ZoneId.of("Asia/Seoul")
    val DEFAULT_TARGET_PACE = PaceRange(fastSecPerKm = 360.0, slowSecPerKm = 420.0)

    // RECORD 표본의 목표 거리와 기록 도전 목표 기록(G06·G07: 5km 31:00).
    const val RECORD_DISTANCE_METERS = 5_000.0
    const val RECORD_TARGET_TIME_MS = 1_860_000L

    fun clock(): FixedClock = FixedClock(CLOCK_INSTANT, ZONE)

    val all: List<ReportGoldenSample> =
        listOf(
            ReportGoldenSample(
                id = ReportGoldenSampleId.G01_IN_RANGE_88,
                kind = RunKind.MAINTENANCE,
                summary = "1분 창 25개 중 22개 범위 안",
                expected = ReportGoldenExpectation(0.88, null, true, 88),
                splitPaceCvChecked = false,
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G02_IN_RANGE_65,
                kind = RunKind.MAINTENANCE,
                summary = "창 20개 중 13개",
                expected = ReportGoldenExpectation(0.65, null, false, 65),
                splitPaceCvChecked = false,
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G03_UNEVEN_SPLITS,
                kind = RunKind.MAINTENANCE,
                summary = "창 25개 중 24개, 1km GAP 330·360·300·370·310초",
                expected = ReportGoldenExpectation(0.96, 0.0817, true, 96, improvementKind = ImprovementKind.VARIATION),
                splitPaceCvChecked = true,
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G04_BOUNDARY_70,
                kind = RunKind.MAINTENANCE,
                summary = "창 20개 중 14개",
                expected = ReportGoldenExpectation(0.70, null, true, 70),
                splitPaceCvChecked = false,
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G05_BOUNDARY_696,
                kind = RunKind.MAINTENANCE,
                summary = "범위 안 835초 / 판정 1200초",
                expected = ReportGoldenExpectation(0.6958, null, false, 69),
                splitPaceCvChecked = false,
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G06_RECORD_FAIL,
                kind = RunKind.CHALLENGE,
                summary = "RECORD 5km 31:00 도전, 비율 0.80, 5km 도달 이동 31:20",
                expected = ReportGoldenExpectation(0.80, null, false, 80, targetDistanceMovingMs = 1_880_000L),
                splitPaceCvChecked = false,
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G07_RECORD_PASS,
                kind = RunKind.CHALLENGE,
                summary = "같은 도전, 비율 0.75, 도달 30:50",
                expected = ReportGoldenExpectation(0.75, null, true, 75, targetDistanceMovingMs = 1_850_000L),
                splitPaceCvChecked = false,
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G08_PAUSES,
                kind = RunKind.MAINTENANCE,
                summary = "12분 자동 일시정지 2분, 20분 STOPPED_EXCLUDED 1분, 25분 SIGNAL_LOST 20초",
                // 기대 비율은 T017에서 손계산해 채운다.
                expected = ReportGoldenExpectation(null, null, null, null),
                splitPaceCvChecked = false,
                pending = true,
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G09_NO_DEM,
                kind = RunKind.MAINTENANCE,
                summary = "DEM Unavailable, 006 기기 고도 gapSplits 있음",
                expected = ReportGoldenExpectation(null, null, null, null, gapSource = GapSource.DEVICE),
                splitPaceCvChecked = false,
                pending = true,
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G10_SHORT_400M,
                kind = RunKind.MAINTENANCE,
                summary = "004 목표 400m 달성, 이동 2:40",
                expected = ReportGoldenExpectation(null, null, null, null),
                splitPaceCvChecked = true,
                pending = true,
            ),
        )

    fun of(id: ReportGoldenSampleId): ReportGoldenSample = all.first { it.id == id }
}
