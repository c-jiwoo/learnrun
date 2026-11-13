package com.learnrun.feature.prerun

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.prerun.PreRunValidator
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PermissionCardKind
import com.learnrun.core.domain.prerun.model.PreRunPrimaryAction
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.prerun.model.RunModeSummary
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 스테이지·측정 공통 GPS 상태와 시작 버튼·권한 복구 조작을 검증한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GpsStartBarTest {
    @get:Rule val composeRule = createComposeRule()
    private var state by mutableStateOf(PreRunState(PreRunScreenMode.STAGE))
    private var notice by mutableStateOf(false)
    private var starts = 0
    private var backs = 0
    private var resolved: PermissionCardKind? = null

    @Test fun `만료된 체크인의 재확인 안내와 비활성 시작 버튼을 표시한다`() {
        state =
            state.copy(
                gps = GpsStatus.READY,
                primaryAction = PreRunPrimaryAction.Start(false),
                error = DomainError.Validation(PreRunValidator.CHECK_IN_EXPIRED, "checkIn"),
            )
        show()
        composeRule.onNodeWithText("체크인 시간이 지났어요. 다시 확인해 주세요").assertIsDisplayed()
        composeRule.onNodeWithText("러닝 시작").assertIsNotEnabled()
    }

    private fun show() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                PreRunScreen(
                    state,
                    PreRunSlots({ _, _, _ -> }, { }),
                    { },
                    { backs++ },
                    Modifier,
                    onPrimaryAction = { starts++ },
                    gpsJumpNotice = notice,
                    onPermission = { resolved = it },
                )
            }
        }
    }

    @Test
    fun searchingReadyAndSlowUpdateStartWithoutAnotherAction() {
        show()
        composeRule.onNodeWithText("위치를 잡는 중이에요. 잡히면 시작할 수 있어요").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertIsNotEnabled()
        composeRule.runOnIdle {
            state = state.copy(gps = GpsStatus.READY, primaryAction = PreRunPrimaryAction.Start(true))
            notice = true
        }
        composeRule.onNodeWithText("위치를 잡았어요").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("바로 출발하면 첫 100~200m 기록이 튈 수 있어요").performScrollTo().assertIsDisplayed()
        composeRule
            .onNodeWithTag(PreRunTestTags.PRIMARY_ACTION)
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, starts)
        composeRule.runOnIdle {
            state = state.copy(gps = GpsStatus.SLOW, primaryAction = PreRunPrimaryAction.Start(false))
        }
        composeRule.onNodeWithText("위치가 잘 안 잡혀요. 건물이나 나무가 없는 탁 트인 곳으로 옮겨 보세요").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertIsNotEnabled()
    }

    // S15P31E104-586: 휴대폰 위치를 고르기 전에는 시작 키가 잠긴다. 이유는 늘 보이지 않고, 잠긴 키를 누를 때만 잠깐 보인다(005 FR-012).
    @Test
    fun `휴대폰 위치를 고르기 전 잠긴 시작 키를 누르면 이유를 잠깐 보인다`() {
        state =
            state.copy(
                gps = GpsStatus.READY,
                primaryAction = PreRunPrimaryAction.Start(false),
                runModeSummary = RunModeSummary(RunMode.PHONE, phonePosition = null, expanded = true),
            )
        show()
        composeRule.onNodeWithText(PHONE_POSITION_HINT).assertDoesNotExist()
        composeRule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).performScrollTo().assertIsNotEnabled()

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).performClick()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithText(PHONE_POSITION_HINT).assertExists()
        assertEquals(0, starts)

        composeRule.mainClock.advanceTimeBy(3_000)
        composeRule.onNodeWithText(PHONE_POSITION_HINT).assertDoesNotExist()
    }

    @Test
    fun `워치와 함께 달리면 잠긴 시작 키를 눌러도 휴대폰 위치 안내를 보이지 않는다`() {
        state =
            state.copy(
                gps = GpsStatus.SEARCHING,
                primaryAction = PreRunPrimaryAction.Start(false),
                runModeSummary = RunModeSummary(RunMode.PHONE_WATCH, phonePosition = null, expanded = false),
            )
        show()
        composeRule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).performScrollTo().performClick()
        composeRule.onNodeWithText(PHONE_POSITION_HINT).assertDoesNotExist()
    }

    @Test
    fun watchStartWaitReplacesGpsStatusAndKeepsStartDisabled() {
        state =
            state.copy(
                gps = GpsStatus.READY,
                waitingForWatchStart = true,
                primaryAction = PreRunPrimaryAction.Start(false),
            )
        show()
        composeRule.onNodeWithText("워치 연결을 확인하고 있어요").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("위치를 잡았어요").assertDoesNotExist()
        composeRule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertIsNotEnabled()
        composeRule.runOnIdle { state = state.copy(waitingForWatchStart = false) }
        composeRule.onNodeWithText("워치 연결을 확인하고 있어요").assertDoesNotExist()
        composeRule.onNodeWithText("위치를 잡았어요").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun permissionAndLocationCardsOnlyBlockStartInBothScreenModes() {
        show()
        for (mode in listOf(PreRunScreenMode.STAGE, PreRunScreenMode.ASSESSMENT)) {
            composeRule.runOnIdle {
                state =
                    PreRunState(
                        mode,
                        gps = GpsStatus.PERMISSION_REQUIRED,
                        primaryAction = PreRunPrimaryAction.PermissionCard(PermissionCardKind.PERMISSION),
                    )
            }
            composeRule.onNodeWithText("위치 권한이 꺼져 있어요").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("켜기").performScrollTo().performClick()
            assertEquals(PermissionCardKind.PERMISSION, resolved)
            composeRule.onNodeWithContentDescription("뒤로").performClick()
            composeRule.runOnIdle {
                state =
                    PreRunState(
                        mode,
                        gps = GpsStatus.LOCATION_OFF,
                        primaryAction = PreRunPrimaryAction.PermissionCard(PermissionCardKind.LOCATION_OFF),
                    )
            }
            composeRule.onNodeWithText("위치가 꺼져 있어요").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("켜기").performScrollTo().performClick()
            assertEquals(PermissionCardKind.LOCATION_OFF, resolved)
        }
        assertEquals(2, backs)
    }

    private companion object {
        const val PHONE_POSITION_HINT = "휴대폰을 어디에 둘지 골라 주세요"
    }
}
