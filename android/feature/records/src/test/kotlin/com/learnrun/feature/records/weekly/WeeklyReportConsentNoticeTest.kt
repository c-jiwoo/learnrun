package com.learnrun.feature.records.weekly

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.fixtures.records.FakeWeeklyReportRepository
import com.learnrun.core.fixtures.records.WeeklyReportScenario
import com.learnrun.core.fixtures.records.WeeklyReportScenarios
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

// 018 T080: 동의가 꺼졌거나 재동의가 필요하면 목록 위에 동의 안내와 개인정보·동의 링크를 보이고, 이미 받은 리포트는 그대로 보인다(spec US5, quickstart C1).
// 안내는 app이 010 AiFeedbackConsentNotice를 slot으로 넘긴다. 여기서는 같은 문구와 링크를 가진 slot으로 자리와 표시 조건만 본다.
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class WeeklyReportConsentNoticeTest {
    @get:Rule
    val compose = createComposeRule()

    private val consentOn = MutableStateFlow(true)
    private var settingsOpened = 0
    private lateinit var model: WeeklyReportListViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val best: RunId = Id(UUID.fromString("00000000-0000-4000-8000-0000000018c1"))
        val worst: RunId = Id(UUID.fromString("00000000-0000-4000-8000-0000000018c2"))
        val repository = FakeWeeklyReportRepository(listOf(WeeklyReportScenarios.generate(WeeklyReportScenario.NORMAL, best, worst)))
        model = WeeklyReportListViewModel(repository, consentOn)
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                WeeklyReportListRoute(
                    model,
                    onBack = {},
                    onOpen = {},
                    consentNotice = {
                        Column(Modifier.testTag(NOTICE)) {
                            Text("설정에서 AI 피드백을 켤 수 있어요")
                            LearnRunTextButton(text = "설정 열기", onClick = { settingsOpened++ })
                        }
                    },
                )
            }
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `동의가 꺼지면 목록 위에 안내와 설정 링크를 보이고 이전 리포트는 그대로 보인다`() {
        consentOn.value = false

        compose.onNodeWithTag(NOTICE).assertIsDisplayed()
        compose.onNodeWithText("설정에서 AI 피드백을 켤 수 있어요").assertIsDisplayed()
        compose.onNodeWithText("10월 19일 ~ 10월 25일").assertIsDisplayed()
        compose.onNodeWithText("설정 열기").performClick()
        assertEquals(1, settingsOpened)
    }

    @Test
    fun `동의가 켜져 있으면 안내가 없다`() {
        compose.onNodeWithText("10월 19일 ~ 10월 25일").assertIsDisplayed()
        compose.onNodeWithTag(NOTICE).assertDoesNotExist()
    }

    @Test
    fun `다시 동의하면 안내가 사라진다`() {
        consentOn.value = false
        compose.onNodeWithTag(NOTICE).assertIsDisplayed()

        consentOn.value = true

        compose.onNodeWithTag(NOTICE).assertDoesNotExist()
        assertEquals(false, model.state.value.consentOff)
    }

    private companion object {
        const val NOTICE = "weekly_consent_notice"
    }
}
