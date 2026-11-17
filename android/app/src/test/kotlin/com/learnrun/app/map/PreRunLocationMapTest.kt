package com.learnrun.app.map

import com.learnrun.core.domain.tracking.LocationFix
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// S15P31E104-683: 출발 전 카카오맵은 지금 위치를 안 뒤에 한 번만 띄운다.
class PreRunLocationMapTest {
    private val fix = LocationFix(0L, 37.5, 127.03, null, 5.0, null)

    @Test
    fun `위치를 받기 전에는 카카오맵을 띄우지 않는다`() {
        assertFalse(usesKakaoPreRunMap(available = true, started = false, location = null))
    }

    @Test
    fun `위치를 받으면 띄우고 위치가 사라져도 다시 만들지 않는다`() {
        assertTrue(usesKakaoPreRunMap(available = true, started = false, location = fix))
        assertTrue(usesKakaoPreRunMap(available = true, started = true, location = null))
    }

    @Test
    fun `카카오맵을 쓸 수 없으면 띄우지 않는다`() {
        assertFalse(usesKakaoPreRunMap(available = false, started = false, location = fix))
    }
}
