package com.learnrun.wear

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.data.watch.StoredWatchPrepStore
import com.learnrun.core.data.watch.StoredWatchRun
import com.learnrun.core.data.watch.StoredWatchRunState
import com.learnrun.core.data.watch.WatchMessageCodec
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.watch.AccountDeletionAck
import com.learnrun.core.domain.watch.DeleteAccountData
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.fixtures.watch.WatchScenarios
import com.learnrun.wear.storage.BufferedWatchSampleStore
import com.learnrun.wear.storage.StoredWatchRunStore
import com.learnrun.wear.storage.WearAccountDeletionHandler
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * T046 워치 쪽 계정 삭제. 실제 파일 저장소에서 같은 삭제 요청을 반복 수신해도 준비 정보·실시간 버퍼가 지워진 상태로 같은 ID를 ACK한다.
 * 미전송 WATCH 기록 보관 파일도 함께 지운다.
 */
@RunWith(AndroidJUnit4::class)
class WatchAccountDeletionTest {
    private lateinit var dir: File
    private lateinit var prep: StoredWatchPrepStore
    private lateinit var buffer: BufferedWatchSampleStore
    private lateinit var runs: StoredWatchRunStore
    private lateinit var handler: WearAccountDeletionHandler

    @Before
    fun setUp() {
        dir =
            File(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir, "deletion-test").apply {
                deleteRecursively()
                mkdirs()
            }
        prep = StoredWatchPrepStore(dir)
        buffer = BufferedWatchSampleStore(File(dir, BufferedWatchSampleStore.FILE_NAME))
        runs = StoredWatchRunStore(File(dir, StoredWatchRunStore.DIRECTORY))
        handler = WearAccountDeletionHandler(prep, buffer) { runs.clear() }
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private suspend fun fill() {
        val p = WatchScenarios.watchPrep()
        prep.write(WatchPrepEnvelope(p.request, p.snapshot, WatchScenarios.STARTED_AT))
        WatchScenarios.livePackets(WatchScenarios.RUN_ID, count = 5).forEach(buffer::add)
        val tracking =
            Tracking.empty().copy(
                endedAt = WatchScenarios.STARTED_AT.plusSeconds(600),
                elapsedMs = 600_000,
                movingMs = 600_000,
                distanceMeters = 2_000.0,
                trackingEndReason = TrackingEndReason.USER,
                trackingRuleVersion = "tracking-1",
            )
        runs.save(
            StoredWatchRun(
                WatchPrepEnvelope(p.request, p.snapshot, WatchScenarios.STARTED_AT),
                WatchScenarios.STARTED_AT,
                StoredWatchRunState.COMPLETED,
                tracking,
                null,
            ),
        )
    }

    private fun command(version: String = com.learnrun.core.domain.watch.WatchProtocol.VERSION): DeleteAccountData =
        checkNotNull(
            WatchMessageCodec.decode(checkNotNull(WatchMessageCodec.encode(DeleteAccountData(WatchScenarios.DELETION_ID, version)))),
        ) as DeleteAccountData

    @Test
    fun repeatedDeletionRequestsClearOnceAndAckTheSameId() =
        runBlocking {
            fill()

            val first = handler.handle(command())
            val second = handler.handle(command())

            assertEquals(AccountDeletionAck(WatchScenarios.DELETION_ID), first)
            assertEquals(first, second)
            assertNull((StoredWatchPrepStore(dir).read() as DomainResult.Success).value)
            assertFalse(BufferedWatchSampleStore(File(dir, BufferedWatchSampleStore.FILE_NAME)).hasPending())
            assertTrue(StoredWatchRunStore(File(dir, StoredWatchRunStore.DIRECTORY)).list().isEmpty())
            assertTrue(dir.listFiles().orEmpty().none { it.name.startsWith("watch_") })
        }

    @Test
    fun incompatibleRequestKeepsEverything() =
        runBlocking {
            fill()

            assertNull(handler.handle(command(version = "2.0")))

            assertTrue((StoredWatchPrepStore(dir).read() as DomainResult.Success).value != null)
            assertTrue(BufferedWatchSampleStore(File(dir, BufferedWatchSampleStore.FILE_NAME)).hasPending())
            assertEquals(1, StoredWatchRunStore(File(dir, StoredWatchRunStore.DIRECTORY)).list().size)
        }
}
