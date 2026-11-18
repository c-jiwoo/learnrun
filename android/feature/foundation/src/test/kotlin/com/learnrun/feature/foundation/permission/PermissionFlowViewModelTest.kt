package com.learnrun.feature.foundation.permission

import app.cash.turbine.test
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

// T101과 같은 흐름을 ViewModel 단위로 확인한다. 기기 테스트는 에뮬레이터가 있어야 돌아서 여기서 먼저 막는다.
@OptIn(ExperimentalCoroutinesApi::class)
class PermissionFlowViewModelTest {
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private lateinit var provider: FakePermissionStateProvider
    private lateinit var viewModel: PermissionFlowViewModel

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        provider = FakePermissionStateProvider(clock)
        viewModel = PermissionFlowViewModel(provider)
    }

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private val step get() = viewModel.uiState.value.step

    @Test
    fun `설명 화면에서 계속을 누르면 위치부터 요청하고 허용하면 항상 허용 안내로 간다`() =
        runTest {
            assertEquals(PermissionFlowStep.EXPLAIN, step)
            viewModel.launches.test {
                viewModel.onContinue()
                assertEquals(PermissionAction.RequestForegroundLocation, awaitItem())

                provider.updateOs { it.copy(location = LocationPermission.WHILE_IN_USE) }
                viewModel.onActionResult(PermissionAction.RequestForegroundLocation, canAskAgain = true)
                assertEquals(PermissionFlowStep.BACKGROUND_LOCATION, step)

                viewModel.onBackgroundConfirm()
                assertEquals(PermissionAction.ExplainBackgroundLocation, awaitItem())
                provider.updateOs { it.copy(location = LocationPermission.ALWAYS) }
                viewModel.onActionResult(PermissionAction.ExplainBackgroundLocation, canAskAgain = true)
                assertEquals(PermissionAction.RequestActivity, awaitItem())
                assertEquals(
                    LocationPermission.ALWAYS,
                    viewModel.uiState.value.permission
                        ?.location,
                )
            }
        }

    @Test
    fun `위치를 거절하면 거절 안내를 보여 주고 재요청·다음 단계로 갈 수 있다`() =
        runTest {
            viewModel.launches.test {
                viewModel.onContinue()
                assertEquals(PermissionAction.RequestForegroundLocation, awaitItem())
                viewModel.onActionResult(PermissionAction.RequestForegroundLocation, canAskAgain = true)
                assertEquals(PermissionFlowStep.LOCATION_DENIED, step)
                // 다시 물을 수 있으면 위치 허용 버튼을 둔다.
                assertFalse(viewModel.uiState.value.locationBlocked)

                viewModel.onRetryLocation()
                assertEquals(PermissionAction.RequestForegroundLocation, awaitItem())
                viewModel.onActionResult(PermissionAction.RequestForegroundLocation, canAskAgain = false)
                assertEquals(PermissionFlowStep.LOCATION_DENIED, step)
                // 다시 묻지 않음이면 설정으로 가는 버튼만 둔다.
                assertTrue(viewModel.uiState.value.locationBlocked)

                // 다시 묻지 않음이면 재요청 버튼도 OS 설정으로 보낸다.
                viewModel.onRetryLocation()
                assertEquals(PermissionAction.OpenAppSettings, awaitItem())
                viewModel.onActionResult(PermissionAction.OpenAppSettings, canAskAgain = null)
                assertEquals(PermissionFlowStep.LOCATION_DENIED, step)
                assertTrue(viewModel.uiState.value.locationBlocked)

                viewModel.onNextFromDenied()
                assertEquals(PermissionAction.RequestActivity, awaitItem())
                assertFalse(
                    viewModel.uiState.value.permission!!
                        .canStartRun,
                )
            }
        }

    @Test
    fun `OS 설정 버튼으로 허용하고 돌아오면 다시 읽고 항상 허용 안내로 간다`() =
        runTest {
            viewModel.launches.test {
                viewModel.onContinue()
                awaitItem()
                viewModel.onActionResult(PermissionAction.RequestForegroundLocation, canAskAgain = false)

                viewModel.onOpenSettings()
                assertEquals(PermissionAction.OpenAppSettings, awaitItem())
                provider.updateOs { it.copy(location = LocationPermission.WHILE_IN_USE) }
                viewModel.onActionResult(PermissionAction.OpenAppSettings, canAskAgain = null)

                assertEquals(PermissionFlowStep.BACKGROUND_LOCATION, step)
                assertTrue(provider.refreshCount > 0)
                // 거부 단계를 벗어나면 막힘 표시가 남지 않는다.
                assertFalse(viewModel.uiState.value.locationBlocked)
            }
        }

    @Test
    fun `막힌 상태에서 설정에 갔다가 허용하지 않고 돌아오면 설정 버튼을 그대로 둔다`() =
        runTest {
            viewModel.launches.test {
                viewModel.onContinue()
                awaitItem()
                viewModel.onActionResult(PermissionAction.RequestForegroundLocation, canAskAgain = false)
                assertTrue(viewModel.uiState.value.locationBlocked)

                viewModel.onOpenSettings()
                assertEquals(PermissionAction.OpenAppSettings, awaitItem())
                // provider는 설정에서 돌아오면 다시 물을 수 있다고 보지만 위치는 여전히 없다.
                viewModel.onActionResult(PermissionAction.OpenAppSettings, canAskAgain = null)

                assertEquals(PermissionFlowStep.LOCATION_DENIED, step)
                assertTrue(
                    viewModel.uiState.value.permission!!
                        .locationCanRequest,
                )
                assertTrue(viewModel.uiState.value.locationBlocked)
            }
        }

    @Test
    fun `창을 닫아 다시 물을 수 있다는 결과면 막히지 않고 위치 허용 버튼을 둔다`() =
        runTest {
            viewModel.launches.test {
                viewModel.onContinue()
                awaitItem()
                // 처음 요청 창을 바깥을 눌러 닫으면 launcher가 다시 물을 수 있다고 돌려준다(PermissionCanAskAgainTest).
                viewModel.onActionResult(PermissionAction.RequestForegroundLocation, canAskAgain = true)
                assertEquals(PermissionFlowStep.LOCATION_DENIED, step)
                assertFalse(viewModel.uiState.value.locationBlocked)

                // 다시 눌렀는데 창 없이 바로 거절되면 그때 막힘으로 바꾼다.
                viewModel.onRetryLocation()
                assertEquals(PermissionAction.RequestForegroundLocation, awaitItem())
                viewModel.onActionResult(PermissionAction.RequestForegroundLocation, canAskAgain = false)
                assertTrue(viewModel.uiState.value.locationBlocked)
            }
        }

    @Test
    fun `항상 허용을 나중으로 미루면 동작 권한으로 넘어간다`() =
        runTest {
            provider.updateOs { it.copy(location = LocationPermission.WHILE_IN_USE) }
            viewModel.launches.test {
                viewModel.onContinue()
                assertEquals(PermissionFlowStep.BACKGROUND_LOCATION, step)
                viewModel.onSkipBackground()
                assertEquals(PermissionAction.RequestActivity, awaitItem())
            }
        }

    @Test
    fun `알림을 거절해도 배터리 안내로 넘어간다`() =
        runTest {
            provider.updateOs { it.copy(location = LocationPermission.ALWAYS, activity = GrantState.GRANTED) }
            viewModel.launches.test {
                viewModel.onContinue()
                assertEquals(PermissionAction.RequestNotification, awaitItem())
                viewModel.onActionResult(PermissionAction.RequestNotification, canAskAgain = true)
                assertEquals(PermissionFlowStep.BATTERY_GUIDE, step)
                expectNoEvents()
            }
            assertEquals(
                GrantState.DENIED,
                viewModel.uiState.value.permission
                    ?.notification,
            )
        }

    @Test
    fun `같은 프로세스에서 권한 화면에 다시 들어오면 앞에서 거절한 권한부터 다시 묻는다`() =
        runTest {
            provider.updateOs { it.copy(location = LocationPermission.ALWAYS) }
            viewModel.launches.test {
                viewModel.onContinue()
                assertEquals(PermissionAction.RequestActivity, awaitItem())
                viewModel.onActionResult(PermissionAction.RequestActivity, canAskAgain = true)
                assertEquals(PermissionAction.RequestNotification, awaitItem())
            }

            // 설정 등에서 권한 화면을 새로 연다. provider는 Singleton이라 그대로다.
            val reentered = PermissionFlowViewModel(provider)
            reentered.launches.test {
                reentered.onContinue()
                assertEquals(PermissionAction.RequestActivity, awaitItem())
            }
        }
}
