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
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.report.R

/**
 * 009 결과 화면 route. app 모듈 LearnRunNavHost가 [reportGraph]를 등록하고, 006은 [result]로 runId를 넘긴다.
 * 결과 화면은 006 종료 직후에만 연다. 011 기록 상세는 결과 화면을 다시 열지 않고 같은 내용을 직접 보인다(2026-11-06).
 */
object ReportRoutes {
    const val RUN_ID = "runId"
    const val RESULT = "report/{$RUN_ID}"

    fun result(runId: String) = "report/$runId"

    // 지표 그래프("자세히 보기", FR-012·FR-028). 결과 화면과 011 기록 상세가 같은 route를 연다.
    const val METRICS = "report/{$RUN_ID}/metrics"

    fun metrics(runId: String) = "report/$runId/metrics"
}

/** 결과 화면을 닫을 때 갈 곳(FR-037). */
sealed interface ReportExit {
    /** 홈인 스테이지 화면. 뒤로 가기로 결과 화면에 다시 오지 않는다. */
    data object Stage : ReportExit

    /** 첫 측정·재측정은 003 결과 흐름(체감 강도·사다리 선택, 무효면 다시 재기)으로 넘긴다. */
    data object Assessment : ReportExit

    companion object {
        /** 측정 기록은 003 결과 route로 넘기고, 그 밖에는 스테이지 화면이다. */
        fun of(isAssessment: Boolean): ReportExit = if (isAssessment) Assessment else Stage
    }
}

/** 다른 spec 화면 route. feature 모듈은 서로를 모르므로 app 모듈이 넘긴다. */
data class ReportExitRoutes(
    // 001 공통 내비게이션의 스테이지 홈 route
    val stage: String,
    // 003 측정 결과 route
    val assessmentResult: (runId: String) -> String,
)

/**
 * 결과 화면 닫기(FR-037, T047).
 * - [ReportExit.Stage]: 스테이지 화면까지 `popUpTo`한다. back stack에 스테이지 화면이 없으면 전체를 비우고 연다.
 * - [ReportExit.Assessment]: 결과 화면을 back stack에서 빼고 003 결과 route를 연다.
 */
fun NavController.closeReport(
    runId: String,
    isAssessment: Boolean,
    routes: ReportExitRoutes,
) {
    when (ReportExit.of(isAssessment)) {
        ReportExit.Stage -> {
            val stageInStack = runCatching { getBackStackEntry(routes.stage) }.isSuccess
            navigate(routes.stage) {
                if (stageInStack) {
                    // 있던 스테이지 화면을 그대로 쓴다.
                    popUpTo(routes.stage)
                } else {
                    popUpTo(graph.id) { inclusive = true }
                }
                launchSingleTop = true
            }
        }

        ReportExit.Assessment -> {
            navigate(routes.assessmentResult(runId)) {
                popUpTo(ReportRoutes.RESULT) { inclusive = true }
            }
        }
    }
}

object ReportTestTags {
    const val RESULT_PLACEHOLDER = "report_result_placeholder"
}

/**
 * 결과 화면 route를 등록한다. [resultScreen]이 없으면 자리 표시 화면을 그린다.
 * [metricsScreen]이 있으면 지표 그래프 route([ReportRoutes.METRICS])도 등록한다.
 */
fun NavGraphBuilder.reportGraph(
    resultScreen: (@Composable (runId: String) -> Unit)? = null,
    metricsScreen: (@Composable (runId: String) -> Unit)? = null,
) {
    if (metricsScreen != null) {
        composable(
            route = ReportRoutes.METRICS,
            arguments = listOf(navArgument(ReportRoutes.RUN_ID) { type = NavType.StringType }),
        ) { backStackEntry ->
            metricsScreen(backStackEntry.arguments?.getString(ReportRoutes.RUN_ID).orEmpty())
        }
    }
    composable(
        route = ReportRoutes.RESULT,
        arguments = listOf(navArgument(ReportRoutes.RUN_ID) { type = NavType.StringType }),
    ) { backStackEntry ->
        val runId = backStackEntry.arguments?.getString(ReportRoutes.RUN_ID).orEmpty()
        if (resultScreen != null) {
            resultScreen(runId)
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
