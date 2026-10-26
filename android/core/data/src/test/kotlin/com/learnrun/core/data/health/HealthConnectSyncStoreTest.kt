package com.learnrun.core.data.health

import com.learnrun.core.domain.model.Id
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.UUID

class HealthConnectSyncStoreTest {
    private val a = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d0000a028"))
    private val b = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d0000b028"))

    @Test
    fun `동기화 토큰은 계정마다 따로 두고 계정 삭제 때 지운다`() {
        val store = HealthConnectSyncStore()
        store.saveWeightToken(a, "ta")

        assertEquals("ta", store.weightToken(a))
        assertNull(store.weightToken(b))

        store.clear(a)
        assertNull(store.weightToken(a))
    }
}
