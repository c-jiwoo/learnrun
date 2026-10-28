package com.learnrun.app.watch

import com.learnrun.core.data.watch.BackfillOutcome
import com.learnrun.core.data.watch.BackfillSweep
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunCompleted
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

class WatchBackfillStartupTest {
    private val accountA = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d0000a026"))
    private val accountB = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d0000b026"))
    private val run = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000026"))
    private val otherRun = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000126"))
    private val accounts = MutableStateFlow<Id?>(null)
    private val completions = MutableSharedFlow<RunCompleted>(extraBufferCapacity = 8)
    private val backfilled = mutableListOf<RunId>()
    private val scheduled = mutableListOf<RunId>()
    private var recentCalls = 0

    private fun TestScope.startup() =
        WatchBackfillStartup(
            accounts = accounts,
            completions = completions,
            backfill = { backfilled += it },
            backfillRecent = {
                recentCalls++
                true
            },
            scheduleRetry = { scheduled += it },
            scope = backgroundScope,
        ).also { it.install() }

    @Test
    fun `최근 기록 보충이 실패한 계정은 다시 열리면 재시도한다`() =
        runTest {
            WatchBackfillStartup(
                accounts = accounts,
                completions = completions,
                backfill = {},
                backfillRecent = {
                    if (++recentCalls == 1) error("temporary failure")
                    true
                },
                scheduleRetry = {},
                scope = backgroundScope,
            ).install()
            accounts.value = accountA
            runCurrent()
            accounts.value = null
            runCurrent()
            accounts.value = accountA
            runCurrent()

            assertEquals(2, recentCalls)
        }

    @Test
    fun `최근 기록 보충이 다시 볼 일을 남기면 계정이 다시 열릴 때 재시도한다`() =
        runTest {
            WatchBackfillStartup(
                accounts = accounts,
                completions = completions,
                backfill = {},
                backfillRecent = { ++recentCalls > 1 },
                scheduleRetry = {},
                scope = backgroundScope,
            ).install()
            accounts.value = accountA
            runCurrent()
            accounts.value = null
            runCurrent()
            accounts.value = accountA
            runCurrent()
            accounts.value = null
            runCurrent()
            accounts.value = accountA
            runCurrent()

            assertEquals(2, recentCalls)
        }

    /** WatchModule과 같이 [BackfillSweep.complete]로 완료를 판정한다. */
    private fun TestScope.startupWithSweeps(vararg sweeps: BackfillSweep) =
        WatchBackfillStartup(
            accounts = accounts,
            completions = completions,
            backfill = {},
            backfillRecent = { sweeps[minOf(recentCalls++, sweeps.lastIndex)].complete },
            scheduleRetry = {},
            scope = backgroundScope,
        ).also { it.install() }

    @Test
    fun `공백만 남은 기록이 있어도 같은 계정이 다시 열릴 때 전체 탐색을 다시 돌리지 않는다`() =
        runTest {
            startupWithSweeps(BackfillSweep(mapOf(run to BackfillOutcome.FILLED, otherRun to BackfillOutcome.NOTHING_NEW)))
            accounts.value = accountA
            runCurrent()
            accounts.value = null
            runCurrent()
            accounts.value = accountA
            runCurrent()

            assertEquals(1, recentCalls)
        }

    @Test
    fun `탐색 중 계정이 바뀌어 중단됐으면 그 계정이 다시 열릴 때 다시 탐색한다`() =
        runTest {
            startupWithSweeps(BackfillSweep(emptyMap(), interrupted = true), BackfillSweep(mapOf(run to BackfillOutcome.NO_GAP)))
            accounts.value = accountA
            runCurrent()
            accounts.value = accountB
            runCurrent()
            accounts.value = accountA
            runCurrent()
            accounts.value = accountB
            runCurrent()
            accounts.value = accountA
            runCurrent()

            // A 중단, B 완료, A 완료. 이후 두 계정 모두 다시 탐색하지 않는다.
            assertEquals(3, recentCalls)
        }

    @Test
    fun `계정 DB가 열리면 계정마다 한 번 최근 기록을 다시 채운다`() =
        runTest {
            startup()

            accounts.value = accountA
            runCurrent()
            accounts.value = null
            runCurrent()
            accounts.value = accountA
            runCurrent()
            accounts.value = accountB
            runCurrent()

            assertEquals(2, recentCalls)
        }

    @Test
    fun `이 기기에서 끝내거나 워치에서 넘겨받은 기록은 바로 채우고 10분 뒤 다시 본다`() =
        runTest {
            startup()
            runCurrent()

            completions.emit(RunCompleted(run, CompletionOrigin.LOCAL_FINISH))
            completions.emit(RunCompleted(run, CompletionOrigin.WATCH_TRANSFER))
            runCurrent()

            assertEquals(listOf(run, run), backfilled)
            assertEquals(listOf(run, run), scheduled)
        }

    @Test
    fun `10분 뒤 예약이 실패해도 다음 완료 이벤트를 계속 받는다`() =
        runTest {
            var attempts = 0
            WatchBackfillStartup(
                accounts = accounts,
                completions = completions,
                backfill = { backfilled += it },
                backfillRecent = { true },
                scheduleRetry = {
                    if (++attempts == 1) error("WorkManager is not initialized")
                    scheduled += it
                },
                scope = backgroundScope,
            ).install()
            runCurrent()

            completions.emit(RunCompleted(run, CompletionOrigin.LOCAL_FINISH))
            completions.emit(RunCompleted(run, CompletionOrigin.LOCAL_FINISH))
            runCurrent()

            assertEquals(listOf(run, run), backfilled)
            assertEquals(listOf(run), scheduled)
        }

    @Test
    fun `다른 기기에서 내려받은 기록은 이 기기에서 채우지 않는다`() =
        runTest {
            startup()
            runCurrent()

            completions.emit(RunCompleted(run, CompletionOrigin.SYNC_RESTORE))
            runCurrent()

            assertEquals(emptyList<RunId>(), backfilled)
            assertEquals(emptyList<RunId>(), scheduled)
        }

    @Test
    fun `바로 채우기가 실패해도 다시 볼 예약은 건다`() =
        runTest {
            WatchBackfillStartup(
                accounts = accounts,
                completions = completions,
                backfill = { error("health connect unavailable") },
                backfillRecent = { true },
                scheduleRetry = { scheduled += it },
                scope = backgroundScope,
            ).install()
            runCurrent()

            completions.emit(RunCompleted(run, CompletionOrigin.LOCAL_FINISH))
            runCurrent()

            assertEquals(listOf(run), scheduled)
        }
}
