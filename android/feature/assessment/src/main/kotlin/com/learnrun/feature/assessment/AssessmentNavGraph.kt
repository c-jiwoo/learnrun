package com.learnrun.feature.assessment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.learnrun.core.domain.model.Id

// 003 화면 route(contracts/android-interfaces.md 내비게이션). app 모듈 LearnRunNavHost가 이 graph를 등록한다.
object AssessmentRoutes {
    const val RUN_ID = "runId"
    const val RESERVATION_ID = "reservationId"
    const val RESULT = "assessment/result/{$RUN_ID}"
    const val RECOMMEND = "assessment/recommend/{$RESERVATION_ID}"
    const val REASSESS = "assessment/reassess"

    fun result(runId: Id) = "assessment/result/$runId"

    fun recommend(reservationId: Id) = "assessment/recommend/$reservationId"
}

object AssessmentTestTags {
    const val PLACEHOLDER = "assessment_placeholder"
}

/** 측정 결과 → 체감 강도 → 제안, "실력 재기" 진입. 화면은 각 User Story에서 붙인다. */
fun NavGraphBuilder.assessmentGraph() {
    composable(
        route = AssessmentRoutes.RESULT,
        arguments = listOf(navArgument(AssessmentRoutes.RUN_ID) { type = NavType.StringType }),
    ) {
        AssessmentPlaceholder(title = stringResource(R.string.assessment_result_title))
    }
    composable(
        route = AssessmentRoutes.RECOMMEND,
        arguments = listOf(navArgument(AssessmentRoutes.RESERVATION_ID) { type = NavType.StringType }),
    ) {
        AssessmentPlaceholder(title = stringResource(R.string.assessment_recommend_title))
    }
    composable(AssessmentRoutes.REASSESS) {
        AssessmentPlaceholder(title = stringResource(R.string.assessment_reassess_title))
    }
}

@Composable
private fun AssessmentPlaceholder(
    title: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(AssessmentDimens.screenPadding).testTag(AssessmentTestTags.PLACEHOLDER),
        verticalArrangement = Arrangement.spacedBy(AssessmentDimens.itemGap),
    ) {
        Text(text = title, style = MaterialTheme.typography.headlineMedium)
        Text(
            text = stringResource(R.string.assessment_placeholder_message),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
