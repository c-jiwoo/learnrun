package com.learnrun.app.watch

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.report.PendingReportFinalizer
import com.learnrun.feature.tracking.engine.ActiveRunSessionHolder
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

/** 013 US6 T043: 결과 pending은 종료 처리 전에 남기고, 달리는 중·복구 질문·측정 후 선택이 없을 때만 결과 화면으로 보낸다. */
class WatchResultCoordinatorTest {
    private val run = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000643"))
    private val other = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000743"))
    private val pending = FakePending()
    private val holder = ActiveRunSessionHolder()
    private val notified = mutableListOf<RunId>()
    private var recovery = false
    private var assessment = false
    private val pendingWhenFinalized = mutableListOf<List<RunId>>()
    private var finalizerFailure: Exception? = null
    private val finalizer =
        object : PendingReportFinalizer {
            override suspend fun finalize(runId: RunId) {
                pendingWhenFinalized += pending.all()
                finalizerFailure?.let { throw it }
            }
        }

    private var owned: (RunId) -> Boolean = { true }

    private fun coordinator() =
        WatchResultCoordinator(
            pending = pending,
            finalizer = finalizer,
            holder = holder,
            recoveryPending = { recovery },
            assessmentPending = { assessment },
            notify = { notified += it },
            ownsRun = { owned(it) },
        )

    @Test
    fun `다른 계정의 대기 결과로는 보내지 않고 남겨 둔다`() =
        runTest {
            pending.add(other)
            pending.add(run)
            owned = { it == run }

            coordinator().showIfIdle()

            assertEquals(run, holder.finishedRun.value)
            assertEquals(listOf(other), pending.all())
        }

    @Test
    fun `저장된 기록은 종료 처리 전에 pending에 남기고 알린 뒤 한가하면 결과 화면으로 보낸다`() =
        runTest {
            coordinator().onImported(run)

            assertEquals(listOf(listOf(run)), pendingWhenFinalized)
            assertEquals(listOf(run), notified)
            assertEquals(run, holder.finishedRun.value)
            assertTrue(pending.all().isEmpty())
        }

    @Test
    fun `종료 처리가 실패해도 알림과 결과 화면은 그대로 간다`() =
        runTest {
            finalizerFailure = IllegalStateException("dem unavailable")

            coordinator().onImported(run)

            assertEquals(listOf(run), notified)
            assertEquals(run, holder.finishedRun.value)
        }

    @Test
    fun `다른 결과를 보내는 중이면 pending에 두었다가 앱이 다시 앞에 올 때 보낸다`() =
        runTest {
            holder.markFinished(other)
            val coordinator = coordinator()

            coordinator.onImported(run)
            assertEquals(listOf(run), pending.all())
            assertEquals(other, holder.finishedRun.value)

            holder.consumeFinished(other)
            coordinator.showIfIdle()

            assertEquals(run, holder.finishedRun.value)
            assertTrue(pending.all().isEmpty())
        }

    @Test
    fun `이어 달리기 질문이나 측정 후 선택이 있으면 결과를 미룬다`() =
        runTest {
            recovery = true
            val coordinator = coordinator()
            coordinator.onImported(run)
            assertNull(holder.finishedRun.value)

            recovery = false
            assessment = true
            coordinator.showIfIdle()
            assertNull(holder.finishedRun.value)

            assessment = false
            coordinator.showIfIdle()
            assertEquals(run, holder.finishedRun.value)
        }

    private class FakePending : WatchResultPending {
        private val ids = linkedSetOf<RunId>()

        override fun all(): List<RunId> = ids.toList()

        override fun add(runId: RunId) {
            ids += runId
        }

        override fun remove(runId: RunId) {
            ids -= runId
        }
    }
}
