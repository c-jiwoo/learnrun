package com.learnrun.feature.tracking.audio

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.CoachPhraseSources
import com.learnrun.core.domain.coach.CoachRulesParser
import com.learnrun.core.domain.coach.DefaultCoachPhraseRuleChecker
import com.learnrun.core.domain.coach.RuleSeverity
import com.learnrun.core.domain.coach.checkRegisteredPhrases
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.TrackingPhrases
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// T022: 006 문구 전부와 1km 구간 안내의 숫자 조합이 001 코치 규칙을 지키고 checkCoachPhrases 대상에 들어 있다(SC-008).
class TrackingPhraseRuleTest {
    private val rules = CoachRulesParser.parse(File("../../../shared/coach/coach-rules.json").readText())
    private val checker = DefaultCoachPhraseRuleChecker()

    @Test
    fun `등록한 006 문구는 코치 규칙 실패가 없다`() {
        val report = checkRegisteredPhrases(rules, sources = listOf(TrackingPhrases))

        assertEquals(TrackingPhrases.VOICE.size, report.phraseCount)
        assertEquals(emptyList<Any>(), report.errors)
    }

    @Test
    fun `1km 구간 안내는 숫자를 채운 문장도 규칙 실패가 없다`() {
        val paces = listOf(null, 179.6, 300.0, 425.0, 449.5, 599.0, 780.0)
        val remainings =
            listOf(
                Remaining.Time(0),
                Remaining.Time(45_000),
                Remaining.Time(18 * 60_000L),
                Remaining.Time(120 * 60_000L),
                Remaining.Distance(5.0),
                Remaining.Distance(800.0),
                Remaining.Distance(4_200.0),
                Remaining.Distance(41_195.0),
            )
        val texts =
            (1..42).flatMap { km ->
                paces.flatMap { pace ->
                    remainings.map { remaining -> fill(TrackingPhrases.splitArgs(km, pace, remaining)) }
                }
            }

        val errors =
            texts.flatMap { text ->
                checker
                    .check(text, CoachChannel.VOICE, rules)
                    .filter { it.severity == RuleSeverity.ERROR }
                    .map { text to it.detail }
            }
        assertEquals(emptyList<Any>(), errors)
        assertTrue("1킬로 달렸어요, 페이스는 7분 5초, 앞으로 18분 남았어요" in texts)
        assertTrue("3킬로 달렸어요, 앞으로 4.2킬로 남았어요" in texts)
    }

    @Test
    fun `006 문구가 모두 PhraseRegistry에 등록된다`() {
        assertTrue(TrackingPhrases in CoachPhraseSources.ALL)
        val registry = CoachPhraseSources.registry()
        TrackingPhrases.VOICE.keys.forEach { assertNotNull(registry.find(it), it) }
    }

    @Test
    fun `절반 안내는 남은 양을 채운 해요체 한 문장이고 카운트다운은 10부터 1까지 숫자만 읽는다`() {
        val half =
            TrackingPhrases
                .halfArgs(
                    Remaining.Time(15 * 60_000L),
                ).entries
                .fold(TrackingPhrases.text(TrackingPhrases.GOAL_HALF)) { text, (key, value) ->
                    text.replace("{$key}", value)
                }
        assertEquals("절반을 달렸어요, 앞으로 15분 남았어요", half)
        assertEquals(emptyList<Any>(), checker.check(half, CoachChannel.VOICE, rules).filter { it.severity == RuleSeverity.ERROR })
        assertEquals((10 downTo 1).map { it.toString() }, (10 downTo 1).map { TrackingPhrases.text(TrackingPhrases.countdown(it)) })
    }

    @Test
    fun `페이스가 없는 구간은 페이스 설명을 생략하고 거리와 남은 양만 읽는다`() {
        val text = fill(TrackingPhrases.splitArgs(1, null, Remaining.Time(20 * 60_000L)))

        assertEquals("1킬로 달렸어요, 앞으로 20분 남았어요", text)
    }

    @Test
    fun `남은 값은 시간은 분 올림, 거리는 0_1km·10m 단위로 읽는다`() {
        assertEquals("18분", TrackingPhrases.remaining(Remaining.Time(17 * 60_000L + 1)))
        assertEquals("45초", TrackingPhrases.remaining(Remaining.Time(44_100)))
        assertEquals("4.2킬로", TrackingPhrases.remaining(Remaining.Distance(4_150.0)))
        assertEquals("3킬로", TrackingPhrases.remaining(Remaining.Distance(3_000.0)))
        assertEquals("810미터", TrackingPhrases.remaining(Remaining.Distance(801.0)))
        assertEquals("7분 5초", TrackingPhrases.pace(424.6))
        assertEquals("6분", TrackingPhrases.pace(360.2))
    }

    private fun fill(args: Map<String, String>): String =
        args.entries.fold(TrackingPhrases.text(TrackingPhrases.SPLIT_KM)) { text, (key, value) -> text.replace("{$key}", value) }
}
