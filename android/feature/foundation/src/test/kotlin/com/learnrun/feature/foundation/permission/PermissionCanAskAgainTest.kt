package com.learnrun.feature.foundation.permission

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// FR-010. RequestMultiplePermissions 결과로 OS가 다시 물을 수 있는지 정한다.
class PermissionCanAskAgainTest {
    private val fine = "android.permission.ACCESS_FINE_LOCATION"
    private val coarse = "android.permission.ACCESS_COARSE_LOCATION"

    private fun rationale(vararg shown: String): (String) -> Boolean = { it in shown }

    @Test
    fun `빈 결과는 요청이 취소된 것이라 판정하지 않는다`() {
        assertNull(canAskAgainAfter(emptyMap(), rationale()))
    }

    @Test
    fun `정확·대략 중 하나만 허용해도 다시 물을 수 있다`() {
        assertEquals(true, canAskAgainAfter(mapOf(fine to false, coarse to true), rationale()))
    }

    @Test
    fun `거절 뒤 rationale이 있으면 다시 물을 수 있다`() {
        assertEquals(true, canAskAgainAfter(mapOf(fine to false, coarse to false), rationale(coarse)))
    }

    @Test
    fun `거절 뒤 rationale이 없으면 다시 묻지 않음이다`() {
        assertEquals(false, canAskAgainAfter(mapOf(fine to false, coarse to false), rationale()))
    }

    @Test
    fun `Activity가 없어 rationale을 못 보면 다시 물을 수 있다고 본다`() {
        assertEquals(true, canAskAgainAfter(mapOf(fine to false), null))
    }
}
