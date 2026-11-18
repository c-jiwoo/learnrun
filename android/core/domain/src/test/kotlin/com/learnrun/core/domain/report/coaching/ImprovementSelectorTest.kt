package com.learnrun.core.domain.report.coaching

import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.judge.InRangeRatio
import com.learnrun.core.domain.report.judge.JudgementWindowRules
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.domain.report.judge.SplitPaceEvenness
import com.learnrun.core.domain.report.judge.SplitPaceVariationResult
import com.learnrun.core.fixtures.report.ReportGoldenSampleId
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

// T053: 고칠 점 선택(FR-017·FR-018, SC-003, research 9절).
// 우선순위: 008 ImprovementHint → 변동계수 ≥ 0.08 → 범위 밖 시간 10% 이상이면 빠름·느림 중 긴 쪽 → report.fix.none.
class ImprovementSelectorTest {
    private val selector = ImprovementSelector.Default
    private val rules = ReportRules()

    // G01~G10은 1분 창을 손으로 센 표본이라 판정 창 규칙 없이(RAW) 계산한다(ReportGoldenSampleTest와 같다).
    private val rawRules = ReportRules(judgementWindow = JudgementWindowRules.RAW)

    private val hint =
        ImprovementHint(
            startedMinute = 15,
            primaryCause = "CADENCE_DROP",
            text = "15분부터 케이던스가 떨어졌어요",
            numbers = mapOf("baselineCadenceSpm" to 172.0, "laterCadenceSpm" to 160.0),
        )

    private fun variation(cv: Double) = SplitPaceVariationResult(cv, SplitPaceEvenness.UNEVEN, large = cv >= rules.largeVariationCv)

    // 판정 1,000초 기준 빠름·느림 초.
    private fun inRange(
        fastSec: Long,
        slowSec: Long,
        judgedSec: Long = 1_000,
    ): InRangeRatio {
        val inRangeMs = (judgedSec - fastSec - slowSec) * 1_000
        return InRangeRatio(inRangeMs.toDouble() / (judgedSec * 1_000), inRangeMs, judgedSec * 1_000, fastSec * 1_000, slowSec * 1_000)
    }

    private fun input(
        hint: ImprovementHint? = null,
        variation: SplitPaceVariationResult? = null,
        inRange: InRangeRatio? = null,
        kind: RunKind = RunKind.MAINTENANCE,
    ) = ImprovementInput(kind, emptyList(), null, variation, inRange, rules, hint)

    @Test
    fun `008 고칠 점 힌트가 있으면 다른 조건보다 먼저 피로를 고른다`() {
        val result = selector.select(input(hint = hint, variation = variation(0.12), inRange = inRange(300, 0)))

        assertEquals(ImprovementKind.FATIGUE, result.kind)
        assertEquals(ImprovementSelector.FATIGUE_PHRASE_KEY, result.phraseKey)
        // 숫자는 008이 그 기록에서 계산한 값을 그대로 쓰고 시작 분을 더한다(FR-018).
        assertEquals(172.0, result.numbers["baselineCadenceSpm"])
        assertEquals(160.0, result.numbers["laterCadenceSpm"])
        assertEquals(15.0, result.numbers["startedMinute"])
    }

    @Test
    fun `힌트가 없고 변동계수가 0_08 이상이면 페이스를 고르게 가요다`() {
        val result = selector.select(input(variation = variation(0.0817), inRange = inRange(300, 0)))

        assertEquals(Improvement(ImprovementKind.VARIATION, "report.fix.variation", mapOf("splitPaceCv" to 0.0817)), result)
    }

    @Test
    fun `변동계수가 0_08 바로 아래면 변동을 고르지 않는다`() {
        val result = selector.select(input(variation = variation(0.0799)))

        assertEquals(ImprovementKind.NONE, result.kind)
    }

    @Test
    fun `변동계수 경계 0_08은 큰 변동이다`() {
        val result = selector.select(input(variation = variation(0.08)))

        assertEquals(ImprovementKind.VARIATION, result.kind)
    }

