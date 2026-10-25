package com.learnrun.core.domain.prerun

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.CoachPhraseSources
import com.learnrun.core.domain.coach.CoachRulesParser
import com.learnrun.core.domain.coach.checkRegisteredPhrases
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class PreRunPhrasesTest {
    private val rules = CoachRulesParser.parse(File("../../../shared/coach/coach-rules.json").readText())

    @Test
    fun `달리기 전 안내 문구는 코치 규칙을 지킨다`() {
        val report = checkRegisteredPhrases(rules, sources = listOf(PreRunPhrases))

        assertEquals(PreRunPhrases.SCREEN.size, report.phraseCount)
        assertEquals(emptyList<Any>(), report.errors)
    }

    @Test
    fun `달리기 전 안내 키는 화면 문구로 등록된다`() {
        assertTrue(PreRunPhrases in CoachPhraseSources.ALL)

        val registry = CoachPhraseSources.registry(listOf(PreRunPhrases))
        PreRunPhrases.SCREEN.forEach { (key, text) ->
            val phrase = registry.find(key)
            assertEquals(text, phrase?.text, key)
            assertEquals(CoachChannel.SCREEN, phrase?.channel, key)
        }
    }

    @Test
    fun `워치 시작 대기는 화면 문구로 등록된다`() {
        val registry = CoachPhraseSources.registry(listOf(PreRunPhrases))
        assertEquals("워치 연결을 확인하고 있어요", registry.find(PreRunPhrases.WATCH_START_WAIT)?.text)
        assertEquals(CoachChannel.SCREEN, registry.find(PreRunPhrases.WATCH_START_WAIT)?.channel)
    }

    @Test
    fun `방식 잠금 네 상황은 서로 다른 문구를 쓴다`() {
        val lockKeys =
            listOf(
                PreRunPhrases.WATCH_PERMISSION_LOCK,
                PreRunPhrases.WATCH_DISCONNECTED_LOCK,
                PreRunPhrases.INTERVAL_NEEDS_PHONE_LOCK,
                PreRunPhrases.ASSESSMENT_NEEDS_PHONE_LOCK,
            )

        assertEquals(4, lockKeys.map(PreRunPhrases::text).toSet().size)
        assertEquals("워치에서 측정 권한을 허용해 주세요", PreRunPhrases.text(PreRunPhrases.WATCH_PERMISSION_LOCK))
        assertEquals("워치 연결이 끊겼어요", PreRunPhrases.text(PreRunPhrases.WATCH_DISCONNECTED_LOCK))
    }
}
