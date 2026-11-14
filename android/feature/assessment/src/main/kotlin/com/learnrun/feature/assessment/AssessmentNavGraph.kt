package com.learnrun.feature.assessment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.assessment.PendingAssessment
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.feature.assessment.level.ReassessmentLevelRoute
import com.learnrun.feature.assessment.level.ReassessmentLevelViewModel
import com.learnrun.feature.assessment.recommend.LadderRecommendRoute
import com.learnrun.feature.assessment.recommend.LadderRecommendViewModel
import com.learnrun.feature.assessment.result.AssessmentResultRoute
import com.learnrun.feature.assessment.result.AssessmentResultViewModel

// 003 화면 route(contracts/android-interfaces.md 내비게이션). app 모듈 LearnRunNavHost가 이 graph를 등록한다.
object AssessmentRoutes {
    const val RUN_ID = "runId"
    const val RESERVATION_ID = "reservationId"
    const val RESULT = "assessment/result/{$RUN_ID}"
    const val RECOMMEND = "assessment/recommend/{$RESERVATION_ID}"
    const val LEVEL = "assessment/level/{$RUN_ID}"
    const val REASSESS = "assessment/reassess"

    fun result(runId: Id) = "assessment/result/$runId"

    fun recommend(reservationId: Id) = "assessment/recommend/$reservationId"

    fun level(runId: Id) = "assessment/level/$runId"

    /** 측정 뒤 이어서 갈 화면. 체감 강도 전이면 결과 화면, 첫 여정을 시작하기 전이면 첫 여정 화면이다. */
    fun pending(pending: PendingAssessment): String =
        when (pending) {
            is PendingAssessment.AwaitingResult -> result(pending.runId)
            is PendingAssessment.AwaitingSelection -> recommend(pending.reservation.id)
        }
}

object AssessmentTestTags {
    const val PLACEHOLDER = "assessment_placeholder"
}

/** 화면 사이 이동. 다른 spec 화면으로 가는 일은 app 모듈이 정한다. */
class AssessmentNavigation(
    // 측정 결과 → 체감 강도 저장 뒤 제안 화면
    val toProposal: (Id) -> Unit,
    // 무효 측정의 "다시 재기"·실력 측정 → 005 측정 모드 시작 화면
    val toMeasurementStart: () -> Unit,
    // 첫 여정을 시작한 뒤 → 스테이지 홈
    val onFinished: () -> Unit,
    // 무효 측정 결과 지도(017 US4). app이 이 run의 저장 경로를 카카오맵(못 쓰면 지도 배경 없는 경로)으로 그린다.
    // null이면 지금처럼 가상 지도를 그린다(화면 뼈대 테스트).
    val runRouteMap: (@Composable (runId: Id, modifier: Modifier) -> Unit)? = null,
    // 재측정이 지금 여정 1단계 이상 → 수준 안내 화면. null이면 [onFinished]로 돌아간다.
    val toLevel: ((runId: Id) -> Unit)? = null,
    // 004 다음 목표 대기 중 재측정 → 004 다음 목표 정하기(측정 id를 넘긴다). null이면 [onFinished]로 돌아간다.
    val toNextGoal: ((measurementId: Id) -> Unit)? = null,
    // 결과·수준 안내 화면을 그냥 닫을 때(닫기 키·시스템 뒤로가기) → 스테이지 홈(019 FR-011). null이면 [onFinished]를 쓴다.
    val onClose: (() -> Unit)? = null,
)

/**
 * 측정 결과 → 체감 강도 → 제안, "실력 측정" 진입. [repository]가 없으면(Hilt 없이 그리는 화면 뼈대 테스트) 자리 표시 화면을 그린다.
 */
fun NavGraphBuilder.assessmentGraph(
    repository: AssessmentRepository?,
    navigation: AssessmentNavigation,
) {
    composable(
        route = AssessmentRoutes.RESULT,
        arguments = listOf(navArgument(AssessmentRoutes.RUN_ID) { type = NavType.StringType }),
    ) { entry ->
        val runId = entry.arguments?.getString(AssessmentRoutes.RUN_ID)?.let { Id.parse(it).getOrNull() }
        if (repository == null || runId == null) {
            AssessmentPlaceholder(title = stringResource(R.string.assessment_result_title))
        } else {
            AssessmentResultRoute(
                viewModel = viewModel(key = "assessment-result-$runId") { AssessmentResultViewModel(repository, runId) },
                onProposal = navigation.toProposal,
                onRetry = navigation.toMeasurementStart,
                routeMap = navigation.runRouteMap?.let { map -> { modifier -> map(runId, modifier) } },
                onFinished = navigation.onFinished,
                onLevel = { navigation.toLevel?.invoke(runId) ?: navigation.onFinished() },
                onNextGoal = { measurementId -> navigation.toNextGoal?.invoke(measurementId) ?: navigation.onFinished() },
                onClose = navigation.onClose ?: navigation.onFinished,
            )
        }
    }
    composable(
        route = AssessmentRoutes.RECOMMEND,
        arguments = listOf(navArgument(AssessmentRoutes.RESERVATION_ID) { type = NavType.StringType }),
    ) { entry ->
        val reservationId = entry.arguments?.getString(AssessmentRoutes.RESERVATION_ID)?.let { Id.parse(it).getOrNull() }
        if (repository == null || reservationId == null) {
            AssessmentPlaceholder(title = stringResource(R.string.assessment_recommend_title))
        } else {
            LadderRecommendRoute(
                viewModel = viewModel(key = "assessment-recommend-$reservationId") { LadderRecommendViewModel(repository, reservationId) },
                onDone = navigation.onFinished,
            )
        }
    }
    composable(
        route = AssessmentRoutes.LEVEL,
        arguments = listOf(navArgument(AssessmentRoutes.RUN_ID) { type = NavType.StringType }),
    ) { entry ->
        val runId = entry.arguments?.getString(AssessmentRoutes.RUN_ID)?.let { Id.parse(it).getOrNull() }
        if (repository == null || runId == null) {
            AssessmentPlaceholder(title = stringResource(R.string.assessment_reassess_title))
        } else {
            ReassessmentLevelRoute(
                viewModel = viewModel(key = "assessment-level-$runId") { ReassessmentLevelViewModel(repository, runId) },
                onConfirm = navigation.onFinished,
                onClose = navigation.onClose ?: navigation.onFinished,
            )
        }
    }
    // 설정 "실력 측정"·011 나의 기록에서 들어온다. 첫 측정과 같은 방식이라 005 측정 모드 시작 화면으로 이어 간다(FR-018).
    // 재측정을 권하는 알림은 만들지 않는다.
    composable(AssessmentRoutes.REASSESS) {
        LaunchedEffect(Unit) { navigation.toMeasurementStart() }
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
