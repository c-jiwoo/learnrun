package com.learnrun.core.map

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// 017 T006: 결과 화면과 달리기 화면이 같이 쓰는 카카오맵 사용 조건. 009 RouteMapSelector가 고르던 결과와 같아야 한다.
class KakaoMapAvailabilityTest {
    private val arm64 = listOf("arm64-v8a")
    private val armv7 = listOf("armeabi-v7a")

    @Test
    fun `플래그·키·초기화·ARM ABI가 모두 맞으면 쓸 수 있다`() {
        assertTrue(KakaoMapAvailability.usable(enabled = true, appKey = "key", sdkInitialized = true, abis = arm64))
        assertTrue(KakaoMapAvailability.usable(enabled = true, appKey = "key", sdkInitialized = true, abis = armv7))
        assertTrue(KakaoMapAvailability.usable(enabled = true, appKey = "key", sdkInitialized = true, abis = listOf("x86_64", "arm64-v8a")))
    }

    @Test
    fun `플래그가 꺼져 있으면 키가 있고 초기화돼 있어도 못 쓴다`() {
        assertFalse(KakaoMapAvailability.usable(enabled = false, appKey = "key", sdkInitialized = true, abis = arm64))
    }

    @Test
    fun `키가 비었거나 공백이면 못 쓴다`() {
        assertFalse(KakaoMapAvailability.usable(enabled = true, appKey = "", sdkInitialized = true, abis = arm64))
        assertFalse(KakaoMapAvailability.usable(enabled = true, appKey = "  ", sdkInitialized = true, abis = arm64))
    }

    @Test
    fun `초기화에 실패했으면 못 쓴다`() {
        assertFalse(KakaoMapAvailability.usable(enabled = true, appKey = "key", sdkInitialized = false, abis = arm64))
    }

    @Test
    fun `x86_64만 있거나 ABI 목록이 비었으면 못 쓴다`() {
        assertFalse(KakaoMapAvailability.usable(enabled = true, appKey = "key", sdkInitialized = true, abis = listOf("x86_64")))
        assertFalse(KakaoMapAvailability.usable(enabled = true, appKey = "key", sdkInitialized = true, abis = emptyList()))
    }

    @Test
    fun `JVM 테스트 빌드는 플래그가 꺼져 있어 못 쓴다`() {
        assertFalse(KakaoMapAvailability.current())
    }
}
