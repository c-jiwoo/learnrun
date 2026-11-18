package com.learnrun.core.domain.report.coaching

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.core.fixtures.report.ReportStarts
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.UUID

// T054: 다음 달리기 추천(FR-019·FR-020, SC-004, research 9절).
class RecommendationPolicyTest {
    private val rules = ReportRules()

    private fun signal(kind: FatigueSignalKind) =
        FatigueSignal(
            id = Id(UUID.fromString("00000000-0000-4000-8000-00000000f001")),
            kind = kind,
            startedAt = ReportGoldenSamples.RUN_START.plusSeconds(900),
            endedAt = null,
            causes = listOf("CADENCE_DROP"),
            evidence = emptyMap(),
            sensitive = false,
            spoken = true,
            ruleVersion = "fatigue-1.0.0",
        )

    private fun recommend(
        kind: RunKind = RunKind.CHALLENGE,
        ratio: Double? = 0.96,
        fatigue: Boolean = false,
        rpe: Int? = null,
        checkInFatigue: Int? = null,
    ): Recommendation = RecommendationPolicy.recommend(RecommendationInput(kind, ratio, fatigue, rpe, checkInFatigue), rules)

    @Test
    fun `상위 수준 안내는 기록 유지에도 나오고 피로와 높은 체감 강도는 안내를 없앤다`() {
        val guide =
            com.learnrun.core.domain.stage.ResultLevelGuide(
                com.learnrun.core.domain.stage.ResultLevelKind.CAN_CLEAR_HIGHER,
                7,
                com.learnrun.core.domain.stage
                    .ResultLevelBasis(distanceMeters = 4700.0),
            )
        val input = RecommendationInput(RunKind.MAINTENANCE, 0.8, false, null, null, guide)
        val next = RecommendationPolicy.recommend(input)
        assertEquals(RecommendationKind.CHALLENGE, next.kind)
        assertNull(next.reason)
        assertEquals(7, next.levelGuidance!!.stageNumber)
        for (suppressed in listOf(
            input.copy(hasFatigueOrOverload = true),
            input.copy(perceivedExertion = 5),
            input.copy(checkInFatigue = 4),
        )) {
            val result = RecommendationPolicy.recommend(suppressed)
            assertEquals(RecommendationKind.MAINTENANCE, result.kind)
            assertNull(result.levelGuidance)
        }
    }

    @Test
    fun `다시 도전 안내는 실패한 기록 도전에만 나오고 NONE은 기존 추천을 따른다`() {
        val retry =
            com.learnrun.core.domain.stage
                .ResultLevelGuide(com.learnrun.core.domain.stage.ResultLevelKind.TRY_AGAIN, null, null)
        val challenge = RecommendationPolicy.recommend(RecommendationInput(RunKind.CHALLENGE, 0.8, false, null, null, retry))
        assertEquals(com.learnrun.core.domain.model.run.LevelGuidanceKind.TRY_AGAIN, challenge.levelGuidance!!.kind)
        assertNull(challenge.levelGuidance!!.stageNumber)
        assertNull(RecommendationPolicy.recommend(RecommendationInput(RunKind.MAINTENANCE, 0.8, false, null, null, retry)).levelGuidance)
        assertEquals(RecommendationKind.MAINTENANCE, recommend(RunKind.MAINTENANCE, 0.8).kind)
    }

    @Test
    fun `기록 도전에서 비율 0_95 이상이고 억제 조건이 없을 때만 기록 도전을 추천한다`() {
        assertEquals(Recommendation(RecommendationKind.CHALLENGE, null, null, null), recommend(ratio = 0.95))
        assertEquals(RecommendationKind.CHALLENGE, recommend(ratio = 1.0, rpe = 3, checkInFatigue = 3).kind)
    }

    @Test
    fun `비율이 0_95 아래면 기록 유지를 권하고 BELOW_THRESHOLD를 남긴다`() {
        assertEquals(Recommendation(RecommendationKind.MAINTENANCE, "BELOW_THRESHOLD", null, null), recommend(ratio = 0.9499))
        assertEquals("BELOW_THRESHOLD", recommend(ratio = null).reason)
    }

    @Test
    fun `피로 신호 FATIGUE와 OVERLOAD는 FATIGUE_SIGNAL로 억제한다`() {
        assertEquals(Recommendation(RecommendationKind.MAINTENANCE, "FATIGUE_SIGNAL", null, null), recommend(fatigue = true))
        assertEquals(true, RecommendationPolicy.hasFatigueOrOverload(listOf(signal(FatigueSignalKind.FATIGUE))))
        assertEquals(true, RecommendationPolicy.hasFatigueOrOverload(listOf(signal(FatigueSignalKind.OVERLOAD))))
        // 심박 드리프트만 있으면 억제하지 않는다.
        assertEquals(false, RecommendationPolicy.hasFatigueOrOverload(listOf(signal(FatigueSignalKind.DRIFT))))
        assertEquals(false, RecommendationPolicy.hasFatigueOrOverload(emptyList()))
    }

