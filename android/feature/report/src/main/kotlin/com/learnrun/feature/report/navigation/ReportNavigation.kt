package com.learnrun.feature.report.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.report.R

/** 결과 화면에 들어온 경로. 짧은 기록 질문·뒤로 가기 동작이 이 값에 따라 달라진다(data-model 3절). */
enum class ReportEntry {
    // 006 종료 직후
    FINISH,

    // 011 기록 목록에서 다시 열기
    RECORDS,

    // 결과 알림("워치만" 기록 포함)
    NOTIFICATION,
    ;

    companion object {
        /** 값이 없거나 모르는 값이면 종료 직후로 본다. */
        fun from(value: String?): ReportEntry = entries.firstOrNull { it.name == value } ?: FINISH
    }
}

/** 009 결과 화면 route. app 모듈 LearnRunNavHost가 [reportGraph]를 등록하고, 006은 [result]로 runId를 넘긴다. */
object ReportRoutes {
    const val RUN_ID = "runId"
    const val ENTRY = "entry"
    const val RESULT = "report/{$RUN_ID}?$ENTRY={$ENTRY}"

    fun result(
        runId: String,
        entry: ReportEntry = ReportEntry.FINISH,
    ) = "report/$runId?$ENTRY=${entry.name}"
}

object ReportTestTags {
    const val RESULT_PLACEHOLDER = "report_result_placeholder"
}

/**
 * 결과 화면 route를 등록한다. [resultScreen]이 없으면 자리 표시 화면을 그린다.
 * 실제 결과 화면(`ResultScreen`)은 U1 T045가 붙인다.
 */
fun NavGraphBuilder.reportGraph(resultScreen: (@Composable (runId: String, entry: ReportEntry) -> Unit)? = null) {
    composable(
        route = ReportRoutes.RESULT,
        arguments =
            listOf(
                navArgument(ReportRoutes.RUN_ID) { type = NavType.StringType },
                navArgument(ReportRoutes.ENTRY) {
                    type = NavType.StringType
                    defaultValue = ReportEntry.FINISH.name
                },
            ),
    ) { backStackEntry ->
        val runId = backStackEntry.arguments?.getString(ReportRoutes.RUN_ID).orEmpty()
        val entry = ReportEntry.from(backStackEntry.arguments?.getString(ReportRoutes.ENTRY))
        if (resultScreen != null) {
            resultScreen(runId, entry)
        } else {
            ReportResultPlaceholder()
        }
    }
}

@Composable
private fun ReportResultPlaceholder(modifier: Modifier = Modifier) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(LearnRunTheme.colors.screen)
                .padding(LearnRunTheme.spacing.screenHorizontal)
                .testTag(ReportTestTags.RESULT_PLACEHOLDER),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
    ) {
        Text(
            text = stringResource(R.string.report_result_title),
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
        )
        Text(
            text = stringResource(R.string.report_result_placeholder_message),
            style = LearnRunTheme.typography.body,
            color = LearnRunTheme.colors.textSecondary,
        )
    }
}
