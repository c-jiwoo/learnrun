package com.learnrun.wear.storage

import com.learnrun.core.data.watch.WatchPrepStore
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.watch.AccountDeletionAck
import com.learnrun.core.domain.watch.DeleteAccountData
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** 013 T047 워치 쪽: 같은 삭제 요청을 여러 번 받아도 준비값·버퍼를 지운 상태로 만들고 같은 ID로 답한다. */
class WearAccountDeletionHandlerTest {
    @TempDir
    lateinit var dir: File

    private val prep = MemoryPrepStore()
    private val buffer by lazy { BufferedWatchSampleStore(File(dir, "buffer.jsonl")) }
    private var recordsCleared = 0
    private val handler by lazy { WearAccountDeletionHandler(prep, buffer) { recordsCleared++ } }
    private val command = DeleteAccountData(WatchScenarios.DELETION_ID)

    private fun fill() {
        val p = WatchScenarios.watchPrep()
        prep.saved = WatchPrepEnvelope(p.request, p.snapshot, WatchScenarios.STARTED_AT)
        WatchScenarios.livePackets(WatchScenarios.RUN_ID, count = 3).forEach(buffer::add)
    }

    @Test
    fun `준비값·버퍼·기록을 모두 지운 뒤 같은 ID로 답하고 다시 받아도 같은 답이다`() =
        runTest {
            fill()

            assertEquals(AccountDeletionAck(WatchScenarios.DELETION_ID), handler.handle(command))

            assertNull(prep.saved)
            assertFalse(buffer.hasPending())
            assertFalse(File(dir, "buffer.jsonl").exists())
            assertEquals(1, recordsCleared)

            assertEquals(AccountDeletionAck(WatchScenarios.DELETION_ID), handler.handle(command))
            assertEquals(2, recordsCleared)
        }

    @Test
    fun `protocol version이 맞지 않으면 지우지 않고 답하지 않는다`() =
        runTest {
            fill()

            assertNull(handler.handle(command.copy(protocolVersion = "2.0")))

            assertTrue(prep.saved != null)
            assertTrue(buffer.hasPending())
            assertEquals(0, recordsCleared)
        }

    @Test
    fun `준비값을 지우지 못하면 답하지 않고 다음 요청에서 다시 지운다`() =
        runTest {
            fill()
            prep.failClear = true

            assertNull(handler.handle(command))
            assertFalse(buffer.hasPending())

            prep.failClear = false
            assertEquals(AccountDeletionAck(WatchScenarios.DELETION_ID), handler.handle(command))
            assertNull(prep.saved)
        }

    private class MemoryPrepStore : WatchPrepStore {
        var saved: WatchPrepEnvelope? = null
        var failClear = false

        override suspend fun read(): DomainResult<WatchPrepEnvelope?> = DomainResult.Success(saved)

        override suspend fun write(envelope: WatchPrepEnvelope): DomainResult<Unit> {
            saved = envelope
            return DomainResult.Success(Unit)
        }

        override suspend fun clear(): DomainResult<Unit> {
            if (failClear) return DomainResult.Failure(DomainError.Unavailable())
            saved = null
            return DomainResult.Success(Unit)
        }
    }
}
