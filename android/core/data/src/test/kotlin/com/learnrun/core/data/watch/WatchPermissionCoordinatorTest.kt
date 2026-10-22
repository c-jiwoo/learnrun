package com.learnrun.core.data.watch

import app.cash.turbine.test
import com.learnrun.core.data.health.HealthConnectPermissionSource
import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.watch.WatchSetupIssue
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class WatchPermissionCoordinatorTest {
    private val clock = FixedClock(Instant.parse("2026-10-22T06:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val client = FakeWatchDataLayerClient()
    private val links = WatchLinkStore()
    private val healthSource = FakeHealthSource()
    private val healthConnect = HealthConnectPermissionStore(healthSource)
    private val profiles =
        InMemoryProfileRepository(Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000101")), clock, SeededIdGenerator(13))

    private fun TestScope.coordinator(): WatchPermissionCoordinator {
        val connection =
            PhoneWatchConnection(
                client = client,
                links = links,
                healthConnect = healthConnect.observe().map { it.toGrants() },
                clock = clock,
                scope = backgroundScope,
                pollInterval = Duration.ofHours(1),
            )
        return WatchPermissionCoordinator(connection, links, healthConnect, profiles, backgroundScope)
    }

    private fun pairedWatch(permission: GrantState = GrantState.GRANTED) {
        client.nodes = listOf(WatchNode(NODE, "Galaxy Watch6"))
        client.appNodes = setOf(NODE)
        client.reports = listOf(WatchDeviceReport(NODE, "SM-R960", 34, permission))
    }

    @Test
    fun `연결을 누르고 상태가 연결됨이 되면 프로필 연결 여부를 true로 남긴다`() =
        runTest {
            pairedWatch()
            val coordinator = coordinator()
            coordinator.start()

            coordinator.observe().test {
                assertEquals(WatchSetupIssue.NOT_LINKED, awaitUntilIssue { it == WatchSetupIssue.NOT_LINKED })
                assertFalse(profiles.observe().first().watchConnected)

                coordinator.connect()
                awaitUntilIssue { it == null }
                cancelAndIgnoreRemainingEvents()
            }
            // 프로필 저장은 backgroundScope에서 일어나므로 값이 바뀔 때까지 기다린다.
            assertTrue(profiles.observe().first { it.watchConnected }.watchConnected)
        }

    @Test
    fun `측정 권한이 없으면 연결 의도가 있어도 프로필을 바꾸지 않는다`() =
        runTest {
            pairedWatch(permission = GrantState.DENIED)
            val coordinator = coordinator()
            coordinator.start()
            coordinator.connect()

            coordinator.observe().test {
                awaitUntilIssue { it == WatchSetupIssue.EXERCISE_PERMISSION_DENIED }
                cancelAndIgnoreRemainingEvents()
            }
            advanceUntilIdle()
            assertFalse(profiles.observe().first().watchConnected)
        }

    @Test
    fun `해제하면 연결 안 됨이 되고 프로필 연결 여부를 false로 바꾼다`() =
        runTest {
            pairedWatch()
            val coordinator = coordinator()
            coordinator.start()
            coordinator.connect()

            coordinator.observe().test {
                awaitUntilIssue { it == null }
                coordinator.disconnect()
                awaitUntilIssue { it == WatchSetupIssue.NOT_LINKED }
                cancelAndIgnoreRemainingEvents()
            }
            advanceUntilIdle()
            assertFalse(profiles.observe().first().watchConnected)
            assertFalse(links.current.linked)
        }

    @Test
    fun `다시 설치해 기기 연결 의도가 없어도 프로필 이력이 있으면 되살린다`() =
        runTest {
            profiles.patch(ProfilePatch(watchConnected = Patch.Set(true)))
            pairedWatch(permission = GrantState.DENIED)
            val coordinator = coordinator()

            coordinator.start()

            assertTrue(links.observe().first { it.linked }.linked)
            coordinator.observe().test {
                // 권한은 다시 묻는다(US5-5).
                assertEquals(WatchStatus.NO_PERMISSION, awaitUntilIssue { it == WatchSetupIssue.EXERCISE_PERMISSION_DENIED }?.status)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `Health Connect 권한은 연결 상태와 따로 읽는다`() =
        runTest {
            pairedWatch()
            healthSource.granted = setOf(HealthConnectPermissionStore.READ_WEIGHT)
            val coordinator = coordinator()
            coordinator.start()
            coordinator.connect()

            coordinator.observe().test {
                var setup = awaitItem()
                while (setup.connection.status != WatchStatus.CONNECTED || !setup.healthConnect.available) setup = awaitItem()
                assertEquals(GrantState.DENIED, setup.healthConnect.heartRate)
                assertEquals(GrantState.GRANTED, setup.healthConnect.weight)
                cancelAndIgnoreRemainingEvents()
            }
        }

    // 원하는 이유가 올 때까지 넘기고 그 이유를 돌려준다. null은 연결됨이다.
    private suspend fun app.cash.turbine.ReceiveTurbine<WatchSetup>.awaitUntilIssue(
        predicate: (WatchSetupIssue?) -> Boolean,
    ): WatchSetupIssue? {
        while (true) {
            val issue = awaitItem().connection.issue
            if (predicate(issue)) return issue
        }
    }

    private class FakeHealthSource : HealthConnectPermissionSource {
        var granted: Set<String> = HealthConnectPermissionStore.REQUESTED

        override fun isAvailable(): Boolean = true

        override suspend fun grantedPermissions(): Set<String> = granted
    }

    private companion object {
        const val NODE = "watch-node-1"
    }
}
