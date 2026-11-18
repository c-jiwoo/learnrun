package com.learnrun.core.map

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// 009 T082·017 T005: 플래그와 키, 기기 ABI에 따라 KakaoMapSdk.init을 부르는지 본다. 실제 SDK 대신 기록용 람다를 넘긴다.
class KakaoMapInitializerTest {
    private val armAbis = listOf("arm64-v8a", "armeabi-v7a")
    private val calls = mutableListOf<String>()
    private val sdkInit: (String) -> Unit = { key -> calls += key }

    @Test
    fun `플래그가 꺼져 있으면 키가 있어도 init을 부르지 않는다`() {
        val result = KakaoMapInitializer.initialize(enabled = false, appKey = "abc123", abis = armAbis, sdkInit = sdkInit)

        assertFalse(result)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `키가 비어 있으면 플래그가 켜져 있어도 init을 부르지 않는다`() {
        val result = KakaoMapInitializer.initialize(enabled = true, appKey = "  ", abis = armAbis, sdkInit = sdkInit)

        assertFalse(result)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `SDK가 지원하지 않는 ABI면 init을 부르지 않는다`() {
        val result = KakaoMapInitializer.initialize(enabled = true, appKey = "abc123", abis = listOf("x86_64"), sdkInit = sdkInit)

        assertFalse(result)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `플래그가 켜져 있고 키가 있으면 ARM 기기에서 init을 한 번 부른다`() {
        val result = KakaoMapInitializer.initialize(enabled = true, appKey = "abc123", abis = armAbis, sdkInit = sdkInit)

        assertTrue(result)
        assertEquals(listOf("abc123"), calls)
    }

    @Test
    fun `init이 예외를 던지면 실패로 돌려주고 앱을 죽이지 않는다`() {
        val result =
            KakaoMapInitializer.initialize(enabled = true, appKey = "abc123", abis = armAbis) {
                throw UnsatisfiedLinkError("no native lib")
            }

        assertFalse(result)
    }
}
