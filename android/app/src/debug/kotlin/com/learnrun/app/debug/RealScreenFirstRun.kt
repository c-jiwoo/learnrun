package com.learnrun.app.debug

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.learnrun.app.R
import com.learnrun.core.domain.assessment.model.InvalidAdvice
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.InvalidTip
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.consent.ConsentDocument
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.onboarding.RunAnswerChoice
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import com.learnrun.feature.assessment.recommend.LadderRecommendScreen
import com.learnrun.feature.assessment.recommend.LadderRecommendUiState
import com.learnrun.feature.assessment.result.AssessmentResultScreen
import com.learnrun.feature.assessment.result.AssessmentResultUiState
import com.learnrun.feature.engagement.onboarding.RunReminderPromptUiState
import com.learnrun.feature.foundation.battery.BatteryGuideScreen
import com.learnrun.feature.foundation.consent.ReconsentItem
import com.learnrun.feature.foundation.consent.ReconsentScreen
import com.learnrun.feature.foundation.consent.ReconsentUiState
import com.learnrun.feature.foundation.permission.PermissionFlowScreen
import com.learnrun.feature.foundation.permission.PermissionFlowStep
import com.learnrun.feature.foundation.signup.BirthDateError
import com.learnrun.feature.foundation.signup.NicknameError
import com.learnrun.feature.foundation.signup.SignupActions
import com.learnrun.feature.foundation.signup.SignupContent
import com.learnrun.feature.foundation.signup.SignupStep
import com.learnrun.feature.foundation.signup.SignupUiState
import com.learnrun.feature.onboarding.experience.ExperienceScreen
import com.learnrun.feature.onboarding.experience.ExperienceUiState
import com.learnrun.feature.onboarding.experience.RunAnswerScreen
import com.learnrun.feature.onboarding.frequency.FrequencyScreen
import com.learnrun.feature.onboarding.frequency.FrequencyUiState
import com.learnrun.feature.onboarding.goal.GoalActions
import com.learnrun.feature.onboarding.goal.GoalScreen
import com.learnrun.feature.onboarding.goal.GoalUiState
import com.learnrun.feature.onboarding.reminder.ReminderScreen
import com.learnrun.prototype.PrototypeGroup
import com.learnrun.prototype.PrototypeScreen
import com.learnrun.prototype.PrototypeState
import java.time.Instant
import com.learnrun.feature.foundation.signup.ConsentDocument as SignupConsentDocument

// 001·002 첫 실행. 알림 단계(Figma 210)는 첫 실행 틀 안에 012 알림 안내를 넣어 보이고, 온보딩의 테스트용 ReminderScreen도 함께 둔다.

private val documentsEffectiveAt: Instant = OnboardingFixtures.STARTED_AT

internal val signupDocuments =
    listOf(
        ConsentDocument(
            kind = ConsentKind.AI_FEEDBACK,
            textVersion = "v1",
            effectiveAt = documentsEffectiveAt,
            requiredForSignup = true,
            text = "달리기 기록 요약(거리·시간·페이스·심박)을 AI 피드백 생성을 위해 외부 AI 서비스로 보내요. 위치 좌표·이름·연락처는 보내지 않아요.",
        ),
        ConsentDocument(
            kind = ConsentKind.TRAINING,
            textVersion = "v1",
            effectiveAt = documentsEffectiveAt,
            requiredForSignup = false,
            text = "가명 처리한 달리기 기록을 코칭 품질을 높이는 학습에 써요. 동의하지 않아도 앱을 그대로 쓸 수 있어요.",
        ),
    )

