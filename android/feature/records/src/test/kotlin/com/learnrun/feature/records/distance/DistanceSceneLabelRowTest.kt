package com.learnrun.feature.records.distance

import com.learnrun.feature.records.distance.scene.DistanceSceneLayout.Companion.LABEL_ROW
import com.learnrun.feature.records.distance.scene.labelLeft
import com.learnrun.feature.records.distance.scene.labelRowHeight
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// 누적 거리 장면 이름 줄은 이름·거리 두 줄을 잰 높이보다 낮으면 안 된다. 낮으면 거리 글자가 잘린다.
class DistanceSceneLabelRowTest {
    @Test
    fun `두 줄이 기본 높이 안에 들어가면 기본 높이 그대로다`() {
        assertEquals(LABEL_ROW, labelRowHeight(textDp = 30f, top = 2f), 0.01f)
    }

    @Test
    fun `글꼴을 키워 두 줄이 커지면 그만큼 높아진다`() {
        assertEquals(2f + 40f, labelRowHeight(textDp = 40f, top = 2f), 0.01f)
        assertEquals(2f + 70f, labelRowHeight(textDp = 70f, top = 2f), 0.01f)
    }

    // 보이는 영역 0~400, 이름 칸 너비 120.
    @Test
    fun `가운데가 보이는 대상의 이름은 양 끝에서 잘리지 않게 안쪽으로 민다`() {
        assertEquals(0f, labelLeft(center = 10f, width = 120f, scroll = 0f, viewport = 400f), 0.01f)
        assertEquals(280f, labelLeft(center = 390f, width = 120f, scroll = 0f, viewport = 400f), 0.01f)
        assertEquals(140f, labelLeft(center = 200f, width = 120f, scroll = 0f, viewport = 400f), 0.01f)
    }

    @Test
    fun `가운데가 영역을 벗어나면 이어서 밀려 나가고 반 칸 뒤에는 원래 자리다`() {
        assertEquals(-20f, labelLeft(center = -10f, width = 120f, scroll = 0f, viewport = 400f), 0.01f)
        assertEquals(-120f, labelLeft(center = -60f, width = 120f, scroll = 0f, viewport = 400f), 0.01f)
        assertEquals(-200f, labelLeft(center = -140f, width = 120f, scroll = 0f, viewport = 400f), 0.01f)
        assertEquals(300f, labelLeft(center = 410f, width = 120f, scroll = 0f, viewport = 400f), 0.01f)
    }
}
