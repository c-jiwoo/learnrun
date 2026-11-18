package com.learnrun.wear.storage

import com.learnrun.core.domain.watch.AccountDeletionAck
import com.learnrun.core.domain.watch.DeleteAccountData
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** 013 T047 워치 쪽: 같은 삭제 요청을 여러 번 받아도 실시간 버퍼를 지운 상태로 만들고 같은 ID로 답한다. */
class WearAccountDeletionHandlerTest {
    @TempDir
    lateinit var dir: File

    private val buffer by lazy { BufferedWatchSampleStore(File(dir, "buffer.jsonl")) }
    private var measuring = false
    private val handler by lazy { WearAccountDeletionHandler(buffer, isMeasuring = { measuring }) }
    private val command = DeleteAccountData(WatchScenarios.DELETION_ID)

    private fun fill() {
        WatchScenarios.livePackets(WatchScenarios.RUN_ID, count = 3).forEach(buffer::add)
    }

    @Test
    fun `버퍼를 지운 뒤 같은 ID로 답하고 다시 받아도 같은 답이다`() =
        runTest {
            fill()

            assertEquals(AccountDeletionAck(WatchScenarios.DELETION_ID), handler.handle(command))

            assertFalse(buffer.hasPending())
            assertFalse(File(dir, "buffer.jsonl").exists())
            assertEquals(AccountDeletionAck(WatchScenarios.DELETION_ID), handler.handle(command))
        }

    @Test
    fun `protocol version이 맞지 않으면 지우지 않고 답하지 않는다`() =
        runTest {
            fill()

            assertNull(handler.handle(command.copy(protocolVersion = "2.0")))

            assertTrue(buffer.hasPending())
        }

    @Test
    fun `측정 중이면 지우지 않고 답하지 않으며 측정이 끝난 뒤 다시 받으면 지운다`() =
        runTest {
            fill()
            measuring = true

            assertNull(handler.handle(command))
            assertTrue(buffer.hasPending())

            measuring = false
            assertEquals(AccountDeletionAck(WatchScenarios.DELETION_ID), handler.handle(command))
            assertFalse(buffer.hasPending())
        }
}
