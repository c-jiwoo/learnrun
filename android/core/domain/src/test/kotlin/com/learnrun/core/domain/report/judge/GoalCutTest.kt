package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.coaching.RecommendationReason
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.core.fixtures.report.ReportGoldenSamples.IN
import com.learnrun.core.fixtures.report.ReportGoldenSamples.RUN_START
import com.learnrun.core.fixtures.report.ReportStarts
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

// T245: 자동 종료를 끄고 목표 뒤에 더 달린 기록은 코칭 값을 목표 시점까지로 자른다(009 FR-003, 2026-11-17 S15P31E104-690).
class GoalCutTest {
    // 같은 페이스로 12분 달린 경로. 6분에 목표를 채웠으면 경로 거리의 절반이 목표 시점까지다.
    private val route = ReportTracks.route(RUN_START, List(12) { Leg(60, IN) }, 100.0)
    private val goalAt = RUN_START.plusSeconds(6 * 60)

    // 목표 전 두 구간은 고르고, 목표 뒤 정리 달리기 두 구간은 크게 느리다.
    private val splits =
        listOf(
            Split(0, 1_000.0, 420_000, 420.0),
            Split(1, 1_000.0, 422_000, 422.0),
            Split(2, 1_000.0, 600_000, 600.0),
            Split(3, 1_000.0, 640_000, 640.0),
        )

    private fun signal(
        kind: FatigueSignalKind,
        startedSecond: Long,
    ) = FatigueSignal(
        id = Id(UUID.nameUUIDFromBytes("$kind-$startedSecond".toByteArray())),
        kind = kind,
        startedAt = RUN_START.plusSeconds(startedSecond),
        endedAt = null,
        causes = listOf("CADENCE_DROP"),
        evidence = emptyMap(),
        sensitive = false,
        spoken = true,
        ruleVersion = "fatigue-1.0.0",
    )

    // 자동 종료를 끈 러닝: 목표 뒤 6분을 더 달리고 사용자가 끝냈다. 목표 뒤 9분에 피로 신호가 났다.
    private val continued: Tracking =
        ReportTracks
            .tracking(route, gapSplits = splits)
            .copy(
                splits = splits,
                completed = true,
                goalCompletedAt = goalAt,
                trackingEndReason = TrackingEndReason.USER,
                fatigueSignals = listOf(signal(FatigueSignalKind.FATIGUE, 9 * 60)),
            )

    @Test
    fun `목표 뒤 30초 넘게 더 달린 GOAL 아닌 기록만 자른다`() {
        assertNotNull(GoalCut.of(continued))
        assertNull(GoalCut.of(continued.copy(trackingEndReason = TrackingEndReason.GOAL)))
        assertNull(GoalCut.of(continued.copy(goalCompletedAt = null)))
        // 끝내기 직전에 목표가 확정된 러닝(종료가 완료 30초 안)은 그대로다.
        assertNull(GoalCut.of(continued.copy(goalCompletedAt = continued.endedAt!!.minusSeconds(30))))
    }

    @Test
    fun `목표 시점까지 경로 비율로 완료 지점 안에서 끝난 구간과 그 전 피로 신호만 남긴다`() {
        val early = signal(FatigueSignalKind.OVERLOAD, 3 * 60)
        val cut = GoalCut.of(continued.copy(fatigueSignals = listOf(early) + continued.fatigueSignals))!!

        assertEquals(0.5, cut.routeShare, 0.01)
        assertEquals(splits.take(2), cut.splits(splits))
        assertEquals(listOf(early), cut.signals(continued.fatigueSignals + early))
    }

    @Test
    fun `자동 종료를 끈 기록은 구간 변동과 추천을 목표 시점까지로 계산하고 켜진 기록은 그대로다`() {
        val engine = ReportJudgementEngine(ReportGoldenSamples.clock(), ReportRules())

        fun evaluate(tracking: Tracking) =
            engine.evaluate(
                ReportStarts.start(RunKind.CHALLENGE, Axis.DISTANCE),
                TrackingResult(tracking),
                fatigue = null,
                elevation = null,
            )

        val off = evaluate(continued)
        val whole = evaluate(continued.copy(trackingEndReason = TrackingEndReason.GOAL))

        // 목표 전 두 구간(420·422초)만 보면 거의 고르다. 전체로 보면 정리 달리기 때문에 크게 흔들린다.
        assertTrue(off.splitPaceCv!! < 0.01, "cv=${off.splitPaceCv}")
        assertTrue(whole.splitPaceCv!! > 0.1, "cv=${whole.splitPaceCv}")
        // 목표 뒤 피로 신호는 추천을 막지 않는다.
        assertFalse(
            off.recommendation!!
                .reason
                .orEmpty()
                .contains(RecommendationReason.FATIGUE_SIGNAL.name),
        )
        assertTrue(
            whole.recommendation!!
                .reason
                .orEmpty()
                .contains(RecommendationReason.FATIGUE_SIGNAL.name),
        )
        assertNotEquals(RecommendationKind.NONE, off.recommendation!!.kind)
        // 통과 판정 구간과 칼로리는 자르기와 상관없다.
        assertEquals(whole.inRangeTimeRatio, off.inRangeTimeRatio)
        assertEquals(whole.calories, off.calories)
    }
}
