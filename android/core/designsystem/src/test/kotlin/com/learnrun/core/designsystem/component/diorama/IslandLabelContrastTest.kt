package com.learnrun.core.designsystem.component.diorama

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.learnrun.core.designsystem.theme.DioramaColors
import com.learnrun.core.designsystem.theme.DioramaZones
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * S15P31E104-673: 잠긴 섬 이름표는 반투명 흰 면이라 우주 하늘 위에서 textSecondary 글자가 3.8:1로 흐려졌다.
 * 하늘이 비치는 이름표 면 위 글자는 모든 지형의 하늘 세 단계에서 4.5:1을 넘어야 한다.
 */
class IslandLabelContrastTest {
    private fun contrast(
        a: Color,
        b: Color,
    ): Double {
        val (light, dark) = listOf(a.luminance() + 0.05, b.luminance() + 0.05).sortedDescending()
        return light / dark
    }

    @Test
    fun `잠긴 섬 이름표 글자는 모든 지형 하늘 위 반투명 면에서 대비 4_5 이상이다`() {
        val text = DioramaColors.textStrong
        for (zone in DioramaZones.all) {
            for (sky in listOf(zone.skyTop, zone.skyMiddle, zone.skyHorizon)) {
                val face = LOCKED_LABEL_FACE.compositeOver(sky)
                val ratio = contrast(text, face)
                assertTrue(ratio >= 4.5, "${zone.name} locked label on $face = $ratio")
            }
        }
    }
}
