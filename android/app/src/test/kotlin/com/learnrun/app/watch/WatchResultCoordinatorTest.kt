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
                pendingWhenFinalized += pending.ids()
                finalizerFailure?.let { throw it }
            }
        }

    private var owned: (RunId) -> Boolean = { true }
    private val ownerA = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000415"))
    private val ownerB = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000416"))
    private var account: Id? = ownerA

    private fun coordinator() =
        WatchResultCoordinator(
            pending = pending,
            finalizer = finalizer,
            holder = holder,
            recoveryPending = { recovery },
            assessmentPending = { assessment },
            notify = { notified += it },
            currentAccount = { account },
            ownsRun = { owned(it) },
        )

    @Test
    fun `대기 결과에 저장한 계정을 남기고 다른 계정의 결과로는 보내지 않는다`() =
        runTest {
            account = ownerB
            pending.add(other, ownerB)
            account = ownerA
            coordinator().onImported(run)

            assertEquals(run, holder.finishedRun.value)
            assertEquals(listOf(PendingWatchResult(other, ownerB)), pending.all())

            // B로 바꾸면 B의 결과를 보낸다.
            holder.consumeFinished(run)
            account = ownerB
            coordinator().showIfIdle()
            assertEquals(other, holder.finishedRun.value)
        }

    @Test
    fun `계정을 같이 두기 전 항목은 지금 계정 기록이면 보내고 아니면 버린다`() =
        runTest {
            pending.add(other, null)
            pending.add(run, null)
            owned = { it == run }

            // 계정 DB가 닫혀 있으면 누구 결과인지 판단하지 않고 그대로 둔다.
            account = null
            coordinator().showIfIdle()
            assertNull(holder.finishedRun.value)
            assertEquals(listOf(other, run), pending.ids())

            account = ownerA
            coordinator().showIfIdle()

            assertEquals(run, holder.finishedRun.value)
            // 주인을 알 수 없는 다른 계정 항목은 영구히 남지 않게 버린다.
            assertTrue(pending.ids().isEmpty())
        }

    @Test
    fun `계정을 지우면 그 계정의 대기 결과를 지운다`() =
        runTest {
            pending.add(run, ownerA)
            pending.add(other, ownerB)

            coordinator().onAccountDeleted(ownerA)

            assertEquals(listOf(other), pending.ids())
        }

    @Test
    fun `저장된 기록은 종료 처리 전에 pending에 남기고 알린 뒤 한가하면 결과 화면으로 보낸다`() =
        runTest {
            coordinator().onImported(run)

            assertEquals(listOf(listOf(run)), pendingWhenFinalized)
            assertEquals(listOf(run), notified)
            assertEquals(run, holder.finishedRun.value)
            assertTrue(pending.ids().isEmpty())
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
            assertEquals(listOf(run), pending.ids())
            assertEquals(other, holder.finishedRun.value)

            holder.consumeFinished(other)
            coordinator.showIfIdle()

            assertEquals(run, holder.finishedRun.value)
            assertTrue(pending.ids().isEmpty())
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
        private val items = linkedMapOf<RunId, Id?>()

        override fun all(): List<PendingWatchResult> = items.map { (runId, owner) -> PendingWatchResult(runId, owner) }

        fun ids(): List<RunId> = items.keys.toList()

        override fun add(
            runId: RunId,
            owner: Id?,
        ) {
            items[runId] = owner
        }

        override fun remove(runId: RunId) {
            items -= runId
        }

        override fun removeOwner(owner: Id) {
            items.entries.removeIf { it.value == owner }
        }
    }
}
