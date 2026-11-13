package com.learnrun.core.data.watch

import app.cash.turbine.test
import com.learnrun.core.data.health.HealthConnectPermissionSource
import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.watch.WatchSetupIssue
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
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

    private fun TestScope.coordinator(
        profiles: ProfileRepository = this@WatchPermissionCoordinatorTest.profiles,
    ): WatchPermissionCoordinator {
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

    // S15P31E104-597: 페어링된 워치와 워치 앱이 있으면 연결을 누르지 않아도 연결로 본다.
    @Test
    fun `페어링된 워치는 연결을 누르지 않아도 연결됨이 되고 프로필 연결 여부를 true로 남긴다`() =
        runTest {
            pairedWatch()
            val coordinator = coordinator()
            coordinator.start()

            coordinator.observe().test {
                awaitUntilIssue { it == null }
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(links.current.linked)
            // 프로필 저장은 backgroundScope에서 일어나므로 값이 바뀔 때까지 기다린다.
            assertTrue(profiles.observe().first { it.watchConnected }.watchConnected)
        }

    // 이전 버전은 연결을 누르지 않은 사용자를 linked=false로 저장했다. 직접 끊은 기록이 없으므로 다음 시작 때 자동 연결한다.
    @Test
    fun `이전 버전에서 연결하지 않은 같은 계정도 직접 끊은 기록이 없으면 자동 연결한다`() =
        runTest {
            pairedWatch()
            links.setLinked(
                false,
                profiles
                    .observe()
                    .first()
                    .userId
                    .toString(),
            )
            coordinator().start()
            runCurrent()

            assertTrue(links.observe().first { it.linked }.linked)
            assertFalse(links.current.userUnlinked)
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
    fun `해제하면 연결 안 됨이 되고 앱을 다시 켜도 자동 연결하지 않으며 연결을 누르면 다시 연결된다`() =
        runTest {
            pairedWatch()
            val coordinator = coordinator()
            coordinator.start()

            coordinator.observe().test {
                awaitUntilIssue { it == null }
                coordinator.disconnect()
                awaitUntilIssue { it == WatchSetupIssue.NOT_LINKED }
                cancelAndIgnoreRemainingEvents()
            }
            advanceUntilIdle()
            assertFalse(profiles.observe().first().watchConnected)
            assertFalse(links.current.linked)
            assertTrue(links.current.userUnlinked)

            // 앱을 다시 켠 것처럼 다시 시작해도 직접 끊은 사용자는 자동 연결하지 않는다.
            coordinator().start()
            runCurrent()
            assertFalse(links.current.linked)

            coordinator.connect()
            assertTrue(links.observe().first { it.linked }.linked)
            assertFalse(links.current.userUnlinked)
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

    @Test
    fun `다른 계정으로 바뀌면 이전 계정이 끊은 기록을 쓰지 않고 새 계정으로 자동 연결한다`() =
        runTest {
            pairedWatch()
            val accounts = SwitchableProfiles(ACCOUNT_A)
            val coordinator = coordinator(accounts)
            coordinator.start()
            accounts.observe().first { it.watchConnected }
            coordinator.disconnect()
            runCurrent()
            assertTrue(links.current.userUnlinked)

            accounts.switchTo(ACCOUNT_B)
            runCurrent()
            advanceTimeBy(1_000)
            runCurrent()

            assertTrue(links.current.linked)
            assertFalse(links.current.userUnlinked)
            assertEquals(ACCOUNT_B.toString(), links.current.owner)
        }

    // 끊은 기록은 계정마다 남는다. A가 끊고 B를 거쳐 A로 돌아와도 A는 자동 연결하지 않는다.
    @Test
    fun `직접 끊은 계정은 다른 계정을 거쳐 돌아와도 자동 연결하지 않는다`() =
        runTest {
            pairedWatch()
            val accounts = SwitchableProfiles(ACCOUNT_A)
            val coordinator = coordinator(accounts)
            coordinator.start()
            accounts.observe().first { it.watchConnected }
            coordinator.disconnect()
            runCurrent()

            accounts.switchTo(ACCOUNT_B)
            runCurrent()
            assertTrue(links.current.linked)
            assertEquals(ACCOUNT_B.toString(), links.current.owner)

            accounts.switchTo(ACCOUNT_A)
            runCurrent()
            advanceTimeBy(1_000)
            runCurrent()

            assertFalse(links.current.linked)
            assertTrue(links.current.userUnlinked)
            assertEquals(ACCOUNT_A.toString(), links.current.owner)

            coordinator.connect()
            assertTrue(links.observe().first { it.linked }.linked)
            assertFalse(links.current.userUnlinked)
        }

    @Test
    fun `원래 계정으로 돌아오면 그 계정의 연결 이력으로 되살린다`() =
        runTest {
            pairedWatch()
            val accounts = SwitchableProfiles(ACCOUNT_A)
            val coordinator = coordinator(accounts)
            coordinator.start()
            coordinator.connect()
            accounts.observe().first { it.watchConnected }

            accounts.switchTo(ACCOUNT_B)
            runCurrent()
            accounts.switchTo(ACCOUNT_A, watchConnected = true)
            runCurrent()

            assertTrue(links.current.linked)
            assertEquals(ACCOUNT_A.toString(), links.current.owner)
        }

    @Test
    fun `직접 끊은 사용자는 Data Layer를 읽지 않는다`() =
        runTest {
            pairedWatch()
            val owner =
                profiles
                    .observe()
                    .first()
                    .userId
                    .toString()
            links.linkByUser(owner)
            links.unlinkByUser()
            coordinator().start()

            runCurrent()
            advanceTimeBy(60_000)
            runCurrent()

            assertFalse(links.current.linked)
            assertEquals(0, client.reads)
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

    /** 로그인 계정을 바꿀 수 있는 프로필 대역. 계정마다 연결 이력을 따로 둔다. */
    private class SwitchableProfiles(
        first: Id,
    ) : ProfileRepository {
        private val saved = mutableMapOf<Id, Boolean>()
        private val current = MutableStateFlow(UserProfile.initial(first))

        fun switchTo(
            account: Id,
            watchConnected: Boolean = saved[account] ?: false,
        ) {
            saved[account] = watchConnected
            current.value = UserProfile.initial(account).copy(watchConnected = watchConnected)
        }

        override fun observe(): Flow<UserProfile> = current

        override suspend fun patch(patch: ProfilePatch): DomainResult<UserProfile> {
            val updated = current.value.copy(watchConnected = (patch.watchConnected as? Patch.Set)?.value ?: current.value.watchConnected)
            saved[updated.userId] = updated.watchConnected
            current.value = updated
            return DomainResult.Success(updated)
        }

        override suspend fun reserveChange(input: GoalChangeInput): DomainResult<GoalChangeReservation> =
            DomainResult.Failure(DomainError.Offline)

        override suspend fun cancelChange(id: Id): DomainResult<Unit> = DomainResult.Failure(DomainError.Offline)
    }

    private class FakeHealthSource : HealthConnectPermissionSource {
        var granted: Set<String> = HealthConnectPermissionStore.REQUESTED

        override fun isAvailable(): Boolean = true

        override suspend fun grantedPermissions(): Set<String> = granted
    }

    private companion object {
        const val NODE = "watch-node-1"
        val ACCOUNT_A: Id = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d0000a013"))
        val ACCOUNT_B: Id = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d0000b013"))
    }
}
