package com.learnrun.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.feature.onboarding.experience.ExperienceRoute
import com.learnrun.feature.onboarding.experience.RunAnswerRoute
import com.learnrun.feature.onboarding.frequency.FrequencyRoute
import com.learnrun.feature.onboarding.goal.GoalRoute
import com.learnrun.feature.onboarding.reminder.ReminderContent
import com.learnrun.feature.onboarding.reminder.ReminderRoute
import com.learnrun.feature.onboarding.reminder.ReminderScreen

/** 온보딩 route. 앱 NavHost는 [GRAPH]로 들어오고, 그 안에서 [RESUME]이 이어 갈 단계로 보낸다. */
object OnboardingRoutes {
    /** 앱 `LearnRunRoutes.ONBOARDING`과 같은 값이다. */
    const val GRAPH = "onboarding"
    const val RESUME = "onboarding/resume"

    fun step(step: OnboardingStep): String = "onboarding/${step.name.lowercase()}"

    /** 화면이 있는 단계. COMPLETED는 화면이 아니라 완료 처리다. */
    val STEPS: List<OnboardingStep> = OnboardingStep.entries - OnboardingStep.COMPLETED
}

object OnboardingTestTags {
    const val LOADING = "onboarding_loading"
    const val BACK = "onboarding_back"
}

/**
 * 온보딩 graph(contracts/android-interfaces.md 내비게이션 계약). feature 모듈끼리 참조하지 않으므로 012 알림 안내는
 * [reminderContent] slot으로 받아 질문 1~4와 같은 화면 틀 안에 그리게 하고(기본은 테스트용 [ReminderScreen]), 완료 뒤 다음 화면(001 권한 → 배터리 → 005)은 [onCompleted]로 앱에 맡긴다.
 * 앱 `LearnRunNavHost.kt`에 등록하는 일은 001 T154다.
 *
 * 각 단계의 화면 안 뒤로 키와 시스템 뒤로가기는 같은 곳(앞 단계)으로 간다(019 FR-010). 첫 단계(EXPERIENCE)는 앞 단계가 없어
 * [onExit]으로 앱에 맡긴다. null이면 첫 단계에는 뒤로 키를 두지 않고 시스템 뒤로가기도 가로채지 않는다.
 */
fun NavGraphBuilder.onboardingGraph(
    navController: NavController,
    onCompleted: () -> Unit,
    // 012 알림 화면이 붙기 전까지는 Figma 210 테스트용 화면을 그린다. 진행 막대·디오라마·뒤로 키는 [ReminderRoute]의 틀이 그린다.
    reminderContent: ReminderContent = { onDone, onSkip, frame ->
        ReminderScreen(onDone = onDone, onSkip = onSkip, frame = frame)
    },
    onExit: (() -> Unit)? = null,
) {
    navigation(startDestination = OnboardingRoutes.RESUME, route = OnboardingRoutes.GRAPH) {
        composable(OnboardingRoutes.RESUME) {
            ResumeRoute(
                onStep = { step ->
                    navController.navigate(OnboardingRoutes.step(step)) {
                        popUpTo(OnboardingRoutes.RESUME) { inclusive = true }
                    }
                },
                onCompleted = onCompleted,
            )
        }
        OnboardingRoutes.STEPS.forEach { step ->
            composable(OnboardingRoutes.step(step)) {
                val onBack: (() -> Unit)? =
                    if (step == OnboardingRoutes.STEPS.first()) onExit else ({ navController.backFromStep(step) })
                if (onBack != null) BackHandler(onBack = onBack)
                when (step) {
                    OnboardingStep.EXPERIENCE -> {
                        ExperienceRoute(
                            hiltViewModel(),
                            onNext = { navController.navigate(OnboardingRoutes.step(OnboardingStep.RUN_ANSWER)) },
                            onBack = onBack,
                        )
                    }

                    OnboardingStep.RUN_ANSWER -> {
                        RunAnswerRoute(
                            hiltViewModel(),
                            onNext = { navController.navigate(OnboardingRoutes.step(OnboardingStep.GOAL)) },
                            onBack = onBack,
                        )
                    }

                    OnboardingStep.GOAL -> {
                        GoalRoute(
                            hiltViewModel(),
                            onNext = { navController.navigate(OnboardingRoutes.step(OnboardingStep.WEEKLY_FREQUENCY)) },
                            onBack = onBack,
                        )
                    }

                    OnboardingStep.WEEKLY_FREQUENCY -> {
                        FrequencyRoute(
                            hiltViewModel(),
                            onNext = { navController.navigate(OnboardingRoutes.step(OnboardingStep.REMINDER)) },
                            onBack = onBack,
                        )
                    }

                    OnboardingStep.REMINDER -> {
                        ReminderRoute(
                            hiltViewModel(),
                            reminderContent,
                            onCompleted,
                            onMissingStep = { missing -> navController.navigate(OnboardingRoutes.step(missing)) },
                            onBack = onBack,
                        )
                    }

                    OnboardingStep.COMPLETED -> {
                        Unit
                    }
                }
            }
        }
    }
}

/**
 * 앞 단계로 돌아간다. 이어 하기([OnboardingRoutes.RESUME])로 중간 단계에 바로 들어왔으면 뒤에 앞 단계가 쌓여 있지 않으므로
 * 앞 단계 화면을 새로 연다. 그냥 popBackStack()을 부르면 온보딩 graph가 비어 빈 화면이 된다.
 */
internal fun NavController.backFromStep(step: OnboardingStep) {
    val steps = OnboardingRoutes.STEPS
    val index = steps.indexOf(step)
    if (index <= 0) return
    val previous = OnboardingRoutes.step(steps[index - 1])
    if (previousBackStackEntry?.destination?.route == previous) {
        popBackStack()
    } else {
        navigate(previous) { popUpTo(OnboardingRoutes.step(step)) { inclusive = true } }
    }
}

@Composable
private fun ResumeRoute(
    onStep: (OnboardingStep) -> Unit,
    onCompleted: () -> Unit,
    viewModel: OnboardingResumeViewModel = hiltViewModel(),
) {
    val target by viewModel.target.collectAsStateWithLifecycle()
    LaunchedEffect(target) {
        when (val current = target) {
            ResumeTarget.Loading -> Unit

            ResumeTarget.Completed -> onCompleted()

            // REMINDER까지 저장하고 완료 처리 전에 멈췄으면 알림 단계부터 다시 보여 준다.
            is ResumeTarget.Step -> onStep(if (current.step == OnboardingStep.COMPLETED) OnboardingStep.REMINDER else current.step)
        }
    }
    Text(text = "", modifier = Modifier.testTag(OnboardingTestTags.LOADING))
}
