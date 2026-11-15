package com.learnrun.feature.records.distance

import com.learnrun.feature.records.distance.scene.DistanceSceneLayout.Companion.LABEL_ROW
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
}
