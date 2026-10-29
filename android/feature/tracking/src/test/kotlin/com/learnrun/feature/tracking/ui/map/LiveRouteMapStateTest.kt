package com.learnrun.feature.tracking.ui.map

import com.learnrun.core.domain.model.Id
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

// 017 T038: 지도 오류는 run 단위로 기억한다. 같은 run이면 화면을 다시 만들어도 대체 화면을 유지하고, 새 run이면 풀린다(data-model 3절).
class LiveRouteMapStateTest {
    private val first = Id(UUID.fromString("00000000-0000-0000-0000-000000000001"))
    private val second = Id(UUID.fromString("00000000-0000-0000-0000-000000000002"))

    @Test
    fun `오류 전에는 어떤 run도 실패가 아니다`() {
        val failures = LiveRouteMapFailures()

        assertFalse(failures.isFailed(first))
        assertFalse(failures.isFailed(null))
    }

    @Test
    fun `오류가 난 run은 같은 holder를 다시 읽어도 계속 실패다`() {
        val failures = LiveRouteMapFailures()

        failures.markFailed(first)

        // 펼침·접기·화면 off/on·화면 재생성은 모두 같은 Singleton holder를 다시 읽는다.
        repeat(3) { assertTrue(failures.isFailed(first)) }
        assertEquals(first, failures.failedRun.value)
    }

    @Test
    fun `새 run은 이전 run의 오류를 이어받지 않는다`() {
        val failures = LiveRouteMapFailures()
        failures.markFailed(first)

        assertFalse(failures.isFailed(second))

        failures.markFailed(second)
        assertTrue(failures.isFailed(second))
        assertFalse(failures.isFailed(first))
    }
}
