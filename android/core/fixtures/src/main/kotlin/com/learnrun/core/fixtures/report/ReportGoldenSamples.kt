package com.learnrun.core.fixtures.report

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.report.ReportTracks.Leg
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

/** 손으로 계산한 기대값. null 필드는 기대값 자체가 null이다. */
data class ReportGoldenExpectation(
    val inRangeTimeRatio: Double?,
    val splitPaceCv: Double?,
    val passed: Boolean?,
    // 화면 "목표 페이스를 지킨 시간 N%"의 N(내림).
    val displayPercent: Int?,
    val targetDistanceMovingMs: Long? = null,
    // 고칠 점 선택기(T057) 결과. 008 힌트가 없는 표본이라 변동계수 → 범위 밖 시간(10%) 순으로 손계산했다.
    val improvementKind: ImprovementKind? = null,
    val gapSource: GapSource? = null,
)

/**
 * 표본 하나. [tracking]은 [ReportTracks]로 만든 1Hz 경로이고 DEM은 없다(`Unavailable`).
 * [splitPaceCvChecked]가 false면 변동계수를 비교하지 않는다(quickstart 표의 "-"·"구간 값대로").
 */
data class ReportGoldenSample(
    val id: ReportGoldenSampleId,
    val kind: RunKind,
    val summary: String,
    val expected: ReportGoldenExpectation,
    val splitPaceCvChecked: Boolean,
    val tracking: Tracking,
    val axis: Axis = Axis.DISTANCE,
    val targetPace: PaceRange = ReportGoldenSamples.DEFAULT_TARGET_PACE,
) {
    fun start(): RunStartSnapshot = ReportStarts.start(kind = kind, axis = axis, targetPace = targetPace)
}

/**
 * 009 손계산 표본 G01~G10(quickstart, SC-002). 비율·변동계수는 소수 넷째 자리까지 비교한다.
 * 모든 표본은 seed [SEED], clock [CLOCK_INSTANT], [ZONE], 목표 페이스 [DEFAULT_TARGET_PACE]를 기본으로 한다.
 *
 * 경로는 경선을 따라 북쪽으로만 가는 1Hz 점이라 1분 창 페이스가 각 토막([Leg]) 페이스와 같다.
 * 범위 안 페이스는 390초/km, 빠름은 330초/km, 느림은 450초/km로 두어 경계(360·420)에서 떨어뜨렸다.
 * 시작 조건은 [ReportGoldenSample.start]로 만든다(RECORD 표본은 5km 31:00 기록 도전).
 */
object ReportGoldenSamples {
    const val SEED = 9009L
    val CLOCK_INSTANT: Instant = Instant.parse("2026-10-20T06:00:00Z")
    val ZONE: ZoneId = ZoneId.of("Asia/Seoul")
    val DEFAULT_TARGET_PACE = PaceRange(fastSecPerKm = 360.0, slowSecPerKm = 420.0)

    // RECORD 표본의 목표 거리와 기록 도전 목표 기록(G06·G07: 5km 31:00).
    const val RECORD_DISTANCE_METERS = 5_000.0
    const val RECORD_TARGET_TIME_MS = 1_860_000L

    const val IN = 390.0
    const val FAST = 330.0
    const val SLOW = 450.0

    // 달리기 시작 시각. 판정 시각(clock)보다 한 시간 앞이다.
    val RUN_START: Instant = CLOCK_INSTANT.minusSeconds(3_600)

    fun clock(): FixedClock = FixedClock(CLOCK_INSTANT, ZONE)

    /** 1분짜리 토막을 페이스 순서대로 잇는다. */
    private fun minutes(vararg paces: Double): List<Leg> = paces.map { Leg(60, it) }

    private fun paces(
        count: Int,
        pace: Double,
    ): DoubleArray = DoubleArray(count) { pace }