internal fun firstRunGroup() =
    PrototypeGroup(
        title = R.string.debug_screens_group_first_run,
        screens =
            listOf(
                PrototypeScreen(
                    title = R.string.debug_screens_login,
                    figmaNodes = listOf("203:2"),
                    states = listOf(signup("기본 (203:2)", SignupUiState())),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_nickname,
                    figmaNodes = listOf("204:2"),
                    states =
                        listOf(
                            signup("지현 (204:2)", SignupUiState(step = SignupStep.NICKNAME, nickname = "지현")),
                            signup("빈 칸", SignupUiState(step = SignupStep.NICKNAME)),
                            signup("입력함", SignupUiState(step = SignupStep.NICKNAME, nickname = "달리는곰")),
                            signup(
                                "길이 오류",
                                SignupUiState(step = SignupStep.NICKNAME, nickname = "곰", nicknameError = NicknameError.LENGTH),
                            ),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_birth_date,
                    figmaNodes = emptyList(),
                    states =
                        listOf(
                            signup("빈 칸", SignupUiState(step = SignupStep.BIRTH_DATE, nickname = "달리는곰")),
                            signup("입력함", SignupUiState(step = SignupStep.BIRTH_DATE, nickname = "달리는곰", birthDate = "19950412")),
                            signup(
                                "만 14세 미만",
                                SignupUiState(
                                    step = SignupStep.BIRTH_DATE,
                                    nickname = "달리는곰",
                                    birthDate = "20150412",
                                    birthDateError = BirthDateError.UNDER_AGE,
                                ),
                            ),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_signup_consent,
                    figmaNodes = listOf("205:2"),
                    states =
                        listOf(
                            signup("고르기 전 (205:2)", consentStep()),
                            signup("필수만 체크", consentStep().copy(aiFeedbackAgreed = true)),
                            signup("필수 거절 안내", consentStep().copy(trainingAgreed = true, showConsentRejected = true)),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_reconsent,
                    figmaNodes = emptyList(),
                    states =
                        listOf(
                            screenState("두 항목") { modifier ->
                                ReconsentScreen(
                                    state =
                                        ReconsentUiState(
                                            items =
                                                signupDocuments.map { document ->
                                                    ReconsentItem(document.kind, consentId = null, textVersion = "v2", text = document.text)
                                                },
                                        ),
                                    onAgree = {},
                                    onDecline = {},
                                    modifier = modifier,
                                )
                            },
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_permission,
                    figmaNodes = listOf("211:2"),
                    states =
                        listOf(
                            permissionStep("권한 설명 (211:2)", PermissionFlowStep.EXPLAIN),
                            permissionStep("백그라운드 위치", PermissionFlowStep.BACKGROUND_LOCATION),
                            permissionStep("위치 거부", PermissionFlowStep.LOCATION_DENIED),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_battery,
                    figmaNodes = listOf("212:2"),
                    states =
                        listOf(
                            battery("삼성 (212:2)", samsung = true, settingsUnavailable = false),
                            battery("다른 제조사", samsung = false, settingsUnavailable = false),
                            battery("설정을 못 엶", samsung = true, settingsUnavailable = true),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_experience,
                    figmaNodes = listOf("206:2"),
                    states =
                        listOf(
                            experience("처음 달려요 고름 (206:2)", ExperienceUiState(loaded = true, experience = Experience.NEW)),
                            experience("고르기 전", ExperienceUiState(loaded = true)),
                            experience("지금 달려요", ExperienceUiState(loaded = true, experience = Experience.CURRENT)),
                            experience("안 고르고 다음", ExperienceUiState(loaded = true, missing = true)),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_run_answer,
                    figmaNodes = listOf("207:2"),
                    states =
                        listOf(
                            runAnswer(
                                "10~20분 고름 (207:2)",
                                ExperienceUiState(
                                    loaded = true,
                                    experience = Experience.CURRENT,
                                    runAnswer = RunAnswerChoice.FROM_10_TO_20,
                                ),
                            ),
                            runAnswer(
                                "달려 본 답",
                                ExperienceUiState(
                                    loaded = true,
                                    experience = Experience.CURRENT,
                                    runAnswer = RunAnswerChoice.FROM_10_TO_20,
                                ),
                            ),
                            runAnswer("처음 달려요 · 잘 모르겠어요 포함", ExperienceUiState(loaded = true, experience = Experience.NEW)),
                            runAnswer("안 고르고 다음", ExperienceUiState(loaded = true, experience = Experience.PAST, missing = true)),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_goal,
                    figmaNodes = listOf("208:2"),
                    states =
                        listOf(
                            goal("시간 추천 · 빈 입력 (208:2)", GoalUiState(loaded = true, axis = Axis.DURATION, recommendedAxis = Axis.DURATION)),
                            goal("시간 30분", GoalUiState(loaded = true, axis = Axis.DURATION, durationMinutes = "30")),
                            goal("거리 5km", GoalUiState(loaded = true, axis = Axis.DISTANCE, distanceKm = "5")),
                            // 두 카드의 선택 최종 목표 칸(T181).
                            goal(
                                "시간 30분 · 최종 목표 거리 5km",
                                GoalUiState(loaded = true, axis = Axis.DURATION, durationMinutes = "30", targetDistanceKm = "5"),
                            ),
                            goal(
                                "거리 10km · 최종 목표 기록 60분",
                                GoalUiState(loaded = true, axis = Axis.DISTANCE, distanceKm = "10", recordMinutes = "60"),
                            ),
                            goal(
                                "기록 줄이기 5km 30분",
                                GoalUiState(
                                    loaded = true,
                                    axis = Axis.RECORD,
                                    recommendedAxis = Axis.DISTANCE,
                                    distanceKm = "5",
                                    recordMinutes = "30",
                                    recordSeconds = "00",
                                ),
                            ),
                            goal(
                                "범위 밖 오류",
                                GoalUiState(
                                    loaded = true,
                                    axis = Axis.DURATION,
                                    durationMinutes = "5",
                                    violations = OnboardingFixtures.goalInputCases.first { it.name == "시간 5분" }.expected,
                                ),
                            ),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_frequency,
                    figmaNodes = listOf("209:2"),
                    states =
                        listOf(
                            frequency("추천 3회 (209:2)", 3),
                            frequency("최소", OnboardingRules.WEEKLY_FREQUENCY.first),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_reminder,
                    figmaNodes = listOf("210:2"),
                    states =
                        listOf(
                            reminderPromptState("012 알림 안내 · 꺼짐 · 요일 없음 (210:2)"),
                            reminderPromptState("012 알림 안내 · 요일 없이 켬", RunReminderPromptUiState(enabled = true, daysRequired = true)),
                            screenState("002 테스트용 · 꺼짐 · 요일 없음") { modifier ->
                                ReminderScreen(onDone = {}, onSkip = {}, onBack = {}, modifier = modifier)
                            },
                            screenState("켜짐 · 평일") { modifier ->
                                ReminderScreen(
                                    onDone = {},
                                    onSkip = {},
                                    onBack = {},
                                    initialEnabled = true,
                                    initialDays = setOf(0, 1, 2, 3, 4),
                                    modifier = modifier,
                                )
                            },
                        ),
                ),
                // 측정 결과·추천·무효(003). Figma 상태값을 그대로 넣는다.
                PrototypeScreen(
                    title = R.string.debug_screens_assessment_result,
                    figmaNodes = listOf("214:2"),
                    states = listOf(figmaResult("20:12 · 적당해요 (214:2)")),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_ladder_recommend,
                    figmaNodes = listOf("215:2"),
                    states =
                        listOf(
                            figmaRecommend("첫 여정 · 30분 동안 3.97km (215:2)"),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_assessment_invalid,
                    figmaNodes = listOf("217:2"),
                    states = listOf(figmaInvalid("GPS 약함 · 튄 경로 (217:2)")),
                ),
            ),
    )

private fun figmaResult(name: String) =
    screenState(name) { modifier ->
        var state by remember {
            mutableStateOf(
                AssessmentResultUiState.Valid(
                    sustainedMs = (20 * 60 + 12) * 1_000L,
                    distanceMeters = 2_580.0,
                    comfortablePaceSecPerKm = 470.0,
                    selectedExertion = 3,
                    saving = false,
                ),
            )
        }
        AssessmentResultScreen(
            state = state,
            onExertionSelected = { state = state.copy(selectedExertion = it) },
            onNext = {},
            onRetry = {},
            onRetrySave = {},
            modifier = modifier,
        )
    }

/** 첫 여정 화면(215). 2026-11-06부터 "조금 쉽게" 확인 화면(216)은 없다. */
private fun figmaRecommend(name: String) =
    screenState(name) { modifier ->
        LadderRecommendScreen(
            state =
                LadderRecommendUiState.Ready(
                    kind = JourneyKind.EXTEND,
                    firstGoal = Goal(Axis.DURATION, durationMs = 30 * 60_000L, distanceMeters = 3_970.0),
                    reason = "3km를 20분에 달렸으니 30분 동안 3.97km부터 시작해요",
                    pace = PaceRange(438.0, 468.0),
                    intermediateOptions = emptyList(),
                    selectedIntermediate = null,
                    finalGoal = Goal(Axis.DURATION, durationMs = 30 * 60_000L),
                    reassessment = false,
                    applyAxis = Axis.DURATION,
                    applyGoal = null,
                    choosing = false,
                ),
            onStart = {},
            onBack = {},
            modifier = modifier,
        )
    }

private fun figmaInvalid(name: String) =
    screenState(name) { modifier ->
        AssessmentResultScreen(
            state =
                AssessmentResultUiState.Invalid(
                    reason = InvalidReason.POOR_GPS,
                    advice =
                        InvalidAdvice(
                            streak = 1,
                            dominantReason = InvalidReason.POOR_GPS,
                            emphasis = false,
                            tip = InvalidTip.OPEN_SKY,
                        ),
                ),
            onExertionSelected = {},
            onNext = {},
            onRetry = {},
            onRetrySave = {},
            onClose = {},
            modifier = modifier,
        )
    }

private fun consentStep() =
    SignupUiState(
        step = SignupStep.CONSENT,
        nickname = "달리는곰",
        birthDate = "19950412",
        documents =
            signupDocuments.map {
                SignupConsentDocument(it.kind, it.textVersion, it.text, it.requiredForSignup)
            },
    )

/** 가입 단계. 입력·체크는 화면 안에서 바뀌고 다음·뒤로는 아무것도 하지 않는다. */
private fun signup(
    name: String,
    initial: SignupUiState,
) = screenState(name) { modifier -> SignupPreview(initial, modifier) }

@Composable
private fun SignupPreview(
    initial: SignupUiState,
    modifier: Modifier,
) {
    var state by remember { mutableStateOf(initial) }
    val actions =
        SignupActions(
            onNicknameChange = { state = state.copy(nickname = it, nicknameError = null) },
            onBirthDateChange = { state = state.copy(birthDate = it.filter(Char::isDigit).take(BIRTH_DATE_DIGITS), birthDateError = null) },
            setAiFeedbackAgreed = { state = state.copy(aiFeedbackAgreed = it) },
            setTrainingAgreed = { state = state.copy(trainingAgreed = it) },
            reconsent = { state = state.copy(showConsentRejected = false) },
            cancelSignup = { state = state.copy(showConsentRejected = false) },
        )
    SignupContent(state, actions, modifier)
}

private const val BIRTH_DATE_DIGITS = 8

private fun permissionStep(
    name: String,
    step: PermissionFlowStep,
) = screenState(name) { modifier ->
    PermissionFlowScreen(
        step = step,
        onContinue = {},
        onBackgroundConfirm = {},
        onSkipBackground = {},
        onRetryLocation = {},
        onOpenSettings = {},
        onNextFromDenied = {},
        modifier = modifier,
        onBack = {},
    )
}

private fun battery(
    name: String,
    samsung: Boolean,
    settingsUnavailable: Boolean,
) = screenState(name) { modifier ->
    BatteryGuideScreen(
        samsung = samsung,
        finishing = false,
        settingsUnavailable = settingsUnavailable,
        onOpenBatterySettings = {},
        onOpenAppDetails = {},
        onDone = {},
        onSkip = {},
        modifier = modifier,
        onBack = {},
    )
}

private fun experience(
    name: String,
    initial: ExperienceUiState,
) = screenState(name) { modifier ->
    var state by remember { mutableStateOf(initial) }
    ExperienceScreen(
        state = state,
        onSelect = { state = state.copy(experience = it, missing = false) },
        onNext = {},
        onBack = {},
        modifier = modifier,
    )
}

private fun runAnswer(
    name: String,
    initial: ExperienceUiState,
) = screenState(name) { modifier ->
    var state by remember { mutableStateOf(initial) }
    RunAnswerScreen(
        state = state,
        onSelect = { state = state.copy(runAnswer = it, missing = false) },
        onNext = {},
        onBack = {},
        modifier = modifier,
    )
}

private fun goal(
    name: String,
    initial: GoalUiState,
): PrototypeState =
    screenState(name) { modifier ->
        var state by remember { mutableStateOf(initial) }
        GoalScreen(state = state, actions = goalActions(state) { state = it }, onBack = {}, modifier = modifier)
    }

/** 목표 입력을 화면 안 상태로만 바꾼다. 숫자만 받는 정도로 ViewModel 입력 규칙을 흉내 낸다. */
internal fun goalActions(
    state: GoalUiState,
    update: (GoalUiState) -> Unit,
) = GoalActions(
    selectAxis = { axis -> update(state.copy(axis = axis, violations = emptyList())) },
    changeDuration = { update(state.copy(durationMinutes = it.filter(Char::isDigit).take(3), violations = emptyList())) },
    changeDistance = { update(state.copy(distanceKm = it.filter { c -> c.isDigit() || c == '.' }.take(6), violations = emptyList())) },
    choosePreset = { meters -> update(state.copy(distanceKm = kmText(meters), violations = emptyList())) },
    changeRecordMinutes = { update(state.copy(recordMinutes = it.filter(Char::isDigit).take(3), violations = emptyList())) },
    changeRecordSeconds = { update(state.copy(recordSeconds = it.filter(Char::isDigit).take(2), violations = emptyList())) },
    submit = {},
    changeTargetDistance = {
        update(
            state.copy(
                targetDistanceKm =
                    it
                        .filter { c ->
                            c.isDigit() || c == '.'
                        }.take(5),
                violations = emptyList(),
            ),
        )
    },
)

private fun kmText(meters: Double): String {
    val km = meters / METERS_PER_KM
    return if (km % 1.0 == 0.0) km.toInt().toString() else km.toString()
}

private const val METERS_PER_KM = 1_000.0

private fun frequency(
    name: String,
    count: Int,
) = screenState(name) { modifier ->
    var state by remember { mutableStateOf(FrequencyUiState(loaded = true, count = count, recommended = 3)) }
    FrequencyScreen(
        state = state,
        onDecrease = { state = state.copy(count = state.count - 1) },
        onIncrease = { state = state.copy(count = state.count + 1) },
        onNext = {},
        onBack = {},
        modifier = modifier,
    )
}
