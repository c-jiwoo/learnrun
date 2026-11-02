package com.learnrun.app.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.learnrun.app.AppFeatureFlags
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 002 verification 2-7: 설정 메인 운동 목표 행은 목표 종류마다 값을 보이고, 목표가 비어 있으면 편집 화면처럼 "목표 없음"을 보인다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SettingsGoalSummaryTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun show(summary: SettingsSummary) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                SettingsScreen(featureFlags = AppFeatureFlags(), onItemClick = {}, summary = summary)
            }
        }
    }

    private fun assertShown(text: String) {
        composeRule.onNodeWithText(text).performScrollTo()
    }

    @Test
    fun `거리 목표 없이 저장하면 목표 없음으로 보인다`() {
        show(SettingsSummary(goalAxis = Axis.DISTANCE))
        assertShown("달리는 거리 · 목표 없음")
    }

    @Test
    fun `거리 목표는 km로 보인다`() {
        show(SettingsSummary(goalAxis = Axis.DISTANCE, goalDistanceMeters = 21_097.5))
        assertShown("달리는 거리 · 21.0975km")
    }

    @Test
    fun `시간 목표 없이 저장하면 목표 없음으로 보인다`() {
        show(SettingsSummary(goalAxis = Axis.DURATION))
        assertShown("이어 달리는 시간 · 목표 없음")
    }

    @Test
    fun `기록 줄이기는 목표 거리로 보인다`() {
        show(SettingsSummary(goalAxis = Axis.RECORD, goalDistanceMeters = 5_000.0))
        assertShown("기록 줄이기 · 5km")
    }

    @Test
    fun `체중 줄이기는 목표 체중으로 보인다`() {
        show(SettingsSummary(goalAxis = Axis.WEIGHT, weightLoss = true, targetWeightKg = 60.0))
        assertShown("체중 줄이기 · 목표 60kg")
    }
}
