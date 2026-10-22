package com.learnrun.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LearnRunTokensTest {
    @Test
    fun `차트 크기는 DESIGN 문서의 공용 토큰과 같다`() {
        val sizes = LearnRunSizeScale()
        assertEquals(200.dp, sizes.chartHeight)
        assertEquals(2.dp, sizes.chartStroke)
        assertEquals(8.dp, sizes.chartMarker)
    }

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
}
