package com.learnrun.core.domain.interval

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.CoachPhraseSources
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T005: 007 문구 키 15개가 등록되고 checkCoachPhrases 대상에 들어 있다. 코치 규칙 검사는 T006에서 한다.
class IntervalPhrasesTest {
    private val keys =
        listOf("warmup", "pre_fast", "pre_run", "pre_recovery", "pre_walk", "pre_cooldown", "fast", "run", "recovery", "walk")
            .plus(listOf("cooldown", "done", "adjust_easier", "switch_recovery", "suggest_finish"))
            .map { "interval.$it" }

    @Test
    fun `tasks T005 키가 모두 음성 문구로 등록된다`() {
        assertEquals(keys, IntervalPhrases.VOICE.keys.toList())

        val registry = CoachPhraseSources.registry(listOf(IntervalPhrases))
        keys.forEach { key ->
            val phrase = registry.find(key)
            assertEquals(IntervalPhrases.text(key), phrase?.text, key)
            assertEquals(CoachChannel.VOICE, phrase?.channel, key)
        }
    }

    @Test
    fun `checkCoachPhrases 대상에 들어 있다`() {
        assertTrue(IntervalPhrases in CoachPhraseSources.ALL)
    }

    @Test
    fun `회복 구간 시작 문구는 spec US2-3과 같다`() {
        assertEquals("천천히 2분, 걸어도 괜찮아요", IntervalPhrases.text(IntervalPhrases.RECOVERY))
    }
}
