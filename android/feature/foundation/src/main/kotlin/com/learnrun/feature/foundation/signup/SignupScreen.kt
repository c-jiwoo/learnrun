package com.learnrun.feature.foundation.signup

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunIconTile
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunStepProgress
import com.learnrun.core.designsystem.component.LearnRunTextField
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.FirstRunScaffold
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.theme.IconTileColors
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.feature.foundation.R
import com.learnrun.core.designsystem.R as DesignR

object SignupTestTags {
    const val LOGIN = "signup_login"
    const val GOOGLE_BUTTON = "signup_google"
    const val NICKNAME = "signup_nickname"
    const val NICKNAME_FIELD = "signup_nickname_field"
    const val NICKNAME_ERROR = "signup_nickname_error"
    const val BIRTH_DATE = "signup_birth_date"
    const val BIRTH_DATE_FIELD = "signup_birth_date_field"
    const val BIRTH_DATE_ERROR = "signup_birth_date_error"
    const val NEXT = "signup_next"
    const val BACK = "signup_back"
    const val PROBLEM = "signup_problem"
    const val RETRY = "signup_retry"
    const val BUSY = "signup_busy"
}

// 진행 막대에 세는 가입 단계: 닉네임, 생년월일, 동의.
internal const val SIGNUP_STEP_COUNT = 3

/** 가입·로그인 화면. 끝나면 [onFinished]로 새 계정인지 알려 app이 다음 route를 고른다. */
@Composable
fun SignupRoute(
    viewModel: SignupViewModel,
    onFinished: (SignupResult) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.finished) { state.finished?.let(onFinished) }
    SignupScreen(state = state, viewModel = viewModel, modifier = modifier)
}

@Composable
fun SignupScreen(
    state: SignupUiState,
    viewModel: SignupViewModel,
    modifier: Modifier = Modifier,
) {
    val actions = remember(viewModel) { viewModel.actions() }
    SignupContent(state, actions, modifier)
}

/** 단계 화면이 부르는 ViewModel 동작. 미리보기에서는 빈 동작을 넘긴다. */
class SignupActions(
    val signInWithGoogle: () -> Unit = {},
    val onNicknameChange: (String) -> Unit = {},
    val submitNickname: () -> Unit = {},
    val onBirthDateChange: (String) -> Unit = {},
    val submitBirthDate: () -> Unit = {},
    val setAiFeedbackAgreed: (Boolean) -> Unit = {},
    val setTrainingAgreed: (Boolean) -> Unit = {},
    val submitConsent: () -> Unit = {},
    val reconsent: () -> Unit = {},
    val cancelSignup: () -> Unit = {},
    val back: () -> Unit = {},
    val retry: () -> Unit = {},
)

private fun SignupViewModel.actions() =
    SignupActions(
        signInWithGoogle = ::signInWithGoogle,
        onNicknameChange = ::onNicknameChange,
        submitNickname = ::submitNickname,
        onBirthDateChange = ::onBirthDateChange,
        submitBirthDate = ::submitBirthDate,
        setAiFeedbackAgreed = ::setAiFeedbackAgreed,
        setTrainingAgreed = ::setTrainingAgreed,
        submitConsent = ::submitConsent,
        reconsent = ::reconsent,
        cancelSignup = ::cancelSignup,
        back = ::back,
        retry = ::retry,
    )

@Composable
fun SignupContent(
    state: SignupUiState,
    actions: SignupActions,
    modifier: Modifier = Modifier,
) {
    when (state.step) {
        SignupStep.LOGIN -> LoginStep(state, actions, modifier)
        SignupStep.NICKNAME -> NicknameStep(state, actions, modifier)
        SignupStep.BIRTH_DATE -> BirthDateStep(state, actions, modifier)
        SignupStep.CONSENT -> SignupConsentStep(state, actions, modifier)
    }
}

