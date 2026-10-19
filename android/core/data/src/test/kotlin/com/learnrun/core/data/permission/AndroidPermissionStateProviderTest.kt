package com.learnrun.core.data.permission

import android.app.Activity
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.LocationRevocation
import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.domain.permission.PermissionFlowProgress
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T100. OS 권한은 Robolectric shadow로 바꾼다. SDK 버전은 테스트마다 @Config로 고른다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidPermissionStateProviderTest {
    private val application: Application = ApplicationProvider.getApplicationContext()
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private lateinit var account: TestAccount

    @Before
    fun setUp() {
        account = TestAccount.open()
        shadowOf(application).denyPermissions(*ALL)
    }

    @After
    fun tearDown() = account.close()

    private fun provider(scope: CoroutineScope) =
        AndroidPermissionStateProvider(
            context = application,
            databases = account.databases,
            clock = clock,
            scope = scope,
            deviceId = DEVICE_ID,
        )

    private fun TestScope.attachedProvider() =
        provider(CoroutineScope(UnconfinedTestDispatcher(testScheduler))).also {
            it.refreshOnResume(application)
        }

    private fun grant(vararg permissions: String) = shadowOf(application).grantPermissions(*permissions)

    private fun deny(vararg permissions: String) = shadowOf(application).denyPermissions(*permissions)

    private suspend fun stored() =
        account.db
            .permissionStateDao()
            .observe(DEVICE_ID.toString())
            .first()
            ?.toDomain()

    @Test
    @Config(sdk = [28])
    fun `API 28은 동작·알림 권한이 비적용이고 전경 위치만으로 항상 위치다`() =
        runTest {
            grant(FINE)
            val state = provider(backgroundScope).refresh()

            assertEquals(LocationPermission.ALWAYS, state.location)
            assertFalse(state.activityApplicable)
            assertFalse(state.notificationApplicable)
            assertTrue(state.cadenceAvailable)
        }

    @Test
    @Config(sdk = [33])
    fun `API 33은 동작·알림 권한이 적용되고 백그라운드 위치를 따로 본다`() =
        runTest {
            grant(FINE)
            val provider = provider(backgroundScope)
            val state = provider.refresh()

            assertEquals(LocationPermission.WHILE_IN_USE, state.location)
            assertTrue(state.activityApplicable)
            assertTrue(state.notificationApplicable)
            assertEquals(GrantState.DENIED, state.activity)
            assertEquals(GrantState.DENIED, state.notification)

            grant(BACKGROUND, ACTIVITY, NOTIFICATION)
            val granted = provider.refresh()
            assertEquals(LocationPermission.ALWAYS, granted.location)
            assertEquals(GrantState.GRANTED, granted.activity)
            assertEquals(GrantState.GRANTED, granted.notification)
        }

    @Test
    fun `API 34도 세 권한이 모두 적용되고 결과를 permission_states에 저장한다`() =
        runTest {
            grant(COARSE, ACTIVITY)
            val state = provider(backgroundScope).refresh()

            assertEquals(LocationPermission.WHILE_IN_USE, state.location)
            assertTrue(state.activityApplicable)
            assertTrue(state.notificationApplicable)
            assertEquals(GrantState.GRANTED, state.activity)
            assertEquals(GrantState.DENIED, state.notification)
            assertEquals(state, stored())
        }

    @Test
    fun `다시 묻지 않음 거절 뒤 설정에서 허용하고 돌아오면 재조회해 Flow로 알린다`() =
        runTest {
            val provider = attachedProvider()
            provider.observe().test {
                assertEquals(LocationPermission.NONE, awaitItem().location)

                val blocked = provider.onActionResult(PermissionAction.RequestForegroundLocation, canAskAgain = false)
                assertFalse(blocked.locationCanRequest)
                assertFalse(awaitItem().locationCanRequest)
                assertEquals(PermissionAction.OpenAppSettings, provider.requestNextLocationRetry())

                // 설정 화면에서 허용하고 앱으로 돌아온다.
                grant(FINE)
                clock.advance(Duration.ofSeconds(30))
                Robolectric.buildActivity(Activity::class.java).setup()

                val returned = awaitItem()
                assertEquals(LocationPermission.WHILE_IN_USE, returned.location)
                assertTrue(returned.locationCanRequest)
                assertEquals(RunFixtures.START.plusSeconds(30), returned.observedAt)
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(LocationPermission.WHILE_IN_USE, stored()?.location)
        }

    @Test
    fun `달리는 중 위치를 회수하면 회수 이벤트를 한 번 보낸다`() =
        runTest {
            grant(FINE, BACKGROUND, ACTIVITY)
            val provider = provider(backgroundScope)
            provider.refresh()

            provider.locationRevocations().test {
                deny(FINE, BACKGROUND)
                // 달리기 출발·진행 중 재조회
                provider.refresh()
                assertEquals(
                    LocationRevocation(LocationPermission.ALWAYS, LocationPermission.NONE, RunFixtures.START),
                    awaitItem(),
                )
                // 같은 상태를 다시 읽으면 이벤트가 없다.
                provider.refresh()
                expectNoEvents()
            }
        }

    @Test
    fun `프로세스가 죽은 사이 회수됐어도 저장된 상태와 비교해 회수를 알린다`() =
        runTest {
            grant(FINE, BACKGROUND)
            provider(backgroundScope).refresh()
            deny(FINE, BACKGROUND)

            val restarted = provider(backgroundScope)
            restarted.locationRevocations().test {
                restarted.refresh()
                val event = awaitItem()
                assertEquals(LocationPermission.ALWAYS, event.previous)
                assertEquals(LocationPermission.NONE, event.current)
            }
        }

    @Test
    fun `요청 흐름은 OS 상태를 다시 읽고 다음 action을 정한다`() =
        runTest {
            val provider = provider(backgroundScope)
            var progress = PermissionFlowProgress()
            assertEquals(PermissionAction.RequestForegroundLocation, provider.requestNext(progress))

            grant(FINE)
            provider.onActionResult(PermissionAction.RequestForegroundLocation)
            progress = progress.after(PermissionAction.RequestForegroundLocation)
            assertEquals(PermissionAction.ExplainBackgroundLocation, provider.requestNext(progress))

            // 백그라운드 위치를 건너뛰어도 다음 단계로 간다.
            provider.onActionResult(PermissionAction.ExplainBackgroundLocation)
            progress = progress.after(PermissionAction.ExplainBackgroundLocation)
            assertEquals(PermissionAction.RequestActivity, provider.requestNext(progress))
            provider.onActionResult(PermissionAction.RequestActivity, canAskAgain = true)
            progress = progress.after(PermissionAction.RequestActivity)
            assertEquals(PermissionAction.RequestNotification, provider.requestNext(progress))
            provider.onActionResult(PermissionAction.RequestNotification, canAskAgain = true)
            progress = progress.after(PermissionAction.RequestNotification)
            assertEquals(PermissionAction.ShowBatteryGuide, provider.requestNext(progress))
            assertEquals(PermissionAction.OpenAppSettings, provider.openSettings())
        }

    // US3: 배터리 안내를 보거나 건너뛰면 본 것으로 저장하고, 새 provider(앱 재시작)도 이어받는다.
    @Test
    fun `배터리 안내를 마치면 batteryGuideSeen을 저장하고 더 할 action이 없다`() =
        runTest {
            grant(FINE, BACKGROUND, ACTIVITY, NOTIFICATION)
            val provider = provider(backgroundScope)
            assertEquals(PermissionAction.ShowBatteryGuide, provider.requestNext())

            val state = provider.onActionResult(PermissionAction.ShowBatteryGuide)

            assertTrue(state.batteryGuideSeen)
            assertTrue(stored()!!.batteryGuideSeen)
            assertEquals(null, provider.requestNext())
            assertTrue(provider(backgroundScope).refresh().batteryGuideSeen)
        }

    @Test
    fun `배터리 안내 저장이 실패하면 다음 refresh에서 다시 쓴다`() =
        runTest {
            grant(FINE, BACKGROUND, ACTIVITY, NOTIFICATION)
            val provider = provider(backgroundScope)
            provider.refresh()
            account.failOn("permission_states", "UPDATE", "NEW.battery_guide_seen <> OLD.battery_guide_seen")

            assertTrue(provider.onActionResult(PermissionAction.ShowBatteryGuide).batteryGuideSeen)
            assertFalse(stored()!!.batteryGuideSeen)

            account.clearFailures("permission_states", "UPDATE")
            assertTrue(provider.refresh().batteryGuideSeen)
            assertTrue(stored()!!.batteryGuideSeen)
        }

    @Test
    fun `진행 상태는 호출하는 쪽이 넘기고 provider는 기억하지 않는다`() =
        runTest {
            val provider = provider(backgroundScope)
            grant(FINE, BACKGROUND)
            provider.onActionResult(PermissionAction.RequestActivity, canAskAgain = true)

            // 앞 흐름에서 동작 권한을 거절했어도 새 흐름은 처음부터 다시 정한다.
            assertEquals(PermissionAction.RequestActivity, provider.requestNext())
            val asked = PermissionFlowProgress().after(PermissionAction.RequestActivity)
            assertEquals(PermissionAction.RequestNotification, provider.requestNext(asked))
        }

    @Test
    fun `refresh 도중 배터리 안내 여부가 저장돼도 덮어쓰지 않는다`() =
        runTest {
            val racing = RacingClock(clock)
            val provider =
                AndroidPermissionStateProvider(
                    context = application,
                    databases = account.databases,
                    clock = racing,
                    scope = backgroundScope,
                    deviceId = DEVICE_ID,
                )
            provider.refresh()
            assertFalse(stored()!!.batteryGuideSeen)

            // refresh가 저장된 행을 읽은 뒤 쓰기 전에 US3가 배터리 안내 여부를 쓴다.
            racing.onNow = {
                account.db.openHelper.writableDatabase
                    .execSQL("UPDATE permission_states SET battery_guide_seen = 1")
            }
            grant(FINE)
            val state = provider.refresh()

            assertTrue(stored()!!.batteryGuideSeen)
            assertEquals(LocationPermission.WHILE_IN_USE, stored()!!.location)
            assertTrue(state.batteryGuideSeen)
        }

    @Test
    fun `다시 묻지 않음 뒤 설정에서 돌아오면 거절 상태여도 다시 요청할 수 있다고 본다`() =
        runTest {
            val provider = provider(backgroundScope)
            assertFalse(provider.onActionResult(PermissionAction.RequestForegroundLocation, canAskAgain = false).locationCanRequest)

            // 설정에서 "매번 묻기"로 바꿨을 수 있다. 실제로 막혔는지는 다음 요청 결과로 다시 정한다.
            val returned = provider.onActionResult(PermissionAction.OpenAppSettings)
            assertEquals(LocationPermission.NONE, returned.location)
            assertTrue(returned.locationCanRequest)
            assertEquals(PermissionAction.RequestForegroundLocation, provider.requestNextLocationRetry())
        }

    @Test
    fun `앱을 다시 켜면 저장된 다시 묻지 않음 값을 믿지 않는다`() =
        runTest {
            provider(backgroundScope).onActionResult(PermissionAction.RequestForegroundLocation, canAskAgain = false)
            assertFalse(stored()!!.locationCanRequest)

            val restarted = provider(backgroundScope)
            assertTrue(restarted.refresh().locationCanRequest)
        }

    @Test
    fun `계정 DB가 잠겨 있어도 상태를 읽고 Flow로 보낸다`() =
        runTest {
            account.close()
            grant(FINE)
            val provider = provider(backgroundScope)

            assertEquals(LocationPermission.WHILE_IN_USE, provider.observe().first().location)
            assertNotNull(provider.refresh())
        }

    private suspend fun AndroidPermissionStateProvider.requestNextLocationRetry(): PermissionAction =
        com.learnrun.core.domain.permission.PermissionFlow
            .retryLocation(refresh())

    private class RacingClock(
        private val base: FixedClock,
    ) : Clock {
        var onNow: (() -> Unit)? = null

        override fun now(): Instant {
            onNow?.invoke()
            onNow = null
            return base.now()
        }

        override fun zoneId(): ZoneId = base.zoneId()
    }

    companion object {
        private val DEVICE_ID = Id(UUID.fromString("22222222-2222-4222-8222-222222222222"))
        private const val FINE = "android.permission.ACCESS_FINE_LOCATION"
        private const val COARSE = "android.permission.ACCESS_COARSE_LOCATION"
        private const val BACKGROUND = "android.permission.ACCESS_BACKGROUND_LOCATION"
        private const val ACTIVITY = "android.permission.ACTIVITY_RECOGNITION"
        private const val NOTIFICATION = "android.permission.POST_NOTIFICATIONS"
        private val ALL = arrayOf(FINE, COARSE, BACKGROUND, ACTIVITY, NOTIFICATION)
    }
}
