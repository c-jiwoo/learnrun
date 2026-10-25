package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files

/** 새 저장소 인스턴스로 다시 읽어, ACK 근거가 메모리가 아닌 영구 파일임을 검증한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StoredWatchPrepStoreTest {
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