/** 로그인: 섬 10개 여정 아래 toy 카드에 소개와 Google 키를 둔다. */
@Composable
private fun LoginStep(
    state: SignupUiState,
    actions: SignupActions,
    modifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    FirstRunScaffold(scene = FirstRunScene.JOURNEY, modifier = modifier, bottomBar = {}) {
        LearnRunCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.section)) {
                Column(modifier = Modifier.testTag(SignupTestTags.LOGIN), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
                        LearnRunIconTile(DesignR.drawable.ic_lucide_footprints, IconTileColors(colors.primary, colors.primaryLip))
                        Text(
                            text = stringResource(R.string.signup_login_title),
                            style = LearnRunTheme.typography.headline,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                    }
                    Text(
                        text = stringResource(R.string.signup_login_message),
                        style = LearnRunTheme.typography.body,
                        color = colors.textSecondary,
                    )
                }
                LearnRunKeycapButton(
                    text = stringResource(R.string.signup_login_google),
                    onClick = actions.signInWithGoogle,
                    style = LearnRunKeycapStyle.SECONDARY,
                    enabled = !state.busy,
                    modifier = Modifier.testTag(SignupTestTags.GOOGLE_BUTTON),
                )
            }
        }
        SignupStatus(state, onRetry = actions.retry)
    }
}

@Composable
private fun NicknameStep(
    state: SignupUiState,
    actions: SignupActions,
    modifier: Modifier,
) {
    FirstRunScaffold(
        scene = FirstRunScene.NICKNAME,
        modifier = modifier,
        signText = state.nickname,
        topBar = { SignupTopBar(state, index = 0, onBack = actions.back) },
        bottomBar = { SignupNextButton(state, onNext = actions.submitNickname) },
    ) {
        LearnRunCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xl)) {
                StepHeader(R.string.signup_nickname_title, R.string.signup_nickname_message, tag = SignupTestTags.NICKNAME)
                Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
                    LearnRunTextField(
                        value = state.nickname,
                        onValueChange = actions.onNicknameChange,
                        label = stringResource(R.string.signup_nickname_label),
                        isError = state.nicknameError != null,
                        modifier = Modifier.fillMaxWidth().testTag(SignupTestTags.NICKNAME_FIELD),
                    )
                    state.nicknameError?.let {
                        FieldError(R.string.signup_nickname_error_length, tag = SignupTestTags.NICKNAME_ERROR)
                    }
                }
            }
        }
        SignupStatus(state, onRetry = actions.retry)
    }
}

@Composable
private fun BirthDateStep(
    state: SignupUiState,
    actions: SignupActions,
    modifier: Modifier,
) {
    FirstRunScaffold(
        scene = FirstRunScene.NICKNAME,
        modifier = modifier,
        signText = state.nickname,
        topBar = { SignupTopBar(state, index = 1, onBack = actions.back) },
        bottomBar = { SignupNextButton(state, onNext = actions.submitBirthDate) },
    ) {
        LearnRunCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xl)) {
                StepHeader(R.string.signup_birth_title, R.string.signup_birth_message, tag = SignupTestTags.BIRTH_DATE)
                Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
                    LearnRunTextField(
                        value = state.birthDate,
                        onValueChange = actions.onBirthDateChange,
                        label = stringResource(R.string.signup_birth_label),
                        isError = state.birthDateError != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().testTag(SignupTestTags.BIRTH_DATE_FIELD),
                    )
                    state.birthDateError?.let { error ->
                        val text =
                            when (error) {
                                BirthDateError.INVALID -> R.string.signup_birth_error_invalid
                                BirthDateError.UNDER_AGE -> R.string.signup_birth_error_under_age
                            }
                        FieldError(text, tag = SignupTestTags.BIRTH_DATE_ERROR)
                    }
                }
            }
        }
        SignupStatus(state, onRetry = actions.retry)
    }
}

/** 카드 안 단계 제목(Jua)과 설명. [tag]는 단계가 보이는지 확인하는 test tag다. */
@Composable
internal fun StepHeader(
    @StringRes title: Int,
    @StringRes message: Int,
    tag: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.testTag(tag), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        Text(
            text = stringResource(title),
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(message),
            style = LearnRunTheme.typography.body,
            color = LearnRunTheme.colors.textSecondary,
        )
    }
}

