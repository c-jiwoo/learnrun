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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

// T105. 설정 권한 상태 행은 provider.observe() 값을 그대로 보여 준다.
@OptIn(ExperimentalCoroutinesApi::class)
class PermissionSettingsViewModelTest {
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private lateinit var provider: FakePermissionStateProvider

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        provider = FakePermissionStateProvider(clock)
    }

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `OS 설정 링크를 열고 돌아오면 다시 읽은 상태를 보여 준다`() =
        runTest {
            val viewModel = PermissionSettingsViewModel(provider)
            assertEquals(GrantState.DENIED, viewModel.permission.value?.notification)

            viewModel.launches.test {
                viewModel.onOpenSettings()
                assertEquals(PermissionAction.OpenAppSettings, awaitItem())
            }
            provider.updateOs { it.copy(location = LocationPermission.ALWAYS, notification = GrantState.GRANTED) }
            viewModel.onSettingsReturned()

            assertEquals(LocationPermission.ALWAYS, viewModel.permission.value?.location)
            assertEquals(GrantState.GRANTED, viewModel.permission.value?.notification)
        }
}
