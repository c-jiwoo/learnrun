package com.learnrun.core.map

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// S15P31E104-650: 지도 pause 덮개. 그림 뜨기가 끝나면 덮개를 깔고 그때만 지도 틀을 숨긴다.
class MapPauseCoverTest {
    private val cover = MapPauseCover()

    @Test
    fun `pause 뒤 그림이 오면 덮개를 깐다`() {
        val token = cover.pause()

        assertFalse(cover.shown)
        assertTrue(cover.cover(token, null))
        assertTrue(cover.shown)
        // 그림을 못 떴으면 바탕색 덮개다.
        assertNull(cover.snapshot)
    }

    @Test
    fun `그림이 오기 전에 resume하면 늦게 온 그림은 버린다`() {
        val token = cover.pause()
        cover.resume()

        assertFalse(cover.cover(token, null))
        assertFalse(cover.shown)
    }

    @Test
    fun `resume하면 덮개를 걷는다`() {
        cover.cover(cover.pause(), null)

        cover.resume()

        assertFalse(cover.shown)
        assertNull(cover.snapshot)
    }

    @Test
    fun `같은 pause의 두 번째 결과(시간 초과 뒤 도착)는 무시한다`() {
        val token = cover.pause()
        assertTrue(cover.cover(token, null))

        assertFalse(cover.cover(token, null))
    }

    @Test
    fun `이전 pause 결과는 새 pause 덮개를 깔지 않는다`() {
        val old = cover.pause()
        cover.resume()
        val current = cover.pause()

        assertFalse(cover.cover(old, null))
        assertTrue(cover.cover(current, null))
    }
}
