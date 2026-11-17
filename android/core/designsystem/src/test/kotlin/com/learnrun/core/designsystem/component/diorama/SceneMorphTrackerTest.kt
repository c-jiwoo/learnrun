package com.learnrun.core.designsystem.component.diorama

import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

/** S15P31E104-663: 홈 아래 안내를 접고 펼 때만 섬을 이전 장면에서 옮겨 간다. */
class SceneMorphTrackerTest {
    private fun scene() = IslandScene(emptyList(), emptyList())

    @Test
    fun `처음 그리는 장면과 키가 그대로인 장면 변화는 옮기지 않는다`() {
        val tracker = SceneMorphTracker(false)
        val first = scene()
        assertNull(tracker.next(false, first))
        assertNull(tracker.next(false, first))
        assertNull(tracker.next(false, scene()))
    }

    @Test
    fun `키가 바뀐 뒤 처음 바뀐 장면은 이전 장면에서 옮겨 간다`() {
        val tracker = SceneMorphTracker(false)
        val expanded = scene()
        tracker.next(false, expanded)
        assertSame(expanded, tracker.next(true, scene()))
    }

    @Test
    fun `키가 바뀐 프레임에 장면이 그대로면 다음에 바뀐 장면을 옮기고 한 번만 옮긴다`() {
        val tracker = SceneMorphTracker(true)
        val collapsed = scene()
        tracker.next(true, collapsed)
        // 카드 높이를 아직 못 재 띠가 그대로인 프레임
        assertNull(tracker.next(false, collapsed))
        assertSame(collapsed, tracker.next(false, scene()))
        assertNull(tracker.next(false, scene()))
    }
}
