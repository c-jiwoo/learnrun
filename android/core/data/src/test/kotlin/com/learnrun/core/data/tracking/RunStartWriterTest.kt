package com.learnrun.core.data.tracking

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T029: run 생성과 첫 세션 행은 한 Room 트랜잭션이다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunStartWriterTest {
    private lateinit var store: TrackingStore
    private lateinit var writer: RunStartWriter

    @Before
    fun setUp() {
        store = TrackingStore()
        writer = RunStartWriter(store.account.databases, store.runs)
    }

    @After
    fun tearDown() = store.close()

    @Test
    fun `run과 첫 세션 행을 같이 저장한다`() =
        runTest {
            val saved = writer.start(TrackingStarts.maintenance25Min()) { record -> store.session(record.id) }

            val record = (saved as DomainResult.Success).value
            assertEquals(
                record.id,
                store.runs
                    .observe(record.id)
                    .first()!!
                    .id,
            )
            assertEquals(record.id, store.writer.active()!!.runId)
        }

    @Test
    fun `세션 행 저장이 실패하면 run도 남지 않는다`() =
        runTest {
            store.account.failOn("run_sessions")

            val failed = writer.start(TrackingStarts.maintenance25Min()) { record -> store.session(record.id) }

            assertTrue((failed as DomainResult.Failure).error is DomainError.Unavailable)
            assertNull(store.runs.observe(TrackingStarts.RUN_ID).first())
            assertNull(store.writer.active())
        }

    @Test
    fun `진행 중 세션이 있으면 새 run을 만들지 않는다`() =
        runTest {
            writer.start(TrackingStarts.maintenance25Min()) { record -> store.session(record.id) }

            val second =
                writer.start(TrackingStarts.maintenance25Min(runId = TrackingStore.OTHER_RUN_ID)) { record -> store.session(record.id) }

            assertEquals(DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "runSession")), second)
            assertNull(store.runs.observe(TrackingStore.OTHER_RUN_ID).first())
        }
}
