package com.learnrun.core.designsystem.component.diorama

import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * S15P31E104-667: 홈에 들어와 이름표가 떠오르는 동안 이름표 아래 키캡 lip이 잘렸다가 다 떠오른 순간 나타났다.
 * 칸 밖으로 그리는 요소는 오프스크린 버퍼 없이 투명도를 곱해야 떠오르는 내내 lip까지 그려진다.
 */
class IslandPopInTest {
    @Test
    fun `칸 밖으로 그리는 이름표는 떠오르는 동안 오프스크린 버퍼 없이 흐린다`() {
        val scope = GraphicsLayerScope()
        scope.popIn(p = 0.5f, offset = 8f, scale = 0.9f, drawsOutside = true)
        assertEquals(CompositingStrategy.ModulateAlpha, scope.compositingStrategy)
        assertEquals(0.5f, scope.alpha)
        assertEquals(4f, scope.translationY)
        assertEquals(0.95f, scope.scaleX, 1e-6f)
    }

    @Test
    fun `겹친 그림을 한 장으로 흐리는 요소는 기본 합성을 쓴다`() {
        val scope = GraphicsLayerScope()
        scope.compositingStrategy = CompositingStrategy.ModulateAlpha
        scope.popIn(p = 0.5f, offset = 8f, scale = 0.9f)
        assertEquals(CompositingStrategy.Auto, scope.compositingStrategy)
    }

    @Test
    fun `다 떠오르면 원래 자리와 크기로 선명하다`() {
        val scope = GraphicsLayerScope()
        scope.popIn(p = 1f, offset = 8f, scale = 0.9f, drawsOutside = true)
        assertEquals(1f, scope.alpha)
        assertEquals(0f, scope.translationY)
        assertEquals(1f, scope.scaleX)
    }
}
