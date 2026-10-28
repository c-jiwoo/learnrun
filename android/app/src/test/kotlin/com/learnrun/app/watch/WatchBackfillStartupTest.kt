package com.learnrun.app.watch

import com.learnrun.core.data.watch.BackfillOutcome
import com.learnrun.core.data.watch.BackfillSweep
import com.learnrun.core.domain.model.GrantState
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
    private val opens = MutableStateFlow(1)
    private var now = 0L
    private var permission = GrantState.GRANTED
    private val gate = AppOpenSyncGate(elapsedRealtime = { now }) { permission }
    private val completions = MutableSharedFlow<RunCompleted>(extraBufferCapacity = 8)
    private val backfilled = mutableListOf<RunId>()
    private val scheduled = mutableListOf<RunId>()
    private var recentCalls = 0

    private fun TestScope.startup() =
        WatchBackfillStartup(
            accounts = accounts,
            opens = opens,
            refreshGate = gate,
            completions = completions,
            backfill = { backfilled += it },
            backfillRecent = { recentCalls++ },
            scheduleRetry = { scheduled += it },
            scope = backgroundScope,
        ).also { it.install() }

    @Test
    fun `최근 기록 보충이 실패해도 다음에 앱을 열 때 다시 본다`() =
        runTest {
            WatchBackfillStartup(
                accounts = accounts,
                opens = opens,
                refreshGate = gate,
                completions = completions,
                backfill = {},
                backfillRecent = { if (++recentCalls == 1) error("temporary failure") },
                scheduleRetry = {},
                scope = backgroundScope,
            ).install()
            accounts.value = accountA
            runCurrent()
            opens.value = 2
            runCurrent()
            assertEquals(1, recentCalls)
            now += AppOpenSyncGate.MIN_INTERVAL_MILLIS
            opens.value = 3
            runCurrent()

            assertEquals(2, recentCalls)
        }

    /** WatchModule과 같이 탐색 결과를 받고, 앱 복귀·계정·권한의 재조회 간격은 refreshGate가 정한다. */
    private fun TestScope.startupWithSweeps(vararg sweeps: BackfillSweep) =
        WatchBackfillStartup(
            accounts = accounts,
            opens = opens,
            refreshGate = gate,
            completions = completions,
            backfill = {},
            backfillRecent = { sweeps[minOf(recentCalls++, sweeps.lastIndex)] },
            scheduleRetry = {},
            scope = backgroundScope,
        ).also { it.install() }

    @Test
    fun `실패 결과를 남긴 탐색도 다음 재조회 시점에 다시 실행한다`() =
        runTest {
            startupWithSweeps(BackfillSweep(mapOf(run to BackfillOutcome.FAILED)), BackfillSweep(mapOf(run to BackfillOutcome.NO_GAP)))
            accounts.value = accountA
            runCurrent()
            opens.value = 2
            runCurrent()
            assertEquals(1, recentCalls)
            now += AppOpenSyncGate.MIN_INTERVAL_MILLIS
            opens.value = 3
            runCurrent()
            assertEquals(2, recentCalls)
        }

    @Test
    fun `공백만 남은 기록은 짧은 복귀에는 생략하고 다음 재조회 시점에 다시 탐색한다`() =
        runTest {
            startupWithSweeps(BackfillSweep(mapOf(run to BackfillOutcome.FILLED, otherRun to BackfillOutcome.NOTHING_NEW)))
            accounts.value = accountA
            runCurrent()
            opens.value = 2
            runCurrent()
            assertEquals(1, recentCalls)
            now += AppOpenSyncGate.MIN_INTERVAL_MILLIS
            opens.value = 3
            runCurrent()
            assertEquals(2, recentCalls)
        }

    @Test
    fun `계정 변경으로 중단된 탐색은 계정이 돌아오면 다시 실행하고 짧은 복귀는 생략한다`() =
        runTest {
            startupWithSweeps(BackfillSweep(emptyMap(), interrupted = true), BackfillSweep(mapOf(run to BackfillOutcome.NO_GAP)))
            accounts.value = accountA
            runCurrent()
            accounts.value = accountB
            runCurrent()
            accounts.value = accountA
            runCurrent()
            // A 중단, B 완료, A 재확인. 같은 A에서 짧게 복귀하면 추가 조회는 없다.
            opens.value = 2
            runCurrent()
            assertEquals(3, recentCalls)
            now += AppOpenSyncGate.MIN_INTERVAL_MILLIS
            opens.value = 3
            runCurrent()
            assertEquals(4, recentCalls)
        }

    @Test
    fun `3분 뒤 앱을 열면 최근 기록을 다시 채우고 계정이 바뀌면 바로 새 계정에서 본다`() =
        runTest {
            startup()

            accounts.value = accountA
            runCurrent()
            now += AppOpenSyncGate.MIN_INTERVAL_MILLIS
            opens.value = 2
            runCurrent()
            accounts.value = accountB
            runCurrent()

            assertEquals(3, recentCalls)
        }

    @Test
    fun `worker만 프로세스를 띄워 화면을 연 적이 없으면 최근 기록을 보지 않는다`() =
        runTest {
            opens.value = 0
            startup()

            accounts.value = accountA
            runCurrent()
            assertEquals(0, recentCalls)

            opens.value = 1
            runCurrent()
            assertEquals(1, recentCalls)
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
                opens = opens,
                refreshGate = gate,
                completions = completions,
                backfill = { backfilled += it },
                backfillRecent = {},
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
                opens = opens,
                refreshGate = gate,
                completions = completions,
                backfill = { error("health connect unavailable") },
                backfillRecent = {},
                scheduleRetry = { scheduled += it },
                scope = backgroundScope,
            ).install()
            runCurrent()

            completions.emit(RunCompleted(run, CompletionOrigin.LOCAL_FINISH))
            runCurrent()

            assertEquals(listOf(run), scheduled)
        }

    @Test
    fun `짧은 복귀는 생략하고 권한 변경과 기록 완료는 즉시 보충한다`() =
        runTest {
            startup()
            accounts.value = accountA
            runCurrent()
            opens.value = 2
            runCurrent()
            assertEquals(1, recentCalls)

            permission = GrantState.DENIED
            opens.value = 3
            runCurrent()
            permission = GrantState.GRANTED
            opens.value = 4
            runCurrent()
            assertEquals(2, recentCalls)

            completions.emit(RunCompleted(run, CompletionOrigin.LOCAL_FINISH))
            runCurrent()
            assertEquals(listOf(run), backfilled)
            assertEquals(listOf(run), scheduled)
        }
}