    private fun track(
        legs: List<Leg>,
        pauses: List<Pause> = emptyList(),
        segments: List<TrackSegment> = emptyList(),
        gapSplits: List<Split> = emptyList(),
        baseAltitude: Double? = 100.0,
    ): Tracking {
        val route = ReportTracks.route(RUN_START, legs, baseAltitude)
        // 골든 샘플은 모두 그 러닝의 목표 양을 채운 기록이다. 009 통과는 목표 양 완료를 전제로 한다(FR-003, report-1.2.0).
        return ReportTracks.tracking(route, pauses, segments, gapSplits).copy(completed = true)
    }

    private fun fullSplits(vararg paces: Double): List<Split> =
        paces.mapIndexed { index, pace -> Split(index, 1_000.0, (pace * 1_000).toLong(), pace) }

    /**
     * G08: 벽시계 0~12분 390초, 12~14분 자동 일시정지(제자리), 14~20분 330초, 20~21분 `STOPPED_EXCLUDED`(제자리),
     * 21~25분 390초, 25분~25분 20초 `SIGNAL_LOST`(점 없음), 그 뒤 4분 40초 390초.
     *
     * 손계산: 창은 이동 시간 기준이라 일시정지·멈춤 동안 시계가 멈추고 창이 끊기지 않는다.
     * 1~12번 창 390(범위 안 720초) → 13~18번 창 330(빠름 360초) → 19~22번 창 390(범위 안 240초) → 끊김(창 경계와 겹쳐 버리는 창 없음)
     * → 23~26번 창 390과 마지막 40초 창 390(범위 안 280초). 판정 1,600초. 빠른 쪽 경계는 판정에 쓰지 않아(FR-001, 2026-11-04)
     * 빠른 360초도 범위 안이라 1,600초 → 1.0000, 화면 100%. 빠른 시간이 22.5%라 고칠 점은 빠름이다.
     * 일시정지(120초)·멈춤(60초)·끊김(20초)을 빼지 않으면 판정 시간이 1,800초로 늘어 값이 달라진다.
     */
    private fun pausesTrack(): Tracking {
        val legs =
            listOf(
                Leg(720, IN),
                Leg(120, null),
                Leg(360, FAST),
                Leg(60, null),
                Leg(240, IN),
                Leg(20, IN, emitPoints = false),
                Leg(280, IN),
            )
        return track(
            legs,
            pauses = listOf(ReportTracks.pause(RUN_START, 720, 840, PauseKind.AUTO)),
            segments =
                listOf(
                    ReportTracks.segment(0, RUN_START, TrackSegmentKind.STOPPED_EXCLUDED, 1_200, 1_260),
                    ReportTracks.segment(1, RUN_START, TrackSegmentKind.SIGNAL_LOST, 1_500, 1_520),
                ),
        )
    }

    /**
     * G09: 평지 20분(창 16개 390초, 4개 450초) → 0.8000. DEM이 없고 006이 기기 고도로 쓴 `gapSplits`(380·400초 + 잔여 구간)가 있다.
     * 평지라 기기 고도 GAP 거리는 원 거리와 같다. 변동계수는 006 `gapSplits`의 완주 구간 380·400초로 계산한다:
     * 평균 390, 모표준편차 10 → 10/390 = 0.025641 → 0.0256. [deviceAltitude]가 false면 기기 고도·gapSplits도 없는 변형이다.
     */
    fun noDemTrack(deviceAltitude: Boolean = true): Tracking =
        track(
            minutes(*paces(16, IN), *paces(4, SLOW)),
            gapSplits =
                if (deviceAltitude) {
                    fullSplits(380.0, 400.0) + Split(2, 994.87, 420_000, 422.17)
                } else {
                    emptyList()
                },
            baseAltitude = if (deviceAltitude) 100.0 else null,
        )

    /**
     * G10: 004 목표 400m를 2분 40초에 채운 짧은 기록. 1·2번 창 390초(307.69m), 마지막 40초 창 433.3초(92.31m, 느림).
     * 범위 안 120초 / 판정 160초 = 0.7500. 1km를 채운 구간이 없어 변동계수는 null.
     */
    private fun shortTrack(): Tracking {
        val tracking = track(minutes(IN, IN) + Leg(40, 1_300.0 / 3))
        return tracking.copy(completed = true, goalCompletedAt = tracking.endedAt)
    }

