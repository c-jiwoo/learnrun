package com.learnrun.feature.assessment.result

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.model.InvalidAdvice
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.InvalidTip
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 017 T064: 무효 측정 결과 지도는 app이 넘긴 실제 경로 지도를 그리고, 사유·제목·"다시 재기"는 그대로다(FR-020).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InvalidResultMapTest {
    @get:Rule
    val compose = createComposeRule()

    private fun state(reason: InvalidReason) =
        AssessmentResultUiState.Invalid(reason, InvalidAdvice(1, reason, false, InvalidTip.RUN_FARTHER))

    @Test
    fun `경로 지도 슬롯이 있으면 가상 지도 대신 그 지도를 그리고 다른 내용은 그대로다`() {
        var drawn = 0
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                AssessmentResultScreen(
                    state = state(InvalidReason.SHORT_DISTANCE),
                    onExertionSelected = {},
                    onNext = {},
                    onRetry = {},
                    onRetrySave = {},
                    routeMap = { modifier ->
                        drawn += 1
                        Box(modifier)
                    },
                )
            }
        }

        // 슬롯이 받은 Modifier에 지도 자리 태그가 붙어 있다. 한 노드에 태그가 둘이면 앞의 것이 남는다.
        compose.onNodeWithTag(InvalidResultTestTags.ROUTE_MAP).assertExists()
        compose.onNodeWithText("달린 거리가 300m가 안 돼요").assertExists()
        compose.onNodeWithTag(InvalidResultTestTags.RETRY).assertExists()
        assertEquals(true, drawn > 0)
    }

    @Test
    fun `GPS가 튄 기록도 슬롯이 있으면 가짜 튄 경로 대신 실제 경로 지도를 그린다`() {
        var drawn = 0
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                AssessmentResultScreen(
                    state = state(InvalidReason.POOR_GPS),
                    onExertionSelected = {},
                    onNext = {},
                    onRetry = {},
                    onRetrySave = {},
                    routeMap = { modifier ->
                        drawn += 1
                        Box(modifier)
                    },
                )
            }
        }

        compose.onNodeWithTag(InvalidResultTestTags.ROUTE_MAP).assertExists()
        assertEquals(true, drawn > 0)
    }

    @Test
    fun `슬롯이 없으면(화면 뼈대) 경로 지도 자리를 만들지 않는다`() {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                AssessmentResultScreen(
                    state = state(InvalidReason.SHORT_DISTANCE),
                    onExertionSelected = {},
                    onNext = {},
                    onRetry = {},
                    onRetrySave = {},
                )
            }
        }

        compose.onNodeWithTag(InvalidResultTestTags.ROUTE_MAP).assertDoesNotExist()
        compose.onNodeWithTag(InvalidResultTestTags.RETRY).assertExists()
    }
}
