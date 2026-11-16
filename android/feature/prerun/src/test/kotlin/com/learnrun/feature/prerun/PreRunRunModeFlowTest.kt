package com.learnrun.feature.prerun

import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.prerun.model.PreRunPrimaryAction
import com.learnrun.core.domain.prerun.model.RunModeLock
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.prerun.FakeTodayRunPlanReader
import com.learnrun.core.fixtures.watch.FakeWatchStatusProvider
import com.learnrun.feature.prerun.usecase.ObservePreRunState
import com.learnrun.feature.prerun.usecase.PreRunDraftSession
import com.learnrun.feature.prerun.usecase.RunModeFixture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PreRunRunModeFlowTest {
    private val f = RunModeFixture()
    private val watch = FakeWatchStatusProvider(WatchStatus.CONNECTED)
    private val profile = f.profile.copy(defaultRunMode = RunMode.PHONE_WATCH)

    @BeforeEach fun before() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach fun after() {
        Dispatchers.resetMain()
    }

    private fun viewModel() =
        PreRunViewModel(
            PreRunRoute.stage(),
            ObservePreRunState(
                FakeTodayRunPlanReader(requireNotNull(f.state.todayPlan)),
                resolve = {
                    plan,
                    selection,
                    ->
                    ResolveRunSelection()(plan, selection.copy(kind = RunSlotKind.MAINTENANCE)).map { it.copy(kind = selection.kind) }
                },
                profiles = flowOf(profile),
                watchStatuses = watch.observe(),
            ),
            PreRunDraftSession(profile.userId, PreRunRoute.stage(), f.drafts, f.clock, f.ids),
            profiles = flowOf(profile),
        )

    @Test fun `워치 연결 해제는 저장 휴대폰+워치를 잠그고 권한 없는 선택 명령도 거절한다`() =
        runTest {
            val vm = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            watch.emit(WatchStatus.DISCONNECTED)
            runCurrent()
            assertEquals(
                true,
                vm.state.value
                    ?.runModeSummary
                    ?.expanded,
            )
            vm.onRunMode(RunMode.PHONE_WATCH)
            runCurrent()
            assertNull(f.drafts.value?.runMode)
            watch.emit(WatchStatus.NOT_PAIRED)
            runCurrent()
            assertEquals(
                RunMode.PHONE,
                vm.state.value
                    ?.runModeSummary
                    ?.mode,
            )
        }
}
