package com.learnrun.feature.foundation.watch

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.watch.WatchSetupIssue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T009: 설정의 워치 항목(013 spec US1·US5-3·US5-4). 상태별 태그·안내와 설치·권한·설정 이동 action을 본다.
 * 에뮬레이터 없이 돌도록 Robolectric으로 둔다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WatchSettingsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val actions = mutableListOf<WatchSettingsAction>()

    private fun show(state: WatchSettingsUiState) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                WatchSettingsScreen(state = state, onAction = { actions += it })
            }
        }
    }

    private fun state(
        issue: WatchSetupIssue?,
        heartRate: HealthPermissionUi = HealthPermissionUi.GRANTED,
        weight: HealthPermissionUi = HealthPermissionUi.GRANTED,
    ) = WatchSettingsUiState(issue = issue, healthConnectHeartRate = heartRate, healthConnectWeight = weight)

    // 연결·해제 버튼은 화면 하단에 고정돼 스크롤 없이 누른다. 나머지는 스크롤 영역 안에 있다.
    private fun clickTag(tag: String) {
        composeRule.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun assertText(text: String) {
        composeRule.onNodeWithText(text).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun noWatchShowsPairingGuideAndLocksConnect() {
        show(state(WatchSetupIssue.NO_WATCH))

        composeRule.onNodeWithTag(WatchSettingsTestTags.STATUS).assertTextEquals("연결 안 됨")
        assertText("갤럭시 워치4 이후 모델을 휴대폰과 먼저 연결해 주세요")
        composeRule.onNodeWithTag(WatchSettingsTestTags.CONNECT).assertIsNotEnabled()
    }

    @Test
    fun unsupportedModelSaysSoAndLocksConnect() {
        show(state(WatchSetupIssue.UNSUPPORTED_MODEL))

        composeRule.onNodeWithTag(WatchSettingsTestTags.STATUS).assertTextEquals("연결 안 됨")
        assertText("지원하지 않는 워치예요. 갤럭시 워치4 이후 모델에서 쓸 수 있어요")
        composeRule.onNodeWithTag(WatchSettingsTestTags.CONNECT).assertIsNotEnabled()
    }

    @Test
    fun notLinkedShowsStepsAndConnects() {
        show(state(WatchSetupIssue.NOT_LINKED))

        composeRule.onNodeWithTag(WatchSettingsTestTags.STATUS).assertTextEquals("연결 안 됨")
        assertText("이렇게 연결해요")
        assertText("워치에 런런 앱 설치")
        assertText("워치 측정 권한 허용")
        assertText("Health Connect 읽기 허용")
        composeRule.onNodeWithTag(WatchSettingsTestTags.CONNECT).assertIsEnabled()

        composeRule.onNodeWithTag(WatchSettingsTestTags.CONNECT).performScrollTo().performClick()

        assertEquals(listOf(WatchSettingsAction.Connect), actions)
    }

    @Test
    fun missingAppAsksToInstallOnWatch() {
        show(state(WatchSetupIssue.APP_NOT_INSTALLED))

        composeRule.onNodeWithTag(WatchSettingsTestTags.STATUS).assertTextEquals("연결 안 됨")
        assertText("워치에 런런 앱을 설치해 주세요")

        clickTag(WatchSettingsTestTags.INSTALL_APP)

        assertEquals(listOf(WatchSettingsAction.InstallWatchApp), actions)
    }

    @Test
    fun deniedExercisePermissionShowsNoPermissionAndOpensWatchPermission() {
        show(state(WatchSetupIssue.EXERCISE_PERMISSION_DENIED))

        composeRule.onNodeWithTag(WatchSettingsTestTags.STATUS).assertTextEquals("권한 없음")
        assertText("워치에서 런런 앱의 심박·운동 측정 권한을 허용해 주세요")

        clickTag(WatchSettingsTestTags.WATCH_PERMISSION)

        assertEquals(listOf(WatchSettingsAction.RequestWatchPermission), actions)
    }

    @Test
    fun unreachableWatchShowsDisconnected() {
        show(state(WatchSetupIssue.UNREACHABLE))

        composeRule.onNodeWithTag(WatchSettingsTestTags.STATUS).assertTextEquals("끊김")
        assertText("워치와 연결이 끊겼어요. 워치가 켜져 있고 휴대폰과 가까이 있는지 확인해 주세요")
    }

    @Test
    fun unreachableWatchOffersReconnectCheck() {
        show(state(WatchSetupIssue.UNREACHABLE))

        assertText("워치와 연결이 끊겼어요. 워치가 켜져 있고 휴대폰과 가까이 있는지 확인해 주세요")
        clickTag(WatchSettingsTestTags.RECONNECT)

        assertEquals(listOf<WatchSettingsAction>(WatchSettingsAction.Reconnect), actions)
    }

    @Test
    fun connectedHidesStepsAndDisconnects() {
        show(state(issue = null))

        composeRule.onNodeWithTag(WatchSettingsTestTags.STATUS).assertTextEquals("연결됨")
        composeRule.onNodeWithText("이렇게 연결해요").assertDoesNotExist()
        composeRule.onNodeWithTag(WatchSettingsTestTags.CONNECT).assertDoesNotExist()
        composeRule.onNodeWithTag(WatchSettingsTestTags.HEALTH_CONNECT_GUIDE).assertDoesNotExist()

        // S15P31E104-593: 해제는 확인을 거친다. 키를 눌러도 바로 해제하지 않는다.
        composeRule.onNodeWithTag(WatchSettingsTestTags.DISCONNECT).performScrollTo().performClick()
        assertEquals(emptyList<WatchSettingsAction>(), actions)
        composeRule.onNodeWithText("워치 연결을 끊을까요?").assertIsDisplayed()

        composeRule.onNode(hasText("연결 해제") and hasAnyAncestor(hasTestTag(WatchSettingsTestTags.DISCONNECT_CONFIRM))).performClick()

        assertEquals(listOf(WatchSettingsAction.Disconnect), actions)
    }

    @Test
    fun disconnectConfirmCancelKeepsConnectionAndRepeatedTapsDoNotToggle() {
        show(state(issue = null))

        // QA F61: 같은 자리를 빠르게 여러 번 눌러도 확인 창만 뜨고 해제되지 않는다.
        repeat(3) { composeRule.onNodeWithTag(WatchSettingsTestTags.DISCONNECT).performScrollTo().performClick() }
        composeRule.onNodeWithText("취소").performClick()

        assertEquals(emptyList<WatchSettingsAction>(), actions)
        composeRule.onNodeWithText("워치 연결을 끊을까요?").assertDoesNotExist()
    }

    @Test
    fun connectedWithoutHealthConnectStaysConnectedAndLinksToSettings() {
        show(state(issue = null, heartRate = HealthPermissionUi.DENIED, weight = HealthPermissionUi.DENIED))

        composeRule.onNodeWithTag(WatchSettingsTestTags.STATUS).assertTextEquals("연결됨")
        assertText("끊긴 구간 채우기와 체중 읽기는 Health Connect 권한이 있어야 해요")
        composeRule.onNodeWithTag(WatchSettingsTestTags.HEART_RATE_VALUE).assertTextEquals("꺼짐")
        composeRule.onNodeWithTag(WatchSettingsTestTags.WEIGHT_VALUE).assertTextEquals("꺼짐")

        clickTag(WatchSettingsTestTags.HEALTH_CONNECT_SETTINGS)

        assertEquals(listOf(WatchSettingsAction.OpenHealthConnectSettings), actions)
    }

    @Test
    fun weightOnlyDeniedSaysWeightCannotBeRead() {
        show(state(issue = null, weight = HealthPermissionUi.DENIED))

        composeRule.onNodeWithTag(WatchSettingsTestTags.HEART_RATE_VALUE).assertTextEquals("켜짐")
        composeRule.onNodeWithTag(WatchSettingsTestTags.WEIGHT_VALUE).assertTextEquals("꺼짐")
        assertText("체중은 권한이 없어 읽지 못해요")
    }

    @Test
    fun linkedWatchWithoutHealthConnectAsksPermissionInOrder() {
        show(state(WatchSetupIssue.EXERCISE_PERMISSION_DENIED, heartRate = HealthPermissionUi.DENIED))

        clickTag(WatchSettingsTestTags.HEALTH_CONNECT_REQUEST)

        assertEquals(listOf(WatchSettingsAction.RequestHealthConnect), actions)
    }

    @Test
    fun healthConnectNotInstalledSaysSo() {
        show(
            state(
                issue = null,
                heartRate = HealthPermissionUi.UNAVAILABLE,
                weight = HealthPermissionUi.UNAVAILABLE,
            ),
        )

        assertText("Health Connect를 설치하면 켤 수 있어요")
        clickTag(WatchSettingsTestTags.HEALTH_CONNECT_SETTINGS)

        assertEquals(listOf(WatchSettingsAction.OpenHealthConnectSettings), actions)
    }

    @Test
    fun backGoesBack() {
        show(state(WatchSetupIssue.NOT_LINKED))

        composeRule.onNodeWithTag(WatchSettingsTestTags.BACK).performClick()

        assertEquals(listOf(WatchSettingsAction.Back), actions)
    }
}
