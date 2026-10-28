package com.learnrun.app.watch

import com.learnrun.core.data.health.WeightImportOutcome
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

class HealthConnectStartupSyncTest {
    private val accountA = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d0000a030"))
    private val accountB = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d0000b030"))
    private val accounts = MutableStateFlow<Id?>(null)
    private val opens = MutableStateFlow(1)
    private var now = 0L
    private var permission = GrantState.GRANTED
    private val gate = AppOpenSyncGate(elapsedRealtime = { now }) { permission }
    private val imported = mutableListOf<Id>()

    @Test
    fun `계정 DB가 열리면 기다리지 않고 바로 체중을 가져오고 계정이 바뀌면 다시 가져온다`() =
        runTest {
            HealthConnectStartupSync(
                accounts = accounts,
                opens = opens,
                refreshGate = gate,
                importWeights = {
                    imported += it
                    WeightImportOutcome.IMPORTED
                },
                scope = backgroundScope,
            ).install()
            runCurrent()
            assertEquals(emptyList<Id>(), imported)

            accounts.value = accountA
            runCurrent()
            assertEquals(listOf(accountA), imported)

            accounts.value = null
            accounts.value = accountB
            runCurrent()
            assertEquals(listOf(accountA, accountB), imported)
        }

    @Test
    fun `가져오기가 실패해도 다음 계정 열림을 계속 받는다`() =
        runTest {
            var calls = 0
            HealthConnectStartupSync(
                accounts = accounts,
                opens = opens,
                refreshGate = gate,
                importWeights = {
                    if (++calls == 1) error("health connect unavailable")
                    imported += it
                    WeightImportOutcome.NOTHING_NEW
                },
                scope = backgroundScope,
            ).install()
            accounts.value = accountA
            runCurrent()
            accounts.value = accountB
            runCurrent()

            assertEquals(listOf(accountB), imported)
        }

    @Test
    fun `3분이 지나 백그라운드에서 돌아오면 열린 계정으로 다시 가져온다`() =
        runTest {
            HealthConnectStartupSync(
                accounts = accounts,
                opens = opens,
                refreshGate = gate,
                importWeights = {
                    imported += it
                    WeightImportOutcome.NOTHING_NEW
                },
                scope = backgroundScope,
            ).install()
            accounts.value = accountA
            runCurrent()

            now += AppOpenSyncGate.MIN_INTERVAL_MILLIS
            opens.value = 2
            runCurrent()
            now += AppOpenSyncGate.MIN_INTERVAL_MILLIS
            opens.value = 3
            runCurrent()

            assertEquals(listOf(accountA, accountA, accountA), imported)
        }

    @Test
    fun `worker만 프로세스를 띄워 화면을 연 적이 없으면 가져오지 않고 처음 열 때 한 번 가져온다`() =
        runTest {
            opens.value = 0
            HealthConnectStartupSync(
                accounts = accounts,
                opens = opens,
                refreshGate = gate,
                importWeights = {
                    imported += it
                    WeightImportOutcome.IMPORTED
                },
                scope = backgroundScope,
            ).install()
            accounts.value = accountA
            runCurrent()
            assertEquals(emptyList<Id>(), imported)

            opens.value = 1
            runCurrent()
            assertEquals(listOf(accountA), imported)
        }

    @Test
    fun `짧은 복귀는 생략하지만 권한 허용 뒤 복귀는 즉시 가져온다`() =
        runTest {
            HealthConnectStartupSync(
                accounts = accounts,
                opens = opens,
                refreshGate = gate,
                importWeights = {
                    imported += it
                    WeightImportOutcome.NOTHING_NEW
                },
                scope = backgroundScope,
            ).install()
            accounts.value = accountA
            runCurrent()
            opens.value = 2
            runCurrent()
            assertEquals(listOf(accountA), imported)

            permission = GrantState.DENIED
            opens.value = 3
            runCurrent()
            permission = GrantState.GRANTED
            opens.value = 4
            runCurrent()
            assertEquals(listOf(accountA, accountA), imported)
        }
}
