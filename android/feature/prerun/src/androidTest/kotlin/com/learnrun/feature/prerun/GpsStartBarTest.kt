package com.learnrun.feature.prerun

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PermissionCardKind
import com.learnrun.core.domain.prerun.model.PreRunPrimaryAction
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 스테이지·측정 공통 GPS 상태와 시작 버튼·권한 복구 조작을 검증한다. */
@RunWith(AndroidJUnit4::class)
class GpsStartBarTest {
    @get:Rule val composeRule = createComposeRule()
    private var state by mutableStateOf(PreRunState(PreRunScreenMode.STAGE))
    private var notice by mutableStateOf(false)
    private var starts = 0
    private var backs = 0
    private var resolved: PermissionCardKind? = null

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
        composeRule.onNodeWithText("위치를 잡는 중이에요. 잡히면 시작할 수 있어요").assertIsDisplayed()
        composeRule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertIsNotEnabled()
        composeRule.runOnIdle {
            state = state.copy(gps = GpsStatus.READY, primaryAction = PreRunPrimaryAction.Start(true))
            notice = true
        }
        composeRule.onNodeWithText("위치를 잡았어요").assertDoesNotExist()
        composeRule.onNodeWithText("바로 출발하면 첫 100~200m 기록이 튈 수 있어요").assertIsDisplayed()
        composeRule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertIsEnabled().performClick()
        assertEquals(1, starts)
        composeRule.runOnIdle {
            state = state.copy(gps = GpsStatus.SLOW, primaryAction = PreRunPrimaryAction.Start(false))
        }
        composeRule.onNodeWithText("위치가 잘 안 잡혀요. 건물이나 나무가 없는 탁 트인 곳으로 옮겨 보세요").assertIsDisplayed()
        composeRule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertIsNotEnabled()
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
            composeRule.onNodeWithText("위치 권한이 꺼져 있어요").assertIsDisplayed()
            composeRule.onNodeWithText("켜기").performClick()
            assertEquals(PermissionCardKind.PERMISSION, resolved)
            composeRule.onNodeWithText("뒤로").performClick()
            composeRule.runOnIdle {
                state =
                    PreRunState(
                        mode,
                        gps = GpsStatus.LOCATION_OFF,
                        primaryAction = PreRunPrimaryAction.PermissionCard(PermissionCardKind.LOCATION_OFF),
                    )
            }
            composeRule.onNodeWithText("위치가 꺼져 있어요").assertIsDisplayed()
            composeRule.onNodeWithText("켜기").performClick()
            assertEquals(PermissionCardKind.LOCATION_OFF, resolved)
        }
        assertEquals(2, backs)
    }
}
