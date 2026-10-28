package com.learnrun.app.watch

import com.learnrun.core.data.health.WeightImportOutcome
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
    private val imported = mutableListOf<Id>()

    @Test
    fun `계정 DB가 열리면 기다리지 않고 바로 체중을 가져오고 계정이 바뀌면 다시 가져온다`() =
        runTest {
            HealthConnectStartupSync(
                accounts = accounts,
                opens = opens,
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
    fun `앱이 백그라운드에서 돌아올 때마다 열린 계정으로 다시 가져온다`() =
        runTest {
            HealthConnectStartupSync(
                accounts = accounts,
                opens = opens,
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
}
