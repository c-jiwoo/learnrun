package com.learnrun.core.data.watch

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.watch.WatchConnectionState
import com.learnrun.core.domain.watch.WatchSetupIssue
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class PhoneWatchConnectionTest {
    private val clock = FixedClock(Instant.parse("2026-10-22T06:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val client = FakeWatchDataLayerClient()
    private val links = WatchLinkStore()
    private val grants = MutableStateFlow(HealthConnectGrants(GrantState.GRANTED, GrantState.GRANTED))

    private fun TestScope.connection(pollInterval: Duration = Duration.ofHours(1)) =
        PhoneWatchConnection(client, links, grants, clock, backgroundScope, pollInterval)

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
    fun `배터리 보고 변경을 전달하고 구형 보고와 연결 끊김은 null로 알린다`() =
        runTest {
            links.setLinked(true)
            client.nodes = listOf(WatchNode(NODE, "Watch"))
            client.appNodes = setOf(NODE)
            client.reports = listOf(report().copy(batteryPercent = 19))
            val connection = connection()
            connection.observeBatteryPercent().test {
                while (awaitItem() != 19) { }
                client.reports = listOf(report().copy(batteryPercent = 20))
                client.changed()
                assertEquals(20, awaitItem())
                client.reports = listOf(report())
                client.changed()
                assertEquals(null, awaitItem())
                client.reports = listOf(report().copy(batteryPercent = 19))
                client.changed()
                assertEquals(19, awaitItem())
                client.nodes = emptyList()
                client.changed()
                assertEquals(null, awaitItem())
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
    fun `화면 밖 조용한 구독은 시간이 지나도 Data Layer를 다시 읽지 않는다`() =
        runTest {
            val connection = connection(pollInterval = Duration.ofSeconds(1))

            connection.observeQuietly().test {
                awaitItem()
                // 구독 시작 때의 첫 읽기가 끝난 뒤를 기준으로 본다.
                runCurrent()
                val reads = client.reads
                advanceTimeBy(10_000)
                runCurrent()

                assertEquals(reads, client.reads)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `화면이 구독하는 동안만 주기적으로 다시 읽는다`() =
        runTest {
            val connection = connection(pollInterval = Duration.ofSeconds(1))

            connection.observeState().test {
                awaitItem()
                runCurrent()
                val before = client.reads
                advanceTimeBy(3_500)
                runCurrent()

                assertEquals(before + 3, client.reads)
                cancelAndIgnoreRemainingEvents()
            }
            val afterScreen = client.reads
            advanceTimeBy(10_000)
            runCurrent()

            assertEquals(afterScreen, client.reads)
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

    private companion object {
        const val NODE = "watch-node-1"
    }
}
