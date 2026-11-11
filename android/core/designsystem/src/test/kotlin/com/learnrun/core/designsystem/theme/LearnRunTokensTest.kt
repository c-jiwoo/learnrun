package com.learnrun.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.LineBreak
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LearnRunTokensTest {
    private fun contrast(
        a: Color,
        b: Color,
    ): Double {
        val (light, dark) = listOf(a.luminance() + 0.05, b.luminance() + 0.05).sortedDescending()
        return light / dark
    }

    @Test
    fun `본문 글자 토큰은 흰 카드와 화면 배경 위에서 대비 4_5 이상이다`() {
        val c = DioramaColors
        val texts =
            listOf(c.textPrimary, c.textStrong, c.textSecondary, c.primaryText, c.accentText, c.cautionText, c.successText, c.warningText)
        for (text in texts) {
            for (background in listOf(c.surface, c.screen, c.surfaceTint)) {
                assertTrue(contrast(text, background) >= 4.5, "$text on $background = ${contrast(text, background)}")
            }
        }
    }

    @Test
    fun `페이스 글자색은 자기 배경 위에서 대비 4_5 이상이다`() {
        for (pace in listOf(DioramaColors.paceSlow, DioramaColors.paceInRange, DioramaColors.paceFast)) {
            assertTrue(contrast(pace.text, pace.background) >= 4.5, "${pace.text} on ${pace.background}")
        }
    }

    @Test
    fun `상태 태그 글자색은 자기 배경 위에서 대비 4_5 이상이다`() {
        val c = DioramaColors
        assertTrue(contrast(c.successText, c.successBackground) >= 4.5)
        assertTrue(contrast(c.warningText, c.warningBackground) >= 4.5)
    }

    @Test
    fun `흰 글자는 주요·위험 키캡의 진한 끝색 위에서 읽힌다`() {
        val c = DioramaColors
        assertTrue(contrast(c.onAccent, c.primary.end) >= 4.5)
        assertTrue(contrast(c.onAccent, c.primaryLip) >= 4.5)
        assertTrue(contrast(c.onAccent, c.dangerLip) >= 4.5)
    }

    @Test
    fun `지형은 10개이고 단계 세 개마다 다음 지형으로 넘어간다`() {
        val zones = DioramaZones
        assertEquals(10, zones.all.size)
        assertEquals("도시", zones.forStage(1).name)
        assertEquals("도시", zones.forStage(3).name)
        assertEquals("강변", zones.forStage(4).name)
        assertEquals("우주", zones.forStage(30).name)
        assertEquals("우주", zones.forStage(31).name)
        assertEquals("도시", zones.forStage(0).name)
    }

    @Test
    fun `영문 brand 말고 모든 글자 토큰은 어절 단위로 줄을 바꾼다`() {
        val t = DioramaTypography
        val body = listOf(t.body, t.bodySmall, t.caption)
        val heading =
            listOf(
                t.countdown,
                t.display,
                t.headlineLarge,
                t.headline,
                t.headlineSmall,
                t.title,
                t.label,
                t.labelSmall,
                t.micro,
                t.numberHero,
                t.numberBig,
                t.numberLarge,
                t.numberTitle,
                t.numberCard,
                t.numberMedium,
                t.numberStat,
                t.numberSmall,
            )
        for (style in body + heading) assertEquals(LineBreak.WordBreak.Phrase, style.lineBreak.wordBreak, "$style")
        for (style in body) assertEquals(LineBreak.Strategy.HighQuality, style.lineBreak.strategy, "$style")
        for (style in heading) assertEquals(LineBreak.Heading, style.lineBreak, "$style")
    }
}
