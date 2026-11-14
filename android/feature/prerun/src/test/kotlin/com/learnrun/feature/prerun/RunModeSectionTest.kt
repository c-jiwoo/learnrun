package com.learnrun.feature.prerun

import androidx.compose.material3.Text
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.prerun.PreRunPhrases
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.InMemoryStageRepository
import com.learnrun.core.fixtures.prerun.FakeRunSessionController
import com.learnrun.core.fixtures.prerun.FakeTodayRunPlanReader
import com.learnrun.core.fixtures.watch.FakeWatchPrepSender
import com.learnrun.core.fixtures.watch.FakeWatchStatusProvider
import com.learnrun.feature.prerun.usecase.ObservePreRunState
import com.learnrun.feature.prerun.usecase.PreRunDraftSession
import com.learnrun.feature.prerun.usecase.RunModeFixture
import com.learnrun.feature.prerun.usecase.SendToWatch
import com.learnrun.feature.prerun.usecase.StartRun
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 기기 없이 실제 ViewModel·초안 세션·013 상태 Fake를 연결해 방식 선택을 검증한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunModeSectionTest {
    @get:Rule val rule = createComposeRule()
    private val f = RunModeFixture()
    private var settings = 0
    private var permissionRequests = 0

    private fun show(
        mode: RunMode = RunMode.PHONE,
        position: PhonePosition? = null,
        watch: WatchStatus = WatchStatus.NOT_PAIRED,
        battery: Flow<Int?> = flowOf(null),
        watchSender: SendToWatch? = null,
    ) {
        val profile = f.profile.copy(defaultRunMode = mode, defaultPhonePosition = position)
        val provider = FakeWatchStatusProvider(watch)
        val vm =
            PreRunViewModel(
                PreRunRoute.stage(),
                ObservePreRunState(
                    FakeTodayRunPlanReader(requireNotNull(f.state.todayPlan)),
                    profiles = flowOf(profile),
                    watchStatuses = provider.observe(),
                    watchBattery = battery,
                ),
                PreRunDraftSession(profile.userId, PreRunRoute.stage(), f.drafts, f.clock, f.ids),
                StartRun(FakeRunSessionController(f.ids), f.drafts),
                profiles = flowOf(profile),
                sendToWatch = watchSender,
                gps = flowOf(GpsStatus.READY),
            )
        rule.setContent {
            LearnRunTheme(darkTheme = false) {
                PreRunDestination(
                    vm,
                    PreRunSlots({ _, _, _ -> }, {}),
                    {},
                    onWatchSettings = { settings++ },
                    onRequestWatchPermission = { permissionRequests++ },
                )
            }
        }
        rule.waitUntil { vm.state.value != null }
    }

    @Test fun `배터리 부족 안내는 시작을 막지 않고 잔량과 방식 변경을 반영한다`() {
        val battery = MutableStateFlow<Int?>(19)
        val owner = f.profile.userId
        val sender =
            SendToWatch(
                InMemoryStageRepository(owner, f.clock, InMemoryRunRepository(owner, f.clock, f.ids)),
                FakeWatchPrepSender(f.clock),
                f.drafts,
                InMemoryProfileRepository(owner, f.clock, f.ids),
                f.ids,
            )
        show(mode = RunMode.WATCH, watch = WatchStatus.CONNECTED, battery = battery, watchSender = sender)
        rule.onNodeWithText("워치 배터리가 부족해요").performScrollTo().assertExists()
        rule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertIsEnabled()
        rule.runOnIdle { battery.value = 20 }
        rule.onNodeWithText("워치 배터리가 부족해요").assertDoesNotExist()
        rule.runOnIdle { battery.value = null }
        rule.onNodeWithText("워치 배터리가 부족해요").assertDoesNotExist()
        rule.runOnIdle { battery.value = 19 }
        rule.onNodeWithText("워치 배터리가 부족해요").assertExists()
        rule.onNodeWithTag("prerun_mode_summary").performScrollTo().performClick()
        rule.onNodeWithTag("prerun_mode_PHONE_WATCH").performScrollTo().performClick()
        rule.onNodeWithText("워치 배터리가 부족해요").assertDoesNotExist()
        rule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertIsEnabled()
    }

    @Test fun `첫 PHONE 사용자는 위치 미선택으로 펼치고 선택 전 시작을 막는다`() {
        show()
        for (position in PhonePosition.entries) rule.onNodeWithTag("prerun_position_$position").performScrollTo().assertIsNotSelected()
        rule.onNodeWithText(PreRunPhrases.text(PreRunPhrases.CADENCE_POSITION_NOTICE)).assertExists()
        rule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertIsNotEnabled()
        rule
            .onNodeWithTag("prerun_position_POCKET")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        rule.runOnIdle { assertEquals(PhonePosition.POCKET, f.drafts.value?.phonePosition) }
        rule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertIsEnabled()
        rule.onNodeWithTag("prerun_position_HAND").performClick().assertIsSelected()
        rule.runOnIdle { assertEquals(PhonePosition.HAND, f.drafts.value?.phonePosition) }
    }

    @Test fun `저장된 값은 요약하고 펼치면 같은 위치가 선택되어 있다`() {
        show(position = PhonePosition.ARMBAND)
        rule.onNodeWithText("휴대폰만 · 암밴드").performScrollTo().performClick()
        rule.onNodeWithTag("prerun_position_ARMBAND").assertIsSelected()
    }

    @Test fun `PHONE_WATCH는 휴대폰 위치를 숨기고 워치 측정 안내를 보여 준다`() {
        show(mode = RunMode.PHONE_WATCH, position = PhonePosition.ARMBAND, watch = WatchStatus.CONNECTED)
        rule.onNodeWithTag("prerun_mode_summary").performScrollTo().performClick()
        rule.onNodeWithTag("prerun_position_ARMBAND").assertDoesNotExist()
        rule.onNodeWithText("케이던스와 심박은 워치로 재요").assertExists()
        rule.onNodeWithTag("prerun_mode_PHONE").performScrollTo().performClick()
        rule.waitUntil { f.drafts.value?.runMode == RunMode.PHONE }
        rule.onNodeWithTag("prerun_position_ARMBAND").assertIsSelected()
        rule.onNodeWithTag("prerun_mode_PHONE_WATCH").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(RunMode.PHONE_WATCH, f.drafts.value?.runMode)
            assertEquals(null, f.drafts.value?.phonePosition)
        }
    }

    // S15P31E104-597: 워치 측정 권한이 없어 잠겼으면 설정으로 보내지 않고 그 자리에서 워치 앱을 열어 묻는다(013 FR-003).
    @Test fun `권한 없는 WATCH 기본값은 잠긴 채 펼치고 그 자리에서 워치 권한을 묻는다`() {
        show(mode = RunMode.WATCH, watch = WatchStatus.NO_PERMISSION)
        rule.onNodeWithTag("prerun_mode_WATCH").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("prerun_mode_PHONE_WATCH").assertIsNotEnabled()
        rule.onNodeWithText(PreRunPhrases.text(PreRunPhrases.WATCH_PERMISSION_LOCK)).assertExists()
        rule.onNodeWithTag("prerun_watch_settings").assertDoesNotExist()
        rule.onNodeWithTag("prerun_watch_permission").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(1, permissionRequests)
            assertEquals(0, settings)
        }
        rule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertIsNotEnabled()
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun `방식 카드를 이미지로 렌더링한다`() {
        val policy =
            com.learnrun.core.domain.prerun.RunModePolicy
                .evaluate(f.profile, null, WatchStatus.CONNECTED, false)
        rule.setContent {
            LearnRunTheme(darkTheme = false) {
                com.learnrun.feature.prerun.section
                    .RunModeSummary(policy.summary.copy(expanded = true), policy.options, {}, {}, {}, {})
            }
        }
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        java.io.File(System.getProperty("java.io.tmpdir"), "learnrun-u2-mode-preview.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun `측정은 WATCH 잠금 이유와 휴대폰 워치 선택지를 보여 준다`() {
        val policy =
            com.learnrun.core.domain.prerun.RunModePolicy.evaluate(
                f.profile.copy(defaultRunMode = RunMode.WATCH),
                null,
                WatchStatus.CONNECTED,
                assessment = true,
            )
        rule.setContent {
            LearnRunTheme {
                com.learnrun.feature.prerun.section
                    .RunModeSummary(policy.summary, policy.options, {}, {}, {}, {})
            }
        }
        rule.onNodeWithText(PreRunPhrases.text(PreRunPhrases.ASSESSMENT_NEEDS_PHONE_LOCK)).assertExists()
        rule.onNodeWithTag("prerun_mode_WATCH").assertIsNotEnabled()
        rule.onNodeWithTag("prerun_mode_PHONE_WATCH").assertIsEnabled()
    }
}