    /**
     * RECORD 5km 도전. 처음 [reachSeconds]초 남짓은 5km를 [reachSeconds].0005초에 채우는 페이스로 달려
     * 실측 기록이 [reachSeconds] × 1,000ms가 되게 했다(보간 시각을 정수 초에서 0.5ms 띄워 절삭 오차를 피한다).
     * 그 뒤 범위 안 창을 [inWindows]개까지 채우고 느린 창 [slowWindows]개를 더한다.
     */
    private fun recordTrack(
        reachSeconds: Int,
        inWindows: Int,
        slowWindows: Int,
    ): Tracking {
        val pace = (reachSeconds + 0.0005) / 5.0
        val legs = listOf(Leg(inWindows * 60, pace)) + minutes(*paces(slowWindows, SLOW))
        return track(legs).copy(completed = true)
    }

    val all: List<ReportGoldenSample> =
        listOf(
            ReportGoldenSample(
                id = ReportGoldenSampleId.G01_IN_RANGE_88,
                kind = RunKind.MAINTENANCE,
                summary = "1분 창 25개 중 22개 범위 안",
                // 느린 창 3개(180초)를 빼면 22/25 = 0.8800. 느린 시간 12%라 고칠 점은 느림이다.
                expected =
                    ReportGoldenExpectation(
                        0.88,
                        null,
                        true,
                        88,
                        improvementKind = ImprovementKind.SLOW,
                        gapSource = GapSource.NONE,
                    ),
                splitPaceCvChecked = false,
                tracking = track(minutes(SLOW, SLOW, *paces(22, IN), SLOW)),
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G02_IN_RANGE_65,
                kind = RunKind.MAINTENANCE,
                summary = "창 20개 중 13개",
                // 느림 4 + 3 → 13/20 = 0.6500.
                expected =
                    ReportGoldenExpectation(
                        0.65,
                        null,
                        false,
                        65,
                        improvementKind = ImprovementKind.SLOW,
                        gapSource = GapSource.NONE,
                    ),
                splitPaceCvChecked = false,
                tracking = track(minutes(*paces(4, SLOW), *paces(13, IN), *paces(3, SLOW))),
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G03_UNEVEN_SPLITS,
                kind = RunKind.MAINTENANCE,
                summary = "창 25개 중 24개, 1km GAP 330·360·300·370·310초",
                // 24/25 = 0.9600. GAP 구간은 006이 저장한 값으로 둔다: 평균 334, 모분산 3720/5 = 744, √744/334 = 0.081666 → 0.0817.
                expected =
                    ReportGoldenExpectation(
                        0.96,
                        0.0817,
                        true,
                        96,
                        improvementKind = ImprovementKind.VARIATION,
                        gapSource = GapSource.DEVICE,
                    ),
                splitPaceCvChecked = true,
                tracking = track(minutes(*paces(24, IN), SLOW), gapSplits = fullSplits(330.0, 360.0, 300.0, 370.0, 310.0)),
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G04_BOUNDARY_70,
                kind = RunKind.MAINTENANCE,
                summary = "창 20개 중 14개",
                // 14/20 = 0.7000. 경계 값은 통과다. 느린 창 6개라 고칠 점은 느림이다.
                expected =
                    ReportGoldenExpectation(
                        0.70,
                        null,
                        true,
                        70,
                        improvementKind = ImprovementKind.SLOW,
                        gapSource = GapSource.NONE,
                    ),
                splitPaceCvChecked = false,
                tracking = track(minutes(*paces(14, IN), *paces(6, SLOW))),
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G05_BOUNDARY_696,
                kind = RunKind.MAINTENANCE,
                summary = "범위 안 835초 / 판정 1200초",
                // 0~835초 390 → 창 13개 + 55초 창(끊김에서 닫힘), 835~836초 SIGNAL_LOST(버림), 836~1201초 450 → 창 6개 + 5초 창.
                // 835/1200 = 0.695833 → 0.6958, 화면은 내림 69%.
                expected =
                    ReportGoldenExpectation(
                        0.6958,
                        null,
                        false,
                        69,
                        improvementKind = ImprovementKind.SLOW,
                        gapSource = GapSource.NONE,
                    ),
                splitPaceCvChecked = false,
                tracking =
                    track(
                        listOf(Leg(835, IN), Leg(1, IN), Leg(365, SLOW)),
                        segments = listOf(ReportTracks.segment(0, RUN_START, TrackSegmentKind.SIGNAL_LOST, 835, 836)),
                    ),
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G06_RECORD_FAIL,
                kind = RunKind.CHALLENGE,
                summary = "RECORD 5km 31:00 도전, 비율 0.80, 5km 도달 이동 31:20",
                // 376.0001초/km 창 32개 + 느린 창 8개 → 32/40 = 0.8000. 5km 도달 1,880.0005초 → 1,880,000ms > 1,860,000ms라 미통과.
                expected =
                    ReportGoldenExpectation(
                        0.80,
                        null,
                        false,
                        80,
                        targetDistanceMovingMs = 1_880_000L,
                        improvementKind = ImprovementKind.SLOW,
                        gapSource = GapSource.NONE,
                    ),
                splitPaceCvChecked = false,
                tracking = recordTrack(reachSeconds = 1_880, inWindows = 32, slowWindows = 8),
                axis = Axis.RECORD,
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G07_RECORD_PASS,
                kind = RunKind.CHALLENGE,
                summary = "같은 도전, 비율 0.75, 도달 30:50",
                // 370.0001초/km 창 33개 + 느린 창 11개 → 33/44 = 0.7500. 5km 도달 1,850,000ms ≤ 1,860,000ms라 통과.
                expected =
                    ReportGoldenExpectation(
                        0.75,
                        null,
                        true,
                        75,
                        targetDistanceMovingMs = 1_850_000L,
                        improvementKind = ImprovementKind.SLOW,
                        gapSource = GapSource.NONE,
                    ),
                splitPaceCvChecked = false,
                tracking = recordTrack(reachSeconds = 1_850, inWindows = 33, slowWindows = 11),
                axis = Axis.RECORD,
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G08_PAUSES,
                kind = RunKind.MAINTENANCE,
                summary = "12분 자동 일시정지 2분, 20분 STOPPED_EXCLUDED 1분, 25분 SIGNAL_LOST 20초",
                expected =
                    ReportGoldenExpectation(
                        1.0,
                        null,
                        true,
                        100,
                        improvementKind = ImprovementKind.FAST,
                        gapSource = GapSource.NONE,
                    ),
                splitPaceCvChecked = true,
                tracking = pausesTrack(),
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G09_NO_DEM,
                kind = RunKind.MAINTENANCE,
                summary = "DEM Unavailable, 006 기기 고도 gapSplits 있음",
                expected =
                    ReportGoldenExpectation(
                        0.80,
                        0.0256,
                        true,
                        80,
                        improvementKind = ImprovementKind.SLOW,
                        gapSource = GapSource.DEVICE,
                    ),
                splitPaceCvChecked = true,
                tracking = noDemTrack(),
            ),
            ReportGoldenSample(
                id = ReportGoldenSampleId.G10_SHORT_400M,
                kind = RunKind.MAINTENANCE,
                summary = "004 목표 400m 달성, 이동 2:40",
                expected =
                    ReportGoldenExpectation(
                        0.75,
                        null,
                        true,
                        75,
                        improvementKind = ImprovementKind.SLOW,
                        gapSource = GapSource.NONE,
                    ),
                splitPaceCvChecked = true,
                tracking = shortTrack(),
            ),
        )

    fun of(id: ReportGoldenSampleId): ReportGoldenSample = all.first { it.id == id }
}
