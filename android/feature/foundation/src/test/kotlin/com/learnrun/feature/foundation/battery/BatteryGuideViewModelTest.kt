package com.learnrun.feature.foundation.battery

import android.provider.Settings
import app.cash.turbine.test
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

// T126과 같은 검증을 ViewModel로 한다. 기기 테스트는 에뮬레이터가 없어 돌리지 못한다.
@OptIn(ExperimentalCoroutinesApi::class)
class BatteryGuideViewModelTest {
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private lateinit var provider: FakePermissionStateProvider

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        // 권한은 다 끝내고 배터리 안내만 남은 상태.
        provider =
            FakePermissionStateProvider(
                clock,
                FakePermissionStateProvider.deniedState(clock).copy(
                    location = LocationPermission.ALWAYS,
                    activity = GrantState.GRANTED,
                    notification = GrantState.GRANTED,
                ),
            )
    }

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `일반 기기는 삼성 절차 없이 배터리 최적화 설정 링크만 연다`() =
        runTest {
            val viewModel = BatteryGuideViewModel(provider, manufacturer = "Google")
            assertFalse(viewModel.uiState.value.samsung)

            viewModel.launches.test {
                viewModel.onOpenBatterySettings()
                assertEquals(BatterySettingsTarget.BATTERY_OPTIMIZATION, awaitItem())
            }
        }

    @Test
    fun `삼성 기기면 절전 예외 절차를 더 보여 주고 앱 정보로 보낸다`() =
        runTest {
            listOf("samsung", "Samsung", "SAMSUNG").forEach { manufacturer ->
                assertTrue(BatteryGuideViewModel(provider, manufacturer).uiState.value.samsung, manufacturer)
            }
            val viewModel = BatteryGuideViewModel(provider, manufacturer = "samsung")

            viewModel.launches.test {
                viewModel.onOpenAppDetails()
                assertEquals(BatterySettingsTarget.APP_DETAILS, awaitItem())
            }
        }

    @Test
    fun `나중에를 누르면 batteryGuideSeen을 저장하고 다음 단계로 넘긴다`() =
        runTest {
            val viewModel = BatteryGuideViewModel(provider, manufacturer = "Google")
            assertFalse(viewModel.uiState.value.seen)

            viewModel.finished.test {
                viewModel.onSkip()
                awaitItem()
            }

            assertTrue(provider.observe().first().batteryGuideSeen)
            assertTrue(viewModel.uiState.value.seen)
            // 권한 흐름에 남은 단계가 없다.
            assertNull(provider.requestNext())
        }

    @Test
    fun `확인했어요도 본 것으로 저장한다`() =
        runTest {
            val viewModel = BatteryGuideViewModel(provider, manufacturer = "samsung")

            viewModel.finished.test {
                viewModel.onDone()
                awaitItem()
            }

            assertTrue(provider.observe().first().batteryGuideSeen)
        }

    @Test
    fun `건너뛴 뒤 설정에서 다시 열어도 같은 안내와 링크가 나온다`() =
        runTest {
            BatteryGuideViewModel(provider, manufacturer = "samsung").onSkip()

            val reopened = BatteryGuideViewModel(provider, manufacturer = "samsung")
            assertTrue(reopened.uiState.value.samsung)
            assertTrue(reopened.uiState.value.seen)
            reopened.launches.test {
                reopened.onOpenBatterySettings()
                assertEquals(BatterySettingsTarget.BATTERY_OPTIMIZATION, awaitItem())
            }
        }

    // research 9절: 직접 제외 요청 intent는 쓰지 않는다.
    @Test
    fun `설정 링크는 직접 제외 요청 intent를 쓰지 않는다`() {
        val actions = BatterySettingsTarget.entries.flatMap(::settingsActions)

        assertFalse(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS in actions)
        assertEquals(
            Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
            settingsActions(BatterySettingsTarget.BATTERY_OPTIMIZATION).first(),
        )
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, settingsActions(BatterySettingsTarget.APP_DETAILS).first())
    }
}
