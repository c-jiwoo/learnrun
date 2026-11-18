package com.learnrun.app.simulator.judge

import com.learnrun.core.simulator.scenario.Assertion
import com.learnrun.core.simulator.scenario.AssertionOperator
import com.learnrun.core.simulator.scenario.AssertionTarget
import com.learnrun.core.simulator.scenario.Feature
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// T081: 기대 결과 항목별 판정. 판정 불가는 실패로 세지 않는다(data-model 7절).
class ExecutionJudgeTest {
    private fun assertion(
        id: String,
        atMs: Long,
        target: AssertionTarget,
        path: String,
        operator: AssertionOperator,
        value: Long? = null,
    ) = Assertion(id, Feature.TRACKING, atMs, target, path, operator, value?.let(::JsonPrimitive))

    private val assertions =
        listOf(
            assertion("km", 1_560_000, AssertionTarget.COACHING, "/split.km", AssertionOperator.COUNT, 3),
            assertion("no-fast", 1_560_000, AssertionTarget.COACHING, "/pace.fast", AssertionOperator.ABSENT),
            assertion("early-km", 400_000, AssertionTarget.COACHING, "/split.km", AssertionOperator.COUNT, 1),
        )

    private fun result(vararg km: Long): JsonObject =
        JsonObject(
            mapOf(
                "record" to JsonNull,
                "coaching" to JsonObject(mapOf("split.km" to JsonArray(km.map(::JsonPrimitive)))),
            ),
        )

    @Test
    fun `모두 통과면 PASSED`() {
        val judgement =
            ExecutionJudge.judge(
                assertions,
                ComparisonMode.Enabled,
                judgedAtMs = 1_560_000,
                result = result(360_000, 720_000, 1_080_000),
            )

        assertEquals(JudgementStatus.PASSED, judgement.status)
        assertEquals(listOf(ItemResult.PASS, ItemResult.PASS, ItemResult.PASS), judgement.items.map { it.result })
        assertNull(judgement.firstMismatch)
    }

    @Test
    fun `실패하면 가장 이른 가상 시각의 항목이 최초 불일치다`() {
        // 첫 km 안내가 늦어 400초 항목과 끝 항목이 모두 틀린다. 더 이른 400초 항목이 최초 불일치다.
        val judgement = ExecutionJudge.judge(assertions, ComparisonMode.Enabled, judgedAtMs = 1_560_000, result = result(500_000, 720_000))

        assertEquals(JudgementStatus.FAILED, judgement.status)
        assertEquals("early-km", judgement.firstMismatch?.id)
        assertEquals(400_000L, judgement.firstMismatch?.atMs)
        assertEquals(JsonPrimitive(1), judgement.firstMismatch?.expected)
    }

    @Test
    fun `중단한 실행은 마지막 가상 시각 뒤 항목을 판정 불가로 둔다`() {
        val judgement = ExecutionJudge.judge(assertions, ComparisonMode.Enabled, judgedAtMs = 600_000, result = result(360_000))

        assertEquals(listOf(ItemResult.NOT_EVALUABLE, ItemResult.NOT_EVALUABLE, ItemResult.PASS), judgement.items.map { it.result })
        assertEquals(JudgementStatus.PARTIAL, judgement.status)
        assertNull(judgement.firstMismatch)
        assertEquals("실행이 가상 시각 26:00까지 가지 않았다", judgement.items.first().reason)
    }

    @Test
    fun `결과에 target이 없으면 실패가 아니라 판정 불가다`() {
        val recordOnly = listOf(assertion("goal", 1_560_000, AssertionTarget.RECORD, "/durationGoalAchieved", AssertionOperator.EQUALS, 1))
        val judgement = ExecutionJudge.judge(recordOnly, ComparisonMode.Enabled, judgedAtMs = 1_560_000, result = result())

        assertEquals(ItemResult.NOT_EVALUABLE, judgement.items.single().result)
        assertEquals(JudgementStatus.PARTIAL, judgement.status)
    }

    @Test
    fun `비교하지 않는 실행은 NOT_COMPARED와 이유를 남긴다`() {
        val disabled = ComparisonMode.Disabled(listOf(ComparisonReason.RunnerEdited(listOf("basePaceSecPerKm"))))
        val judgement = ExecutionJudge.judge(assertions, disabled, judgedAtMs = 1_560_000, result = result(360_000))

        assertEquals(JudgementStatus.NOT_COMPARED, judgement.status)
        assertEquals(disabled, judgement.comparison)
        assertEquals(emptyList<JudgedItem>(), judgement.items)
    }

    @Test
    fun `기대 결과가 없으면 NO_ASSERTIONS`() {
        val judgement = ExecutionJudge.judge(emptyList(), ComparisonMode.Enabled, judgedAtMs = 1_560_000, result = result())

        assertEquals(JudgementStatus.NO_ASSERTIONS, judgement.status)
    }
}
