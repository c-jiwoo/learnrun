package com.learnrun.core.fixtures

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.CoachRulesParser
import com.learnrun.core.domain.coach.DefaultCoachPhraseRuleChecker
import com.learnrun.core.domain.coach.RuleViolationType
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// US6, FR-023: 고심박 안전 개입은 coach-rules.json safeStopPhrase만 말하고 질환명·원인 단정을 하지 않는다.
class CoachSafetyPhraseTest {
    private val rules = CoachRulesParser.parse(File("../../../shared/coach/coach-rules.json").readText())
    private val checker = DefaultCoachPhraseRuleChecker()
    private val clock = FixedClock(Instant.parse("2026-10-21T03:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))

    private fun voiceLogs(seed: Long) =
        SampleRunGenerator
            .generate(SampleScenario.HIGH_HEART_RATE, seed, clock, owner)
            .runs
            .single { it.kind == RunKind.MAINTENANCE }
            .tracking
            .voiceLogs

    @ParameterizedTest
    @ValueSource(longs = [1, 42, 7_777])
    fun `HIGH_HEART_RATE 음성 기록은 safeStopPhrase만 쓴다`(seed: Long) {
        val logs = voiceLogs(seed)
        assertTrue(logs.isNotEmpty())
        logs.forEach {
            assertEquals(rules.safeStopPhrase, it.text)
            assertEquals(rules.version, it.ruleVersion)
        }
    }

    @Test
    fun `HIGH_HEART_RATE 음성 기록은 규칙 위반이 하나도 없다`() {
        voiceLogs(42).forEach { log ->
            val violations = checker.check(log.text, CoachChannel.VOICE, rules)
            assertTrue(violations.isEmpty(), "${log.text}: $violations")
        }
    }

    @Test
    fun `HIGH_HEART_RATE 음성 기록에 금지 표현이 없다`() {
        voiceLogs(42).forEach { log ->
            val compact = log.text.replace(" ", "")
            rules.forbiddenExpressions.forEach { expression ->
                assertFalse(compact.contains(expression.replace(" ", "")), "${log.text}에 '$expression'")
            }
        }
    }

    // 검사기가 실제로 질환명·원인 단정을 잡아내는지 확인한다. 못 잡으면 위 테스트는 의미가 없다.
    @ParameterizedTest
    @ValueSource(strings = ["부정맥일 수 있어요", "탈수 때문입니다", "심박이 높은 건 질환 신호예요"])
    fun `질환명·원인 단정이 섞이면 검사기가 잡는다`(text: String) {
        val violations = checker.check(text, CoachChannel.VOICE, rules)
        assertTrue(violations.any { it.type == RuleViolationType.FORBIDDEN_EXPRESSION }, "$text: $violations")
    }
}
