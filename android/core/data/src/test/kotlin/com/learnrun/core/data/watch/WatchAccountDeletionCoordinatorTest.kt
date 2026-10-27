package com.learnrun.core.data.watch

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.watch.AccountDeletionAck
import com.learnrun.core.domain.watch.DeleteAccountData
import com.learnrun.core.domain.watch.WatchDeletionState
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.watch.FakeWatchDataLayer
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.ZoneId
import java.util.UUID

/** 013 T047 phone 쪽: 오프라인 계정 삭제 요청이 ACK까지 남고, 재연결·backoff로 같은 ID를 다시 보내며, 같은 ID의 ACK에만 지워진다. */
class WatchAccountDeletionCoordinatorTest {
    private val clock = FixedClock(WatchScenarios.STARTED_AT, ZoneId.of("Asia/Seoul"))
    private val store = PendingWatchDeletionStore()
    private val layer = FakeWatchDataLayer(connected = false)
    private val reconnects = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    private val sentTo = mutableListOf<String>()
    private var node: String? = WatchScenarios.NODE_ID

    private fun TestScope.coordinator() =
        WatchAccountDeletionCoordinator(
            store = store,
            outbox = { nodeId, message ->
                sentTo += nodeId
                layer.sendToWatch(message)
            },
            inbox =
                object : WatchMessageInbox {
                    override fun messages(): Flow<WatchMessage> = layer.phoneMessages()
                },
            targetNode = { node },
            reconnects = reconnects,
            clock = clock,
            scope = backgroundScope,
        )

    private fun commandsReceived() = layer.receivedByWatch.filterIsInstance<DeleteAccountData>()

    @Test
    fun `워치가 꺼져 있으면 tombstone만 남고 다시 뜬 프로세스가 재연결 때 같은 ID로 보내 ACK 뒤 지운다`() =
        runTest {
            coordinator().onAccountDeleted()
            runCurrent()

            val pending = store.all().single()
            assertEquals(WatchDeletionState.PENDING, pending.state)
            assertEquals(WatchScenarios.NODE_ID, pending.targetNodeId)
            assertTrue(commandsReceived().isEmpty())

            // 프로세스가 다시 떠도 같은 저장소를 본다.
            val restarted = coordinator()
            restarted.install()
            runCurrent()
            layer.connect()
            reconnects.tryEmit(Unit)
            runCurrent()

            assertEquals(listOf(DeleteAccountData(pending.deletionRequestId)), commandsReceived())
            // 삭제 직후 한 번(꺼져 있어 실패), 재연결 때 한 번. 둘 다 같은 node다.
            assertEquals(listOf(WatchScenarios.NODE_ID, WatchScenarios.NODE_ID), sentTo)
            assertTrue(store.all().isEmpty())
            assertFalse(restarted.hasPending())
        }

    @Test
    fun `ACK가 없으면 30초부터 두 배씩 늦춰 같은 ID를 다시 보내고 다른 ID의 ACK는 무시한다`() =
        runTest {
            layer.connect()
            layer.autoAck = false
            val coordinator = coordinator()
            coordinator.onAccountDeleted()
            // 저장만 하고 돌아온다. 첫 전송은 따로 돈다.
            assertTrue(commandsReceived().isEmpty())
            runCurrent()
            val id = store.all().single().deletionRequestId
            assertEquals(1, commandsReceived().size)

            assertEquals(0, coordinator.flush())
            clock.advance(Duration.ofSeconds(30))
            assertEquals(1, coordinator.flush())
            clock.advance(Duration.ofSeconds(30))
            assertEquals(0, coordinator.flush())
            clock.advance(Duration.ofSeconds(30))
            assertEquals(1, coordinator.flush())
            assertEquals(List(3) { DeleteAccountData(id) }, commandsReceived())

            coordinator.onAck(AccountDeletionAck(Id(UUID.fromString("9b2f0c1e-1111-4a2b-8c3d-000000000013"))))
            assertTrue(coordinator.hasPending())
            coordinator.onAck(AccountDeletionAck(id))
            assertFalse(coordinator.hasPending())
            // 늦게 온 중복 ACK는 아무 일도 하지 않는다.
            coordinator.onAck(AccountDeletionAck(id))
            assertTrue(store.all().isEmpty())
        }

    @Test
    fun `연결한 워치가 없으면 남기지 않고 같은 node의 대기 요청이 있으면 새로 만들지 않는다`() =
        runTest {
            node = null
            coordinator().onAccountDeleted()
            assertTrue(store.all().isEmpty())

            node = WatchScenarios.NODE_ID
            val coordinator = coordinator()
            coordinator.onAccountDeleted()
            coordinator.onAccountDeleted()

            assertEquals(1, store.all().size)
        }
}
