package com.learnrun.app.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import com.learnrun.app.R
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunSpacing
import com.learnrun.feature.onboarding.onboardingGraph
import kotlinx.coroutines.launch

/** 002 온보딩 graph 등록 모양(`onboardingGraph(navController, reminderContent, onCompleted)`). */
typealias OnboardingGraph = NavGraphBuilder.(
    navController: NavController,
    reminderContent: @Composable (onDone: () -> Unit, onSkip: () -> Unit) -> Unit,
    onCompleted: () -> Unit,
) -> Unit

/**
 * 앱이 쓰는 002 온보딩 graph(T154). 화면이 hiltViewModel을 써서 Hilt 없이 그리는 테스트는 넘기지 않는다.
 * 첫 질문에서 뒤로 가면 뒤에 쌓인 화면이 없어 홈으로 보낸다(019 FR-010). 온보딩을 마치지 않았으면 [OnboardingGate]가 다시 온보딩으로 돌린다.
 */
val LearnRunOnboardingGraph: OnboardingGraph = { navController, reminderContent, onCompleted ->
    onboardingGraph(
        navController,
        onCompleted = onCompleted,
        reminderContent = reminderContent,
        onExit = { navController.popBackOrStageHome() },
    )
}

object OnboardingGateTestTags {
    const val REMINDER_SKIP = "onboarding_reminder_skip"
}

// 온보딩을 마치지 않으면 들어갈 수 없는 곳(002 FR-024): 스테이지 홈, 달리기 시작, 측정 시작.
// 진행 중 달리기 화면(RUN)은 막지 않는다. 이미 시작한 기록을 잃지 않게 한다.
private val GATED_ROUTES =
    setOf(
        LearnRunRoutes.STAGE,
        LearnRunRoutes.RUN_START,
        LearnRunRoutes.STAGE_RUN_START,
        LearnRunRoutes.FIRST_ASSESSMENT_START,
        LearnRunRoutes.REASSESSMENT_START,
    )

/**
 * 아직 모르면(completed == null) 돌리지 않는다. 계정 DB를 읽기 전에 홈이 온보딩으로 튀지 않게 한다.
 * [stageReady]는 홈 계획이 READY인지다. 스테이지는 온보딩과 첫 측정을 마쳐야 생기므로 true면 온보딩 진행 상태와 관계없이 돌리지 않는다.
 * 다시 로그인해 새로 받은 계정 DB에는 온보딩 진행 상태 행이 없어 completed가 false로 온다(S15P31E104-549).
 * 계획을 읽는 중(null)에도 돌리지 않고 값이 온 뒤에 판단한다.
 */
fun needsOnboarding(
    route: String?,
    completed: Boolean?,
    stageReady: Boolean?,
): Boolean = completed == false && stageReady == false && route in GATED_ROUTES

/** 첫 실행 흐름(온보딩 → 권한 → 배터리 안내)이 끝난 뒤 갈 곳. 스테이지가 이미 있으면 첫 측정 대신 홈이다. */
fun firstRunFlowExit(stageReady: Boolean?): String = if (stageReady == true) LearnRunRoutes.STAGE else LearnRunRoutes.FIRST_ASSESSMENT_START

/**
 * T157: 002 `OnboardingRepository.observeCompleted()`가 false인데 막힌 곳에 오면 온보딩 이어 하기(`onboarding/resume`)로
 * 보내고 "온보딩을 마쳐요"를 보여 준다. 온보딩 graph route로 가면 002가 이어 할 단계를 고른다.
 * 스테이지가 이미 있는 계정은 보내지 않는다([needsOnboarding]).
 */
@Composable
fun OnboardingGate(
    completed: Boolean?,
    stageReady: Boolean?,
    currentRoute: String?,
    navController: NavController,
    snackbarHostState: SnackbarHostState,
) {
    val message = stringResource(R.string.onboarding_gate_message)
    val scope = rememberCoroutineScope()
    LaunchedEffect(completed, stageReady, currentRoute) {
        val route = currentRoute ?: return@LaunchedEffect
        if (!needsOnboarding(route, completed, stageReady)) return@LaunchedEffect
        navController.navigate(LearnRunRoutes.ONBOARDING) {
            popUpTo(route) { inclusive = true }
            launchSingleTop = true
        }
        // 이동하면 이 effect가 취소되므로 안내는 화면 scope에서 띄운다.
        scope.launch { snackbarHostState.showSnackbar(message) }
    }
}

/** 012 알림 안내가 들어오기 전 알림 단계 자리(002 T052). 건너뛰기만 있다. */
@Composable
fun ReminderPlaceholder(
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(LearnRunSpacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(LearnRunSpacing.element),
    ) {
        Text(text = stringResource(R.string.onboarding_reminder_placeholder_title), style = MaterialTheme.typography.headlineMedium)
        Text(
            text = stringResource(R.string.destination_placeholder_message),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LearnRunTextButton(
            text = stringResource(R.string.onboarding_reminder_skip),
            onClick = onSkip,
            modifier = Modifier.testTag(OnboardingGateTestTags.REMINDER_SKIP),
        )
    }
}
