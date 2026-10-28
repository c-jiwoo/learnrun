package com.learnrun.app.watch

import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class AppOpenSyncGateTest {
    private val accountA = Id(UUID.randomUUID())
    private val accountB = Id(UUID.randomUUID())
    private var now = 0L
    private var permission = GrantState.GRANTED
    private val gate = AppOpenSyncGate(elapsedRealtime = { now }) { permission }

    @Test
    fun `첫 조회는 즉시 하고 3분 직전은 생략하며 정확히 3분 뒤 다시 조회한다`() =
        runTest {
            assertTrue(gate.shouldSync(accountA))
            now = 179_999L
            assertFalse(gate.shouldSync(accountA))
            now++
            assertTrue(gate.shouldSync(accountA))
            assertFalse(gate.shouldSync(accountA))
        }

    @Test
    fun `계정을 바꾸면 간격 안에도 즉시 조회한다`() =
        runTest {
            assertTrue(gate.shouldSync(accountA))
            assertTrue(gate.shouldSync(accountB))
            assertTrue(gate.shouldSync(accountA))
        }

    @Test
    fun `권한이 없으면 조회하지 않고 허용되면 간격 안에도 즉시 조회한다`() =
        runTest {
            permission = GrantState.DENIED
            assertFalse(gate.shouldSync(accountA))
            permission = GrantState.GRANTED
            assertTrue(gate.shouldSync(accountA))
            permission = GrantState.DENIED
            assertFalse(gate.shouldSync(accountA))
            permission = GrantState.GRANTED
            assertTrue(gate.shouldSync(accountA))
        }

    @Test
    fun `체중과 심박의 조회 간격은 서로 막지 않는다`() =
        runTest {
            val other = AppOpenSyncGate(elapsedRealtime = { now }) { permission }
            assertTrue(gate.shouldSync(accountA))
            assertTrue(other.shouldSync(accountA))
        }
}
