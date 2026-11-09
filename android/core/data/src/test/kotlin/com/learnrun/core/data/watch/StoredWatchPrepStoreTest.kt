package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.watch.WatchPrepAck
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.time.ZoneId

/** 새 저장소 인스턴스로 다시 읽어, ACK 근거가 메모리가 아닌 영구 파일임을 검증한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StoredWatchPrepStoreTest {
    @Test fun `여정 준비를 파일에서 다시 읽어도 시작 당시 목표와 여정이 보존된다`() =
        runTest {
            val directory = Files.createTempDirectory("watch-journey-prep").toFile()
            try {
                val prep = WatchScenarios.watchPrep()
                val snapshot =
                    prep.snapshot.copy(
                        journeyId = prep.snapshot.ladderId,
                        journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                        stageRuleVersion = "stage-2.0.0",
                    )
                val envelope =
                    WatchPrepEnvelope(
                        prep.request.copy(start = prep.request.start.copy(startSnapshot = snapshot)),
                        snapshot,
                        WatchScenarios.STARTED_AT,
                    )
                assertEquals(DomainResult.Success(Unit), StoredWatchPrepStore(directory).write(envelope))
                assertEquals(envelope, StoredWatchPrepStore(directory).read().getOrNull())
            } finally {
                directory.deleteRecursively()
            }
        }

    @Test fun `빈 저장소는 null이고 저장 후 새 인스턴스에서도 같은 준비값을 읽는다`() =
        runTest {
            val directory = Files.createTempDirectory("watch-prep-test").toFile()
            try {
                val prep = WatchScenarios.watchPrep()
                val envelope = WatchPrepEnvelope(prep.request, prep.snapshot, WatchScenarios.STARTED_AT)
                assertEquals(DomainResult.Success(null), StoredWatchPrepStore(directory).read())
                assertEquals(DomainResult.Success(Unit), StoredWatchPrepStore(directory).write(envelope))
                assertEquals(envelope, StoredWatchPrepStore(directory).read().getOrNull())
            } finally {
                directory.deleteRecursively()
            }
        }

    @Test fun `디코딩할 수 없는 파일은 이전 값 없음으로 보고 새 준비값으로 덮어쓴다`() =
        runTest {
            val directory = Files.createTempDirectory("watch-prep-corrupt").toFile()
            try {
                File(directory, "watch_prerun.json").writeText("""{"type":"prep","payload":{"broken":true}""")
                val store = StoredWatchPrepStore(directory)
                assertEquals(DomainResult.Success(null), store.read())
                val prep = WatchScenarios.watchPrep()
                val envelope = WatchPrepEnvelope(prep.request, prep.snapshot, WatchScenarios.STARTED_AT)
                val receiver = WatchPrepReceiver(store, FixedClock(WatchScenarios.STARTED_AT, ZoneId.of("Asia/Seoul")))
                assertEquals(DomainResult.Success(WatchPrepAck(prep.snapshot.runId)), receiver.receive(envelope))
                assertEquals(envelope, StoredWatchPrepStore(directory).read().getOrNull())
            } finally {
                directory.deleteRecursively()
            }
        }

    @Test fun `지우면 새 인스턴스에서도 없고 다시 지워도 성공이다`() =
        runTest {
            val directory = Files.createTempDirectory("watch-prep-clear").toFile()
            try {
                val prep = WatchScenarios.watchPrep()
                val envelope = WatchPrepEnvelope(prep.request, prep.snapshot, WatchScenarios.STARTED_AT)
                StoredWatchPrepStore(directory).write(envelope)

                assertEquals(DomainResult.Success(Unit), StoredWatchPrepStore(directory).clear())

                assertEquals(DomainResult.Success(null), StoredWatchPrepStore(directory).read())
                assertEquals(DomainResult.Success(Unit), StoredWatchPrepStore(directory).clear())
            } finally {
                directory.deleteRecursively()
            }
        }

    @Test fun `파일을 만들 수 없는 경로는 보관 실패다`() =
        runTest {
            val parentFile = Files.createTempFile("watch-prep-unwritable", ".tmp").toFile()
            try {
                val prep = WatchScenarios.watchPrep()
                assertTrue(
                    StoredWatchPrepStore(
                        parentFile,
                    ).write(WatchPrepEnvelope(prep.request, prep.snapshot, WatchScenarios.STARTED_AT)) is DomainResult.Failure,
                )
            } finally {
                parentFile.delete()
            }
        }
}
