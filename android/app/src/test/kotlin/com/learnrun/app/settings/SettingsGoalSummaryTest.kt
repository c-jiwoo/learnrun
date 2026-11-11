package com.learnrun.app.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

// 002 verification 2-7, T186: 설정 메인 운동 목표 행은 온보딩 카드 이름(시간 고정·거리 고정)과 고정값, 최종 목표를 보인다.
// 고정값이 비면 기본값(30분·5km)을 보이고, 예전 기록 줄이기는 거리 고정, 체중 줄이기는 시간 고정 30분으로 보인다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SettingsGoalSummaryTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun show(goal: GoalSummary?) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                SettingsScreen(onItemClick = {}, summary = SettingsSummary(goal = goal))
            }
        }
    }

    private fun assertShown(text: String) {
        composeRule.onNodeWithText(text).performScrollTo()
    }

    private fun profile(
        axis: Axis?,
        goal: Goal?,
        targetDistanceMeters: Double? = null,
    ) = UserProfile.initial(Id(UUID(0, 1))).copy(axis = axis, goal = goal, targetDistanceMeters = targetDistanceMeters)

    @Test
    fun `시간 고정은 고정 시간과 최종 목표 거리를 보인다`() {
        show(goalSummary(profile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000L, distanceMeters = 5_900.0))))
        assertShown("시간 고정 · 30분 · 5.9km")
    }

    @Test
    fun `거리 고정은 고정 거리와 최종 목표 기록을 보인다`() {
        show(goalSummary(profile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 1_680_000L))))
        assertShown("거리 고정 · 5km · 28분")
    }

    @Test
    fun `예전에 초까지 넣은 목표 기록은 그대로 보인다`() {
        show(GoalSummary.FixedDistance(21_097.5, finalTimeMs = 6_330_000L))
        assertShown("거리 고정 · 21.0975km · 105분 30초")
    }

    @Test
    fun `목표를 비워 저장하면 기본 고정값으로 보인다`() {
        show(goalSummary(profile(Axis.DURATION, null)))
        assertShown("시간 고정 · 30분")
    }

    @Test
    fun `거리 고정 목표를 비우면 5km로 보인다`() {
        show(goalSummary(profile(Axis.DISTANCE, null)))
        assertShown("거리 고정 · 5km")
    }

    @Test
    fun `예전 기록 줄이기는 거리 고정과 목표 기록으로 맞춘다`() {
        val summary = goalSummary(profile(Axis.RECORD, Goal(Axis.RECORD, distanceMeters = 10_000.0, targetTimeMs = 3_000_000L), 10_000.0))
        assertEquals(GoalSummary.FixedDistance(10_000.0, 3_000_000L), summary)
    }

    @Test
    fun `예전 체중 줄이기는 시간 고정 30분으로 맞춘다`() {
        val summary = goalSummary(profile(Axis.WEIGHT, Goal(Axis.WEIGHT, targetWeightKg = 60.0)))
        assertEquals(GoalSummary.FixedDuration(30), summary)
    }

    @Test
    fun `목표 종류가 없으면 값을 비운다`() {
        assertNull(goalSummary(profile(null, null)))
    }
}
