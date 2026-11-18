package com.learnrun.core.domain.report

import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.judge.InRangeRatioCalculator
import com.learnrun.core.domain.report.judge.JudgementWindowRules
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.fixtures.report.ReportGoldenSample
import com.learnrun.core.fixtures.report.ReportGoldenSampleId
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.math.BigDecimal
import java.math.RoundingMode

// T017: 손계산 표본 G01~G10(quickstart SC-002). 비율·변동계수는 소수 넷째 자리까지 같아야 한다.
class ReportGoldenSampleTest {
    // G01~G10은 1분 창을 손으로 센 표본이라 출발 구간 제외·이동 평균·깊이 가드 없이(RAW) 계산 경로만 본다.
    // 2026-11-04 판정 규칙(FR-001·FR-003)은 ReportJudgementEngineTest의 처짐·꺾임 표본이 본다.
    private val engine = ReportJudgementEngine(ReportGoldenSamples.clock(), ReportRules(judgementWindow = JudgementWindowRules.RAW))

    private fun evaluate(sample: ReportGoldenSample) =
        engine.evaluate(sample.start(), TrackingResult(sample.tracking), fatigue = null, elevation = null)

    private fun fourDigits(value: Double?): Double? = value?.let { BigDecimal(it).setScale(4, RoundingMode.HALF_UP).toDouble() }

    @ParameterizedTest
    @EnumSource(ReportGoldenSampleId::class)
    fun `손계산 값과 같다`(id: ReportGoldenSampleId) {
        val sample = ReportGoldenSamples.of(id)
        val expected = sample.expected

        val result = evaluate(sample)

        assertEquals(expected.inRangeTimeRatio, fourDigits(result.inRangeTimeRatio), "$id inRangeTimeRatio")
        if (sample.splitPaceCvChecked) assertEquals(expected.splitPaceCv, fourDigits(result.splitPaceCv), "$id splitPaceCv")
        assertEquals(expected.passed, result.passed, "$id passed")
        assertEquals(expected.displayPercent, result.inRangeTimeRatio?.let(InRangeRatioCalculator::displayPercent), "$id displayPercent")
        assertEquals(expected.targetDistanceMovingMs, result.targetDistanceMeasurement?.movingMs, "$id targetDistanceMovingMs")
        expected.gapSource?.let { assertEquals(it, result.gapSource, "$id gapSource") }
        assertNull(result.judgementSkippedReason, "$id judgementSkippedReason")
        assertNull(result.elevationProfile, "$id elevationProfile")
    }

    @Test
    fun `G05는 분자 분모가 835초 1200초다`() {
        val result = evaluate(ReportGoldenSamples.of(ReportGoldenSampleId.G05_BOUNDARY_696))

        assertEquals(835_000L, result.inRangeMs)
        assertEquals(1_200_000L, result.judgedMs)
    }

    @Test
    fun `G08은 일시정지 멈춤 끊김을 판정 시간에서 뺀다`() {
        val result = evaluate(ReportGoldenSamples.of(ReportGoldenSampleId.G08_PAUSES))

        assertEquals(1_600_000L, result.judgedMs)
        // 빠른 360초도 범위 안이다(빠른 쪽 경계는 판정에 쓰지 않음). 고칠 점용으로는 따로 센다.
        assertEquals(1_600_000L, result.inRangeMs)
        assertEquals(360_000L, result.fastOutMs)
        assertEquals(0L, result.slowOutMs)
    }

    @Test
    fun `G09는 006 gapSplits를 그대로 쓰고 기기 고도도 없으면 원 페이스로 NONE이다`() {
        val sample = ReportGoldenSamples.of(ReportGoldenSampleId.G09_NO_DEM)
        val device = evaluate(sample)
        val none = evaluate(sample.copy(tracking = ReportGoldenSamples.noDemTrack(deviceAltitude = false)))

        assertEquals(GapSource.DEVICE, device.gapSource)
        assertEquals(GapSource.NONE, none.gapSource)
        assertEquals(0.8, fourDigits(none.inRangeTimeRatio))
        assertEquals(true, none.passed)
        // GAP 구간도 원 구간도 없어 변동계수를 낼 수 없다.
        assertNull(none.splitPaceCv)
        assertNull(none.elevationProfile)
    }

    @Test
    fun `G10은 짧아도 004 목표를 채워 정상 판정한다`() {
        val sample = ReportGoldenSamples.of(ReportGoldenSampleId.G10_SHORT_400M)

        val result = evaluate(sample)

        assertEquals(400.0, sample.tracking.distanceMeters, 1e-6)
        assertEquals(160_000L, sample.tracking.movingMs)
        assertEquals(0.75, result.inRangeTimeRatio!!, 1e-9)
    }

    @Test
    fun `같은 입력이면 같은 결과다`() {
        ReportGoldenSamples.all.forEach { sample ->
            assertEquals(evaluate(sample), evaluate(sample), "${sample.id}")
        }
    }
}
