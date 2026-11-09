package com.learnrun.feature.report

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.port.RecommendationReasonText
import com.learnrun.core.domain.port.ReportSections
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.feature.report.ResultFixtures.ready
import com.learnrun.feature.report.ResultFixtures.record
import com.learnrun.feature.report.ResultFixtures.report
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** T104: 018 US7 추천 이유는 15초 안에 READY가 됐고 추천이 같을 때만 추천 문구 아래 한 줄로 보인다(FR-040). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RecommendationReasonTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val reasonText = "체감 강도가 높아 같은 단계를 한 번 더 다져요."
    private val sections = ReportSections("끝까지 달렸어요.", "이번엔 크게 아쉬운 점이 없었어요.", "같은 페이스를 지켜 봐요.")

    private val run =
        record(
            report =
                report(perceivedExertion = 5).copy(
                    recommendation = Recommendation(RecommendationKind.MAINTENANCE, "RPE_HIGH", null, null),
                ),
        )

    @Test
    fun `맞는 이유가 READY로 오면 추천 문구 아래에 보인다`() {
        val state = ready(run, aiFeedback = slot(AiFeedbackState.READY, setOf("RPE_HIGH"))) as ResultUiState.Ready

        assertEquals(reasonText, state.recommendation?.aiReason)
        show(state)
        composeRule.onNodeWithTag(ResultTestTags.RECOMMENDATION_AI_REASON).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(reasonText).assertIsDisplayed()
        composeRule.onNodeWithTag(ResultTestTags.RECOMMENDATION_ACKNOWLEDGE).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `추천이 바뀌었거나 15초가 지났거나 이유가 없으면 추천 문구만 남는다`() {
        val changed = ready(run, aiFeedback = slot(AiFeedbackState.READY, setOf("BELOW_THRESHOLD"))) as ResultUiState.Ready
        val expired = ready(run, aiFeedback = slot(AiFeedbackState.EXPIRED, setOf("RPE_HIGH"))) as ResultUiState.Ready
        val none =
            ready(run, aiFeedback = AiFeedbackSlot(AiFeedbackState.READY, emptyList(), null, sections = sections)) as ResultUiState.Ready

        assertNull(changed.recommendation?.aiReason)
        assertNull(expired.recommendation?.aiReason)
        assertNull(none.recommendation?.aiReason)
        show(changed)
        composeRule.onNodeWithTag(ResultTestTags.RECOMMENDATION_AI_REASON).assertDoesNotExist()
        composeRule.onNodeWithTag(ResultTestTags.RECOMMENDATION_ACKNOWLEDGE).performScrollTo().assertIsDisplayed()
    }

    private fun slot(
        state: AiFeedbackState,
        basisReasons: Set<String>,
    ) = AiFeedbackSlot(
        state,
        emptyList(),
        null,
        sections = sections,
        recommendationReason = RecommendationReasonText(reasonText, RecommendationKind.MAINTENANCE, basisReasons),
    )

    private fun show(state: ResultUiState) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                ResultScreen(state, {}, {}, {}, {})
            }
        }
    }
}
