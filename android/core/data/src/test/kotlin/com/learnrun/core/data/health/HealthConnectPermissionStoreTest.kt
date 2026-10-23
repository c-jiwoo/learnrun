package com.learnrun.core.data.health

import com.learnrun.core.domain.model.GrantState
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HealthConnectPermissionStoreTest {
    private val source = FakeSource()
    private val store = HealthConnectPermissionStore(source)

    @Test
    fun `심박·체중·백그라운드 읽기 권한을 따로 읽는다`() =
        runTest {
            source.granted = setOf(HealthConnectPermissionStore.READ_HEART_RATE)

            val access = store.refresh()

            assertEquals(HealthConnectAccess(true, GrantState.GRANTED, GrantState.DENIED, GrantState.DENIED), access)
            assertEquals(access, store.observe().value)
        }

    @Test
    fun `Health Connect가 없으면 쓸 수 없음이고 권한은 모두 거절로 본다`() =
        runTest {
            source.available = false
            source.granted = HealthConnectPermissionStore.REQUESTED

            assertEquals(HealthConnectAccess.UNAVAILABLE, store.refresh())
        }

    @Test
    fun `권한 조회가 실패하면 쓸 수 없음으로 본다`() =
        runTest {
            source.failure = IllegalStateException("provider updating")

            assertEquals(HealthConnectAccess.UNAVAILABLE, store.refresh())
        }

    @Test
    fun `연결 상태 계산에는 심박·체중 권한만 넘긴다`() {
        val access = HealthConnectAccess(true, GrantState.DENIED, GrantState.GRANTED, GrantState.GRANTED)

        assertEquals(GrantState.DENIED, access.toGrants().heartRate)
        assertEquals(GrantState.GRANTED, access.toGrants().weight)
    }

    private class FakeSource : HealthConnectPermissionSource {
        var available = true
        var granted: Set<String> = emptySet()
        var failure: Exception? = null

        override fun isAvailable(): Boolean = available

        override suspend fun grantedPermissions(): Set<String> = failure?.let { throw it } ?: granted
    }
}
