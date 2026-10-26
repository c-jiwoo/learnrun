package com.learnrun.app.watch

import com.learnrun.app.watch.WatchSyncAttempt.Decision
import com.learnrun.core.data.watch.BackfillOutcome
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

class WatchSyncAttemptTest {
    private val run = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000126"))
    private val backfilled = mutableListOf<RunId>()

    private fun attempt(
        granted: Boolean = true,
        outcome: suspend (RunId) -> BackfillOutcome,
    ) = WatchSyncAttempt(
        backgroundGranted = { granted },
        backfill = { runId ->
            backfilled += runId
            outcome(runId)
        },
    )

    @Test
    fun `조회나 저장에 실패하면 최대 횟수 전까지 다시 시도한다`() =
        runTest {
            val attempt = attempt { BackfillOutcome.FAILED }

            assertEquals(Decision.RETRY, attempt.run(run, 0))
            assertEquals(Decision.RETRY, attempt.run(run, WatchSyncAttempt.MAX_ATTEMPTS - 2))
            assertEquals(Decision.DONE, attempt.run(run, WatchSyncAttempt.MAX_ATTEMPTS - 1))
        }

    @Test
    fun `예외도 실패로 보고 다시 시도한다`() =
        runTest {
            val attempt = attempt { error("health connect unavailable") }

            assertEquals(Decision.RETRY, attempt.run(run, 0))
        }

    @Test
    fun `권한 없음이나 채울 것 없음은 다시 시도하지 않는다`() =
        runTest {
            assertEquals(Decision.DONE, attempt { BackfillOutcome.NO_PERMISSION }.run(run, 0))
            assertEquals(Decision.DONE, attempt { BackfillOutcome.NOTHING_NEW }.run(run, 0))
            assertEquals(Decision.DONE, attempt { BackfillOutcome.FILLED }.run(run, 0))
        }

    @Test
    fun `백그라운드 읽기 권한이 없으면 읽지 않고 끝낸다`() =
        runTest {
            val attempt = attempt(granted = false) { BackfillOutcome.FAILED }

            assertEquals(Decision.DONE, attempt.run(run, 0))
            assertEquals(emptyList<RunId>(), backfilled)
        }
}
