package com.learnrun.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.FontWeight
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
    fun `지형마다 하늘 위 글자색은 그 지형 하늘 세 단계 모두에서 대비 4_5 이상이다`() {
        for (zone in DioramaZones.all) {
            for (sky in listOf(zone.skyTop, zone.skyMiddle, zone.skyHorizon)) {
                val ratio = contrast(zone.onSky, sky)
                assertTrue(ratio >= 4.5, "${zone.name} onSky ${zone.onSky} on $sky = $ratio")
            }
        }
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

    @Test
    fun `로고 brand 말고 모든 글자 토큰은 Noto Sans KR이고 역할마다 크기가 한 단계씩 줄어든다`() {
        val t = DioramaTypography
        val all =
            listOf(
                t.countdown,
                t.display,
                t.headlineLarge,
                t.headline,
                t.headlineSmall,
                t.title,
                t.body,
                t.bodySmall,
                t.label,
                t.labelSmall,
                t.caption,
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
        for (style in all) assertEquals(NotoSansKrFamily, style.fontFamily, "$style")
        assertEquals(FredokaFamily, t.brand.fontFamily)

        val text = listOf(t.display, t.headlineLarge, t.headline, t.headlineSmall, t.title, t.body, t.bodySmall, t.caption, t.micro)
        text.zipWithNext { big, small -> assertTrue(big.fontSize.value > small.fontSize.value, "$big > $small") }
        val numbers =
            listOf(t.numberHero, t.numberBig, t.numberLarge, t.numberTitle, t.numberCard, t.numberMedium, t.numberStat, t.numberSmall)
        numbers.zipWithNext { big, small -> assertTrue(big.fontSize.value > small.fontSize.value, "$big > $small") }

        val headings = listOf(t.display, t.headlineLarge, t.headline, t.headlineSmall)
        for (style in headings + t.title + t.label + t.labelSmall + t.micro) assertEquals(FontWeight.Bold, style.fontWeight, "$style")
        for (style in listOf(t.body, t.bodySmall, t.caption)) assertEquals(FontWeight.Medium, style.fontWeight, "$style")
        for (style in numbers + t.countdown) assertEquals(FontWeight.ExtraBold, style.fontWeight, "$style")
        // 한글 제목 윗부분이 잘리지 않게 제목 줄 높이는 글자 크기의 1.25배 이상이다.
        for (style in headings) assertTrue(style.lineHeight.value >= style.fontSize.value * 1.25f, "$style")
    }

    @Test
    fun `글꼴 묶음에 토큰이 쓰는 굵기가 모두 들어 있다`() {
        val declared = (NotoSansKrFamily as FontListFontFamily).fonts.map { it.weight }.toSet()
        val used = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold)
        assertTrue(declared.containsAll(used), "$declared")
    }
}
