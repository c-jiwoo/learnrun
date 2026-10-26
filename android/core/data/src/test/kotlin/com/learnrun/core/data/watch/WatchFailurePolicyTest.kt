package com.learnrun.core.data.watch

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.learnrun.core.data.health.HealthConnectPermissionSource
import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.watch.HeartRateGap
import com.learnrun.core.domain.watch.WatchConnectionState
import com.learnrun.core.domain.watch.WatchSampleMerge
import com.learnrun.core.domain.watch.WatchSetupIssue
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** 013 US5 T031: 권한 회수·앱 삭제·재설치 상태 전이, 화면 밖 관찰, 끊긴 심박 구간. 끊김 1회 안내와 케이던스 공백은 006 CadenceTrackerTest에 있다. */
class WatchFailurePolicyTest {
    private val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000531"))
    private val clock = FixedClock(Instant.parse("2026-10-22T06:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val client = FakeWatchDataLayerClient()
    private val links = WatchLinkStore()
    private val healthSource = FakeHealthSource()
    private val healthConnect = HealthConnectPermissionStore(healthSource)
    private val profiles = InMemoryProfileRepository(owner, clock, SeededIdGenerator(531))

    private fun TestScope.connection(pollInterval: Duration = Duration.ofHours(1)) =
        PhoneWatchConnection(
            client = client,
            links = links,
            healthConnect = healthConnect.observe().map { it.toGrants() },
            clock = clock,
            scope = backgroundScope,
            pollInterval = pollInterval,
        )

    private fun pairedWatch(permission: GrantState = GrantState.GRANTED) {
        client.nodes = listOf(WatchNode(NODE, "Galaxy Watch6"))
        client.appNodes = setOf(NODE)
        client.reports = listOf(WatchDeviceReport(NODE, "SM-R960", 34, permission))
    }

    private suspend fun ReceiveTurbine<WatchConnectionState>.awaitUntil(
        predicate: (WatchConnectionState) -> Boolean,
    ): WatchConnectionState {
        while (true) {
            val item = awaitItem()
            if (predicate(item)) return item
        }
    }

    @Test
    fun `측정 권한이 회수되면 권한 없음으로, 워치 앱이 지워지면 연결 안 됨으로 바로 바뀐다`() =
        runTest {
            links.setLinked(true, owner.toString())
            pairedWatch()

            connection().observeState().test {
                awaitUntil { it.status == WatchStatus.CONNECTED }

                client.reports = listOf(WatchDeviceReport(NODE, "SM-R960", 34, GrantState.DENIED))
                client.changed()
                val revoked = awaitUntil { it.status == WatchStatus.NO_PERMISSION }
                assertEquals(WatchSetupIssue.EXERCISE_PERMISSION_DENIED, revoked.issue)

                client.appNodes = emptySet()
                client.changed()
                val removed = awaitUntil { it.status == WatchStatus.NOT_PAIRED }
                assertEquals(WatchSetupIssue.APP_NOT_INSTALLED, removed.issue)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `앱을 다시 설치하면 프로필 이력으로 연결 의도를 복원하고 권한은 다시 읽는다`() =
        runTest {
            profiles.patch(ProfilePatch(watchConnected = Patch.Set(true)))
            // 재설치로 기기 값과 Health Connect 허용이 모두 사라졌다.
            healthSource.granted = emptySet()
            pairedWatch()
            val connection = connection()
            val coordinator = WatchPermissionCoordinator(connection, links, healthConnect, profiles, backgroundScope)
            WatchAvailabilityObserver(links.observe().map { it.linked }, MutableStateFlow(false), connection, backgroundScope).install()
            runCurrent()
            // 연결 의도가 없는 동안은 워치 보고를 읽지 않는다.
            assertEquals(0, client.reads)

            coordinator.start()
            runCurrent()

            assertTrue(links.current.linked)
            assertEquals(owner.toString(), links.current.owner)
            // 의도가 복원되자 워치 보고를 새로 읽었고 Health Connect 권한은 저장값 없이 거절로 읽혔다.
            assertEquals(1, client.reads)
            assertEquals(WatchStatus.CONNECTED, connection.currentState.status)
            assertTrue(healthSource.calls >= 1)
            assertEquals(GrantState.DENIED, healthConnect.observe().value.heartRate)
        }

    @Test
    fun `연결 의도가 있으면 화면 없이도 상태 변화를 받고 측정 중에는 폴링한다`() =
        runTest {
            links.setLinked(true, owner.toString())
            pairedWatch()
            val connection = connection(pollInterval = Duration.ofMinutes(1))
            val measuring = MutableStateFlow(false)
            WatchAvailabilityObserver(links.observe().map { it.linked }, measuring, connection, backgroundScope).install()
            runCurrent()
            assertEquals(WatchStatus.CONNECTED, connection.currentState.status)
            assertEquals(1, client.reads)

            client.reports = listOf(WatchDeviceReport(NODE, "SM-R960", 34, GrantState.DENIED))
            client.changed()
            runCurrent()
            assertEquals(WatchStatus.NO_PERMISSION, connection.currentState.status)

            // 측정 중에는 알림이 없어도 1분마다 다시 읽는다.
            measuring.value = true
            advanceTimeBy(Duration.ofMinutes(1).toMillis() + 1)
            runCurrent()
            assertTrue(client.reads >= 3)

            // 연결 의도를 끄면 더 읽지 않는다.
            val before = client.reads
            links.setLinked(false)
            advanceTimeBy(Duration.ofMinutes(3).toMillis())
            runCurrent()
            assertEquals(before, client.reads)
        }

    @Test
    fun `채우지 못한 심박 구간은 표본 없이 끊김으로 남는다`() =
        runTest {
            val startedAt = clock.now()
            val endedAt = startedAt.plusSeconds(600)
            val live =
                ((0L..60L step 5) + (540L..600L step 5)).mapIndexed { index, s ->
                    HeartRateSample(index, startedAt.plusSeconds(s), 140, trusted = true, HeartRateSource.WATCH_LIVE)
                }
            val expected = listOf(HeartRateGap(startedAt.plusSeconds(60), startedAt.plusSeconds(540)))

            assertEquals(expected, WatchSampleMerge.gaps(live, startedAt, endedAt))
            // Health Connect에도 값이 없으면 병합 결과는 그대로이고 공백은 유지된다.
            val merged = WatchSampleMerge.addHealthConnect(live, emptyList(), startedAt, endedAt)
            assertEquals(live, merged)
            assertEquals(expected, WatchSampleMerge.gaps(merged, startedAt, endedAt))
        }

    private class FakeHealthSource : HealthConnectPermissionSource {
        var granted: Set<String> = HealthConnectPermissionStore.REQUESTED
        var calls = 0
            private set

        override fun isAvailable(): Boolean = true

        override suspend fun grantedPermissions(): Set<String> {
            calls++
            return granted
        }
    }

    private companion object {
        const val NODE = "watch-node-5"
    }
}
