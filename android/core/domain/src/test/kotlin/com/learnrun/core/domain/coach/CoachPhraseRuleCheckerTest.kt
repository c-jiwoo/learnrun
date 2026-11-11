package com.learnrun.core.domain.coach

import com.learnrun.core.domain.model.CoachCharacterRules
import com.learnrun.core.domain.model.SpeechLevel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File

class CoachPhraseRuleCheckerTest {
    private val rules =
        CoachCharacterRules(
            version = "test",
            displayName = "코치",
            speechLevel = SpeechLevel.HAEYO,
            maxSentencesPerUtterance = 1,
            maxSpeechDurationMs = 3000,
            textWarningLength = 20,
            forbiddenExpressions = listOf("진단", "탈수", "약을 드세요", "괜찮을 거예요"),
            safeStopPhrase = "멈추고 쉬어요",
        )
    private val checker = DefaultCoachPhraseRuleChecker()

    private fun types(
        text: String,
        channel: CoachChannel = CoachChannel.VOICE,
    ) = checker.check(text, channel, rules).map { it.type }

    @Test
    fun `화면 수치 비교는 말투 검사를 통과하고 괄호 속 금지 표현은 막는다`() {
        assertEquals(emptyList<RuleViolationType>(), types("15분부터 케이던스가 떨어졌어요(초반 172 → 후반 160 SPM)", CoachChannel.SCREEN))
        assertEquals(emptyList<RuleViolationType>(), types("{m}분부터 페이스가 느려졌어요(초반 {b} → 후반 {l} /km)", CoachChannel.SCREEN))
        assertTrue(RuleViolationType.SPEECH_LEVEL_MISMATCH in types("떨어졌다(초반 172 → 후반 160 SPM)", CoachChannel.SCREEN))
        assertTrue(RuleViolationType.FORBIDDEN_EXPRESSION in types("진단했어요(초반 172 → 후반 160 SPM)", CoachChannel.SCREEN))
        assertTrue(RuleViolationType.SPEECH_LEVEL_MISMATCH in types("좋아요(아무 말)", CoachChannel.SCREEN))
        assertTrue(RuleViolationType.SPEECH_LEVEL_MISMATCH in types("좋아요(초반 172 → 후반 160 SPM)", CoachChannel.VOICE))
    }

    @Test
    fun `규칙을 지킨 문구는 위반이 없다`() {
        assertEquals(emptyList<RuleViolationType>(), types("멈추고 쉬어요"))
        assertEquals(emptyList<RuleViolationType>(), types("천천히 2분, 걸어도 괜찮아요"))
        assertEquals(emptyList<RuleViolationType>(), types("페이스를 조금 올려 볼까요?"))
        assertEquals(emptyList<RuleViolationType>(), types("저는 코치예요"))
    }

    @Test
    fun `다른 이름으로 자신을 부르면 이름 불일치다`() {
        assertEquals(listOf(RuleViolationType.NAME_MISMATCH), types("제 이름은 러니예요"))
        assertEquals(listOf(RuleViolationType.NAME_MISMATCH), types("저는 러닝코치예요"))
    }

    @Test
    fun `숫자만 읽는 음성 카운트다운만 말투 검사에서 빠진다`() {
        assertEquals(emptyList<RuleViolationType>(), types("10"))
        assertEquals(emptyList<RuleViolationType>(), types("1"))
        assertEquals(listOf(RuleViolationType.SPEECH_LEVEL_MISMATCH), types("10", CoachChannel.NOTIFICATION))
        assertEquals(listOf(RuleViolationType.SPEECH_LEVEL_MISMATCH), types("10초"))
        assertEquals(listOf(RuleViolationType.SPEECH_LEVEL_MISMATCH), types("10, 9"))
    }

    @Test
    fun `해요체가 아니면 실패다`() {
        assertEquals(listOf(RuleViolationType.SPEECH_LEVEL_MISMATCH), types("속도를 줄이십시오"))
        assertEquals(listOf(RuleViolationType.SPEECH_LEVEL_MISMATCH), types("잘했습니다."))
        assertEquals(listOf(RuleViolationType.SPEECH_LEVEL_MISMATCH), types("조금 더 달려"))
    }

    @Test
    fun `음성 한 발화에 여러 문장이면 실패다`() {
        assertEquals(listOf(RuleViolationType.TOO_MANY_SENTENCES), types("잘했어요. 이제 쉬어요."))
        // 소수점은 문장 경계가 아니다.
        assertEquals(emptyList<RuleViolationType>(), types("1.5km 왔어요."))
    }

    @Test
    fun `화면 문구는 여러 문장이어도 되지만 문장마다 해요체여야 한다`() {
        assertEquals(emptyList<RuleViolationType>(), types("잘했어요. 이제 쉬어요.", CoachChannel.SCREEN))
        assertEquals(
            listOf(RuleViolationType.SPEECH_LEVEL_MISMATCH),
            types("잘했습니다. 이제 쉬어요.", CoachChannel.SCREEN),
        )
    }