/** 뒤로 키와 가입 진행 막대. 처리 중에는 뒤로 가지 않는다. */
@Composable
internal fun RowScope.SignupTopBar(
    state: SignupUiState,
    index: Int,
    onBack: () -> Unit,
) {
    LearnRunRoundIconButton(
        icon = DesignR.drawable.ic_lucide_chevron_left,
        contentDescription = stringResource(R.string.signup_back),
        onClick = { if (!state.busy) onBack() },
        modifier = Modifier.testTag(SignupTestTags.BACK),
    )
    LearnRunStepProgress(
        total = SIGNUP_STEP_COUNT,
        current = index,
        label = stringResource(R.string.signup_progress, index + 1, SIGNUP_STEP_COUNT),
        modifier = Modifier.weight(1f),
    )
}

@Composable
internal fun SignupNextButton(
    state: SignupUiState,
    onNext: () -> Unit,
    @StringRes text: Int = R.string.signup_next,
    tag: String = SignupTestTags.NEXT,
) {
    LearnRunKeycapButton(
        text = stringResource(text),
        onClick = onNext,
        enabled = !state.busy,
        modifier = Modifier.testTag(tag),
    )
}

@Composable
private fun FieldError(
    @StringRes text: Int,
    tag: String,
) {
    Text(
        text = stringResource(text),
        style = LearnRunTheme.typography.caption,
        color = LearnRunTheme.colors.cautionText,
        modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.xxs).testTag(tag),
    )
}

/** 가입 문제 안내와 처리 중 표시. 단계 내용 아래에 붙는다. */
@Composable
internal fun ColumnScope.SignupStatus(
    state: SignupUiState,
    onRetry: () -> Unit,
) {
    state.problem?.let { SignupProblemCard(it, onRetry = onRetry) }
    if (state.busy) {
        CircularProgressIndicator(
            color = LearnRunTheme.colors.primary.mid,
            modifier = Modifier.align(Alignment.CenterHorizontally).testTag(SignupTestTags.BUSY),
        )
    }
}

@Composable
private fun SignupProblemCard(
    problem: SignupProblem,
    onRetry: () -> Unit,
) {
    val message =
        when (problem) {
            SignupProblem.OFFLINE -> R.string.signup_problem_offline
            SignupProblem.SERVER_UNAVAILABLE -> R.string.signup_problem_server
            SignupProblem.NO_GOOGLE_ACCOUNT -> R.string.signup_problem_no_google_account
            SignupProblem.DELETION_PENDING -> R.string.signup_problem_deletion_pending
            SignupProblem.UNKNOWN -> R.string.signup_problem_unknown
        }
    LearnRunCard(Modifier.fillMaxWidth().testTag(SignupTestTags.PROBLEM)) {
        Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            Text(text = stringResource(message), style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.cautionText)
            // 삭제 대기 계정은 다시 해도 같은 결과라 재시도를 두지 않는다.
            if (problem != SignupProblem.DELETION_PENDING) {
                LearnRunTextLink(
                    text = stringResource(R.string.signup_retry),
                    onClick = onRetry,
                    modifier = Modifier.testTag(SignupTestTags.RETRY),
                )
            }
        }
    }
}

@Preview(name = "로그인", widthDp = 390, heightDp = 844)
@Composable
private fun SignupLoginPreview() {
    LearnRunTheme { SignupContent(SignupUiState(), SignupActions()) }
}

@Preview(name = "닉네임 · 길이 오류", widthDp = 390, heightDp = 844)
@Composable
private fun SignupNicknamePreview() {
    LearnRunTheme {
        SignupContent(SignupUiState(step = SignupStep.NICKNAME, nickname = "지", nicknameError = NicknameError.LENGTH), SignupActions())
    }
}

@Preview(name = "동의 · 필수만 체크", widthDp = 390, heightDp = 1100)
@Composable
private fun SignupConsentPreview() {
    LearnRunTheme {
        SignupContent(
            SignupUiState(
                step = SignupStep.CONSENT,
                documents =
                    listOf(
                        ConsentDocument(ConsentKind.AI_FEEDBACK, "v1", "AI 피드백 고지 본문", requiredForSignup = true),
                        ConsentDocument(ConsentKind.TRAINING, "v1", "학습 활용 고지 본문", requiredForSignup = false),
                    ),
                aiFeedbackAgreed = true,
            ),
            SignupActions(),
        )
    }
}