    @Test
    fun `체감 강도 4~5는 RPE_HIGH로 억제한다`() {
        assertEquals("RPE_HIGH", recommend(rpe = 4).reason)
        assertEquals(RecommendationKind.MAINTENANCE, recommend(rpe = 5).kind)
        assertEquals(RecommendationKind.CHALLENGE, recommend(rpe = 3).kind)
    }

    @Test
    fun `체크인 피로 4~5는 CHECKIN_FATIGUE_HIGH로 억제한다`() {
        assertEquals("CHECKIN_FATIGUE_HIGH", recommend(checkInFatigue = 4).reason)
        assertEquals(RecommendationKind.MAINTENANCE, recommend(checkInFatigue = 5).kind)
        assertEquals(RecommendationKind.CHALLENGE, recommend(checkInFatigue = 3).kind)
    }

    @Test
    fun `기록 유지는 기록 도전을 추천하지 않고 NOT_CHALLENGE를 남긴다`() {
        assertEquals(
            Recommendation(RecommendationKind.MAINTENANCE, "NOT_CHALLENGE", null, null),
            recommend(kind = RunKind.MAINTENANCE, ratio = 1.0),
        )
    }

    @Test
    fun `측정은 추천 대신 NONE이다`() {
        assertEquals(Recommendation(RecommendationKind.NONE, null, null, null), recommend(kind = RunKind.ASSESSMENT, ratio = null, rpe = 5))
    }

    @Test
    fun `억제 사유가 여럿이면 정해진 순서로 쉼표로 잇는다`() {
        val result = recommend(ratio = 0.5, fatigue = true, rpe = 5, checkInFatigue = 4)

        assertEquals("FATIGUE_SIGNAL,RPE_HIGH,CHECKIN_FATIGUE_HIGH,BELOW_THRESHOLD", result.reason)
    }

    @Test
    fun `억제 조건이 하나라도 있으면 기록 도전 추천이 0건이다`() {
        val ratios = listOf(null, 0.0, 0.94, 0.95, 1.0)
        val levels = listOf(null, 1, 2, 3, 4, 5)
        var challengeCount = 0
        var suppressedChallenge = 0
        for (kind in RunKind.entries) {
            for (ratio in ratios) {
                for (fatigue in listOf(false, true)) {
                    for (rpe in levels) {
                        for (checkIn in levels) {
                            val result = recommend(kind, ratio, fatigue, rpe, checkIn)
                            val allowed =
                                kind == RunKind.CHALLENGE && ratio != null && ratio >= 0.95 && !fatigue &&
                                    (rpe == null || rpe < 4) && (checkIn == null || checkIn < 4)
                            if (result.kind == RecommendationKind.CHALLENGE) {
                                challengeCount++
                                if (!allowed) suppressedChallenge++
                            }
                            assertEquals(allowed, result.kind == RecommendationKind.CHALLENGE, "$kind $ratio $fatigue $rpe $checkIn")
                            // 추천은 안내만 한다. 응답은 사용자가 "알겠어요"를 누를 때만 채운다.
                            assertNull(result.userChoice)
                            assertNull(result.chosenAt)
                        }
                    }
                }
            }
        }
        assertEquals(0, suppressedChallenge)
        assertEquals(true, challengeCount > 0)
    }

    @Test
    fun `기준 값은 규칙으로 바꿀 수 있다`() {
        val strict = ReportRules(challengeRecommendRatio = 0.99, suppressRpeMin = 3)

        val byRatio = RecommendationPolicy.recommend(RecommendationInput(RunKind.CHALLENGE, 0.98, false, null, null), strict)
        val byRpe = RecommendationPolicy.recommend(RecommendationInput(RunKind.CHALLENGE, 1.0, false, 3, null), strict)

        assertEquals("BELOW_THRESHOLD", byRatio.reason)
        assertEquals("RPE_HIGH", byRpe.reason)
    }

    @Test
    fun `판정 엔진은 종료 처리에서 저장된 피로 신호와 체크인으로 첫 추천을 넣는다`() {
        val engine = ReportJudgementEngine(ReportGoldenSamples.clock())
        val route = ReportTracks.route(ReportGoldenSamples.RUN_START, List(20) { Leg(60, ReportGoldenSamples.IN) })
        val clean = ReportTracks.tracking(route)
        val tired = clean.copy(fatigueSignals = listOf(signal(FatigueSignalKind.OVERLOAD)))
        val start = ReportStarts.start(RunKind.CHALLENGE)

        val challenge = engine.evaluate(start, TrackingResult(clean), fatigue = null, elevation = null)
        val suppressed = engine.evaluate(start, TrackingResult(tired), fatigue = null, elevation = null)
        val checkIn = engine.evaluate(start, TrackingResult(clean), fatigue = null, elevation = null, checkInFatigue = 4)

        assertEquals(RecommendationKind.CHALLENGE, challenge.recommendation?.kind)
        assertEquals("FATIGUE_SIGNAL", suppressed.recommendation?.reason)
        assertEquals("CHECKIN_FATIGUE_HIGH", checkIn.recommendation?.reason)
    }
}