    @Test
    fun `금지 표현이 있으면 실패다`() {
        assertEquals(listOf(RuleViolationType.FORBIDDEN_EXPRESSION), types("탈수가 의심돼요"))
        assertEquals(listOf(RuleViolationType.FORBIDDEN_EXPRESSION), types("곧 괜찮을 거예요", CoachChannel.NOTIFICATION))
        // 띄어쓰기를 바꿔도 잡는다.
        assertEquals(listOf(RuleViolationType.FORBIDDEN_EXPRESSION), types("약을  드세요"))
    }

    @Test
    fun `음성 문구가 20자를 넘으면 경고만 낸다`() {
        val violations = checker.check("편하게 달려요, 숨이 차면 속도를 줄여요", CoachChannel.VOICE, rules)
        assertEquals(listOf(RuleViolationType.TEXT_TOO_LONG), violations.map { it.type })
        assertEquals(RuleSeverity.WARNING, violations.single().severity)
        assertEquals(emptyList<RuleViolationType>(), types("편하게 달려요, 숨이 차면 속도를 줄여요", CoachChannel.SCREEN))
    }

    @Test
    fun `checkSpeech는 3초를 넘으면 실패하고 실측했으니 길이 경고는 뺀다`() {
        val over = checker.checkSpeech("편하게 달려요, 숨이 차면 속도를 줄여요", 3001, rules)
        assertEquals(listOf(RuleViolationType.SPEECH_TOO_LONG), over.map { it.type })
        assertEquals(RuleSeverity.ERROR, over.single().severity)

        assertEquals(emptyList<RuleViolation>(), checker.checkSpeech("편하게 달려요, 숨이 차면 속도를 줄여요", 3000, rules))
    }

    @Nested
    inner class Registry {
        @Test
        fun `같은 phrase key를 두 번 등록하면 거절한다`() {
            val registry = InMemoryPhraseRegistry()
            registry.register("pace.fast", "조금 천천히 달려요", CoachChannel.VOICE)

            assertThrows<IllegalArgumentException> {
                registry.register("pace.fast", "속도를 줄여요", CoachChannel.SCREEN)
            }
            assertEquals("조금 천천히 달려요", registry.find("pace.fast")?.text)
            assertEquals(1, registry.all().size)
        }

        @Test
        fun `등록 문구 전부를 검사해 실패와 경고를 나눈다`() {
            val sources =
                listOf(
                    PhraseSource { it.register("a.ok", "멈추고 쉬어요", CoachChannel.VOICE) },
                    PhraseSource {
                        it.register("a.bad", "탈수입니다", CoachChannel.NOTIFICATION)
                        it.register("a.long", "편하게 달려요, 숨이 차면 속도를 줄여요", CoachChannel.VOICE)
                    },
                )

            val report = checkRegisteredPhrases(rules, sources)

            assertEquals(3, report.phraseCount)
            assertEquals(setOf("a.bad"), report.errors.map { it.phrase.phraseKey }.toSet())
            assertEquals(listOf("a.long"), report.warnings.map { it.phrase.phraseKey })
        }
    }

    @Nested
    inner class Parser {
        @Test
        fun `저장소의 coach-rules json을 읽는다`() {
            val parsed = CoachRulesParser.parse(File("../../../shared/coach/coach-rules.json").readText())

            assertEquals("코치", parsed.displayName)
            assertEquals(SpeechLevel.HAEYO, parsed.speechLevel)
            assertEquals(1, parsed.maxSentencesPerUtterance)
            assertEquals(3000L, parsed.maxSpeechDurationMs)
            assertEquals(20, parsed.textWarningLength)
            assertEquals("잠시 멈추고 쉬세요", parsed.safeStopPhrase)
            assertTrue(parsed.forbiddenExpressions.contains("진단"))
            // 기본 안전 문구도 규칙을 통과해야 한다.
            assertEquals(emptyList<RuleViolation>(), checker.check(parsed.safeStopPhrase, CoachChannel.VOICE, parsed))
        }

        @Test
        fun `빈 금지 표현이 있으면 거절한다`() {
            assertThrows<IllegalArgumentException> {
                CoachRulesParser.parse(
                    """
                    {"version":"1","displayName":"코치","speechLevel":"HAEYO","maxSentencesPerUtterance":1,
                    "maxSpeechDurationMs":3000,"textWarningLength":20,"forbiddenExpressions":["진단"," "],"safeStopPhrase":"멈추고 쉬어요"}
                    """.trimIndent(),
                )
            }
        }

        @Test
        fun `필드가 빠지거나 모르는 말투면 거절한다`() {
            assertThrows<IllegalArgumentException> { CoachRulesParser.parse("""{"version":"1"}""") }
            assertThrows<IllegalArgumentException> {
                CoachRulesParser.parse(
                    """
                    {"version":"1","displayName":"코치","speechLevel":"HAPSYO","maxSentencesPerUtterance":1,
                    "maxSpeechDurationMs":3000,"textWarningLength":20,"forbiddenExpressions":[],"safeStopPhrase":"멈추고 쉬어요"}
                    """.trimIndent(),
                )
            }
        }
    }
}