    @Test
    fun `범위 밖 시간이 10% 이상이면 빠름 느림 중 긴 쪽을 고른다`() {
        val fast = selector.select(input(inRange = inRange(fastSec = 70, slowSec = 30)))
        val slow = selector.select(input(inRange = inRange(fastSec = 30, slowSec = 70)))

        assertEquals(Improvement(ImprovementKind.FAST, "report.fix.fast", mapOf("fastOutRatio" to 0.07)), fast)
        assertEquals(Improvement(ImprovementKind.SLOW, "report.fix.slow", mapOf("slowOutRatio" to 0.07)), slow)
    }

    @Test
    fun `빠름과 느림이 같으면 빠름을 고른다`() {
        val result = selector.select(input(inRange = inRange(fastSec = 60, slowSec = 60)))

        assertEquals(ImprovementKind.FAST, result.kind)
    }

    @Test
    fun `범위 밖 시간 경계 10%는 고칠 점이고 그 아래는 기본 문구다`() {
        val boundary = selector.select(input(inRange = inRange(fastSec = 0, slowSec = 100)))
        val below = selector.select(input(inRange = inRange(fastSec = 50, slowSec = 49)))

        assertEquals(ImprovementKind.SLOW, boundary.kind)
        assertEquals(ImprovementKind.NONE, below.kind)
    }

    @Test
    fun `해당하는 조건이 없으면 비우지 않고 report_fix_none 하나를 낸다`() {
        val nothing = selector.select(input())
        val noJudgedTime = selector.select(input(inRange = InRangeRatio(null, 0, 0, 0, 0)))

        val none = Improvement(ImprovementKind.NONE, ImprovementSelector.NONE_PHRASE_KEY, emptyMap())
        assertEquals(none, nothing)
        assertEquals(none, noJudgedTime)
    }

    @Test
    fun `비율이 없는 측정 기록도 변동계수로 고칠 점을 고른다`() {
        val result = selector.select(input(kind = RunKind.ASSESSMENT, variation = variation(0.09)))

        assertEquals(ImprovementKind.VARIATION, result.kind)
    }

    @Test
    fun `기준 값은 규칙으로 바꿀 수 있다`() {
        val loose = ReportRules(outOfRangeFixRatio = 0.5)
        val result =
            selector.select(ImprovementInput(RunKind.MAINTENANCE, emptyList(), null, null, inRange(300, 0), loose, null))

        assertEquals(ImprovementKind.NONE, result.kind)
    }

    @Test
    fun `판정 엔진은 008 힌트 제공자를 거쳐 고칠 점을 고른다`() {
        val sample = ReportGoldenSamples.of(ReportGoldenSampleId.G01_IN_RANGE_88)
        val engine = ReportJudgementEngine(ReportGoldenSamples.clock(), rawRules, improvementHintProvider = { _, _, _ -> hint })

        val result = engine.evaluate(sample.start(), TrackingResult(sample.tracking), fatigue = null, elevation = null)

        assertEquals(ImprovementKind.FATIGUE, result.improvement.kind)
    }

    // SC-003: 모든 표본에서 고칠 점이 정확히 하나다.
    @ParameterizedTest
    @EnumSource(ReportGoldenSampleId::class)
    fun `모든 손계산 표본에서 고칠 점이 정확히 하나다`(id: ReportGoldenSampleId) {
        val sample = ReportGoldenSamples.of(id)
        val engine = ReportJudgementEngine(ReportGoldenSamples.clock(), rawRules)

        val result = engine.evaluate(sample.start(), TrackingResult(sample.tracking), fatigue = null, elevation = null)

        assertNotNull(result.improvement)
        assertEquals(true, result.improvement.phraseKey.isNotBlank(), "$id phraseKey")
        sample.expected.improvementKind?.let { assertEquals(it, result.improvement.kind, "$id improvement") }
    }

    @ParameterizedTest
    @EnumSource(RunKind::class)
    fun `달리기 종류와 상관없이 입력 조합마다 고칠 점이 정확히 하나다`(kind: RunKind) {
        val hints = listOf(null, hint)
        val variations = listOf(null, variation(0.02), variation(0.08), variation(0.2))
        val ratios = listOf(null, InRangeRatio(null, 0, 0, 0, 0), inRange(0, 0), inRange(100, 0), inRange(0, 100), inRange(400, 500))

        for (h in hints) {
            for (v in variations) {
                for (r in ratios) {
                    val result = selector.select(input(h, v, r, kind))
                    assertEquals(true, result.phraseKey.startsWith("report.fix."), "$kind $h $v $r")
                }
            }
        }
    }
}
