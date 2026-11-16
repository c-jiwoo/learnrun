package com.learnrun.feature.onboarding.goal

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import org.junit.Assert.assertTrue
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

    // S15P31E104-645: 거리 프리셋 칩이 왼쪽 절반에만 모였다. 네 칩이 고정 거리 칸 폭을 나눠 채운다.
    @Test
    fun `거리 프리셋 칩은 고정 거리 칸 폭을 채운다`() {
        show(GoalUiState(loaded = true, axis = Axis.DISTANCE))

        val field = compose.onNodeWithTag(GoalTestTags.DISTANCE_INPUT).getUnclippedBoundsInRoot()
        val first = compose.onNodeWithTag(GoalTestTags.preset(FIVE_KM)).getUnclippedBoundsInRoot()
        val last = compose.onNodeWithTag(GoalTestTags.preset(FULL)).getUnclippedBoundsInRoot()

        assertTrue("첫 칩 ${first.left} / 칸 ${field.left}", kotlin.math.abs((first.left - field.left).value) < 1f)
        assertTrue("끝 칩 ${last.right} / 칸 ${field.right}", kotlin.math.abs((last.right - field.right).value) < 1f)
    }

    private companion object {
        const val FIVE_KM = 5_000.0
        const val FULL = 42_195.0
        const val DURATION_OPTIONAL = "10~240분, 5분 단위. 비우면 30분으로 시작해요"
        const val DURATION_REQUIRED = "10~240분, 5분 단위"
        const val DISTANCE_OPTIONAL = "1~42.195km, 0.1km 단위. 비우면 5km로 시작해요"
        const val DISTANCE_REQUIRED = "1~42.195km, 0.1km 단위"
    }
}
