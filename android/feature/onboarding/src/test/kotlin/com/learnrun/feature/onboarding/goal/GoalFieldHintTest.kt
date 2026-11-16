package com.learnrun.feature.onboarding.goal

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 고정값 칸 아래 안내(002 FR-028, Session 2026-11-16). 비어 있어도 되는 동안은 "비우면 …으로 시작해요"를 같이 보이고,
// 최종 목표를 넣어 고정값이 "필수"가 되면 범위 안내만 보인다. 칸 이름은 입력 칸의 접근성 이름으로도 붙는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1600dp")
class GoalFieldHintTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(state: GoalUiState) {
        compose.setContent {
            LearnRunTheme(darkTheme = false) { GoalScreen(state = state, actions = GoalActions({}, {}, {}, {}, {}, {}, {})) }
        }
    }

    @Test
    fun `시간 고정 고정값이 선택이면 기본값 안내를 같이 보인다`() {
        show(GoalUiState(loaded = true, axis = Axis.DURATION))

        compose.onNodeWithText(DURATION_OPTIONAL).assertExists()
    }

    @Test
    fun `목표 거리를 넣어 고정 시간이 필수가 되면 범위 안내만 보인다`() {
        show(GoalUiState(loaded = true, axis = Axis.DURATION, durationMinutes = "30", targetDistanceKm = "5"))

        compose.onNodeWithTag(GoalTestTags.REQUIRED).assertExists()
        compose.onNodeWithText(DURATION_REQUIRED).assertExists()
        compose.onNodeWithText(DURATION_OPTIONAL).assertDoesNotExist()
    }

    @Test
    fun `거리 고정 고정값이 선택이면 기본값 안내를 같이 보인다`() {
        show(GoalUiState(loaded = true, axis = Axis.DISTANCE))

        compose.onNodeWithText(DISTANCE_OPTIONAL).assertExists()
    }

    @Test
    fun `목표 기록을 넣어 고정 거리가 필수가 되면 범위 안내만 보인다`() {
        show(GoalUiState(loaded = true, axis = Axis.DISTANCE, distanceKm = "5", recordMinutes = "30"))

        compose.onNodeWithTag(GoalTestTags.REQUIRED).assertExists()
        compose.onNodeWithText(DISTANCE_REQUIRED).assertExists()
        compose.onNodeWithText(DISTANCE_OPTIONAL).assertDoesNotExist()
    }

    @Test
    fun `거리 고정 두 칸은 칸 이름을 접근성 이름으로 갖는다`() {
        show(GoalUiState(loaded = true, axis = Axis.DISTANCE, distanceKm = "5", recordMinutes = "30"))

        compose.onNodeWithTag(GoalTestTags.DISTANCE_INPUT).assert(hasContentDescription("고정 거리"))
        compose.onNodeWithTag(GoalTestTags.RECORD_MINUTES).assert(hasContentDescription("목표 기록"))
    }

    private companion object {
        const val DURATION_OPTIONAL = "10~120분, 5분 단위. 비우면 30분으로 시작해요"
        const val DURATION_REQUIRED = "10~120분, 5분 단위"
        const val DISTANCE_OPTIONAL = "1~42.195km, 0.1km 단위. 비우면 5km로 시작해요"
        const val DISTANCE_REQUIRED = "1~42.195km, 0.1km 단위"
    }
}
