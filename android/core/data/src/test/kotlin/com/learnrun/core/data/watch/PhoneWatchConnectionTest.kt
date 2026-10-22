package com.learnrun.core.data.watch

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.watch.WatchConnectionState
import com.learnrun.core.domain.watch.WatchSetupIssue
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class PhoneWatchConnectionTest {
    private val clock = FixedClock(Instant.parse("2026-10-22T06:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val client = FakeClient()
    private val links = WatchLinkStore()
    private val grants = MutableStateFlow(HealthConnectGrants(GrantState.GRANTED, GrantState.GRANTED))

    private fun TestScope.connection() =
        PhoneWatchConnection(client, links, grants, clock, backgroundScope, pollInterval = Duration.ofHours(1))

    private fun report(
        nodeId: String = NODE,
        sdkInt: Int = 34,
        permission: GrantState = GrantState.GRANTED,
    ) = WatchDeviceReport(nodeId, "SM-R960", sdkInt, permission)

    // 연결 시각 갱신처럼 상태는 같고 워치 정보만 바뀐 값이 사이에 올 수 있어 원하는 값까지 넘긴다.
    private suspend fun ReceiveTurbine<WatchConnectionState>.awaitUntil(
        predicate: (WatchConnectionState) -> Boolean,
    ): WatchConnectionState {
        while (true) {
            val item = awaitItem()
            if (predicate(item)) return item
        }
    }

    @Test
    fun `워치가 없으면 NOT_PAIRED를 먼저 보낸다`() =
        runTest {
            connection().observe().test {
                assertEquals(WatchStatus.NOT_PAIRED, awaitItem())
            }
        }

    @Test
    fun `설치·권한·연결 순서대로 상태가 바뀐다`() =
        runTest {
            links.setLinked(true)
            client.nodes = listOf(WatchNode(NODE, "Galaxy Watch6"))
            val connection = connection()

            connection.observeState().test {
                awaitUntil { it.issue == WatchSetupIssue.APP_NOT_INSTALLED }

                client.appNodes = setOf(NODE)
                client.reports = listOf(report(permission = GrantState.DENIED))
                client.changed()
                awaitUntil { it.status == WatchStatus.NO_PERMISSION }

                client.reports = listOf(report())
                client.changed()
                awaitUntil { it.status == WatchStatus.CONNECTED }

                client.nodes = emptyList()
                connection.refresh()
                awaitUntil { it.status == WatchStatus.DISCONNECTED }
            }
        }

    @Test
    fun `모델과 SDK는 워치 앱이 올린 상태를 쓴다`() =
        runTest {
            links.setLinked(true)
            client.nodes = listOf(WatchNode(NODE, "Watch"))
            client.appNodes = setOf(NODE)
            client.reports = listOf(report(sdkInt = 28))

            connection().observeState().test {
                awaitUntil { it.issue == WatchSetupIssue.UNSUPPORTED_MODEL }
            }
        }

    @Test
    fun `통신되고 앱이 있는 워치는 연결 시각을 남기고 Health Connect 권한을 함께 싣는다`() =
        runTest {
            links.setLinked(true)
            client.nodes = listOf(WatchNode(NODE, "Galaxy Watch6"))
            client.appNodes = setOf(NODE)
            client.reports = listOf(report())
            grants.value = HealthConnectGrants(GrantState.DENIED, GrantState.GRANTED)

            connection().observeState().test {
                val watch = requireNotNull(awaitUntil { it.status == WatchStatus.CONNECTED }.watch)
                assertEquals(clock.now(), watch.lastConnectedAt)
                assertEquals(GrantState.DENIED, watch.healthConnectHeartRate)
                assertEquals("SM-R960", watch.model)
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(clock.now(), links.current.lastConnectedAt[NODE])
        }

    @Test
    fun `연결을 해제하면 워치가 있어도 NOT_PAIRED다`() =
        runTest {
            links.setLinked(true)
            client.nodes = listOf(WatchNode(NODE, "Galaxy Watch6"))
            client.appNodes = setOf(NODE)
            client.reports = listOf(report())

            connection().observe().test {
                skipItems(1)
                assertEquals(WatchStatus.CONNECTED, awaitItem())
                links.setLinked(false)
                assertEquals(WatchStatus.NOT_PAIRED, awaitItem())
            }
        }

    @Test
    fun `Wearable API를 쓸 수 없으면 워치 없음으로 본다`() =
        runTest {
            links.setLinked(true)
            client.failure = IllegalStateException("Wearable API unavailable")

            connection().observeState().test {
                assertEquals(WatchSetupIssue.NO_WATCH, awaitItem().issue)
                expectNoEvents()
            }
        }

    private class FakeClient : WatchDataLayerClient {
        var nodes: List<WatchNode> = emptyList()
        var appNodes: Set<String> = emptySet()
        var reports: List<WatchDeviceReport> = emptyList()
        var failure: Exception? = null
        private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)

        fun changed() {
            changes.tryEmit(Unit)
        }

        override suspend fun connectedNodes(): List<WatchNode> = failure?.let { throw it } ?: nodes

        override suspend fun appNodeIds(): Set<String> = failure?.let { throw it } ?: appNodes

        override suspend fun reports(): List<WatchDeviceReport> = failure?.let { throw it } ?: reports

        override fun changes(): Flow<Unit> = changes
    }

    private companion object {
        const val NODE = "watch-node-1"
    }
}
