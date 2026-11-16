package com.learnrun.feature.foundation.signup

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceChip
import com.learnrun.core.designsystem.component.LearnRunIconTile
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunNumberWheelModalSheet
import com.learnrun.core.designsystem.component.LearnRunPickerField
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunStepProgress
import com.learnrun.core.designsystem.component.LearnRunTextField
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.CrowdLoginScaffold
import com.learnrun.core.designsystem.component.diorama.FirstRunScaffold
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.theme.IconTileColors
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.input.InputFilters
import com.learnrun.core.domain.model.Sex
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.feature.foundation.R
import com.learnrun.core.designsystem.R as DesignR

object SignupTestTags {
    const val LOGIN = "signup_login"
    const val GOOGLE_BUTTON = "signup_google"
    const val NICKNAME = "signup_nickname"
    const val NICKNAME_FIELD = "signup_nickname_field"
    const val NICKNAME_ERROR = "signup_nickname_error"
    const val NICKNAME_STATUS = "signup_nickname_status"
    const val BIRTH_DATE = "signup_birth_date"
    const val BIRTH_DATE_FIELD = "signup_birth_date_field"
    const val BIRTH_DATE_ERROR = "signup_birth_date_error"
    const val WEIGHT_FIELD = "signup_weight_field"
    const val WEIGHT_ERROR = "signup_weight_error"
    const val HEIGHT_FIELD = "signup_height_field"
    const val HEIGHT_ERROR = "signup_height_error"
    const val NEXT = "signup_next"
    const val BACK = "signup_back"
    const val PROBLEM = "signup_problem"
    const val RETRY = "signup_retry"
    const val BUSY = "signup_busy"

    fun sex(sex: Sex) = "signup_sex_${sex.name}"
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
    val onNicknameCharsRejected: () -> Unit = {},
    val submitNickname: () -> Unit = {},
    val onBirthDateChange: (String) -> Unit = {},
    val submitBirthDate: () -> Unit = {},
    val onWeightChange: (String) -> Unit = {},
    val onHeightChange: (String) -> Unit = {},
    val onSexChange: (Sex) -> Unit = {},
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
        onNicknameCharsRejected = ::onNicknameCharsRejected,
        submitNickname = ::submitNickname,
        onBirthDateChange = ::onBirthDateChange,
        submitBirthDate = ::submitBirthDate,
        onWeightChange = ::onWeightChange,
        onHeightChange = ::onHeightChange,
        onSexChange = ::onSexChange,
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
    // 로그인 다음 단계는 시스템 뒤로가기도 화면 안 뒤로 키처럼 앞 단계로 간다(019 FR-010). 로그인 단계는 앱 첫 화면이라 그대로 앱을 닫는다.
    BackHandler(enabled = state.step != SignupStep.LOGIN) { if (!state.busy) actions.back() }
    when (state.step) {
        SignupStep.LOGIN -> LoginStep(state, actions, modifier)
        SignupStep.NICKNAME -> NicknameStep(state, actions, modifier)
        SignupStep.BIRTH_DATE -> BirthDateStep(state, actions, modifier)
        SignupStep.CONSENT -> SignupConsentStep(state, actions, modifier)
    }
}

/** 로그인: 지형 카드가 넘어가는 배경 아래에 영문 서비스 이름, Google 키, 가입 나이 안내만 둔다. */
@Composable
private fun LoginStep(
    state: SignupUiState,
    actions: SignupActions,
    modifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    CrowdLoginScaffold(
        modifier = modifier,
        sceneDescription = stringResource(R.string.signup_login_scene),
        logoDescription = stringResource(R.string.signup_login_logo),
    ) {
        Column(modifier = Modifier.testTag(SignupTestTags.LOGIN), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            val learn = stringResource(R.string.signup_login_brand_learn)
            val run = stringResource(R.string.signup_login_brand_run)
            Text(
                text =
                    buildAnnotatedString {
                        append(learn)
                        append(' ')
                        withStyle(SpanStyle(color = colors.primary.start)) { append(run) }
                    },
                style = LearnRunTheme.typography.brand,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = spacing.sm).semantics { heading() },
            )
            LearnRunKeycapButton(
                text = stringResource(R.string.signup_login_google),
                onClick = actions.signInWithGoogle,
                style = LearnRunKeycapStyle.SECONDARY,
                enabled = !state.busy,
                modifier = Modifier.testTag(SignupTestTags.GOOGLE_BUTTON),
            )
            Text(
                text = stringResource(R.string.signup_login_age),
                style = LearnRunTheme.typography.caption,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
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
    val spacing = LearnRunTheme.spacing
    val focus = remember { FocusRequester() }
    // 입력 하나뿐인 단계라 들어오면 바로 입력 칸에 초점을 둔다.
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    FirstRunScaffold(
        scene = FirstRunScene.NICKNAME,
        modifier = modifier,
        signText = state.nickname,
        topBar = { SignupTopBar(state, index = 0, onBack = actions.back) },
        bottomBar = { SignupNextButton(state, onNext = actions.submitNickname) },
    ) {
        LearnRunCard(
            Modifier.fillMaxWidth().enterUp(),
            contentPadding = PaddingValues(start = spacing.xl, end = spacing.xl, top = spacing.xl, bottom = spacing.lg),
        ) {
            StepHeader(
                R.string.signup_nickname_title,
                R.string.signup_nickname_message,
                tag = SignupTestTags.NICKNAME,
                eyebrow = R.string.signup_nickname_eyebrow,
            )
            Spacer(Modifier.height(spacing.xl))
            val filter = remember(actions) { nicknameFilter(actions.onNicknameCharsRejected) }
            LearnRunTextField(
                value = state.nickname,
                onValueChange = actions.onNicknameChange,
                label = stringResource(R.string.signup_nickname_label),
                isError = state.nicknameError != null || state.nicknameCheck == NicknameCheck.TAKEN,
                maxLength = InputFilters.NICKNAME_MAX_LENGTH,
                inputFilter = filter,
                showCounter = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(SignupTestTags.NICKNAME_FIELD),
            )
            Spacer(Modifier.height(spacing.sm))
            NicknameLineText(
                nicknameLine(
                    error = state.nicknameError,
                    check = state.nicknameCheck,
                    charsetHint = state.nicknameCharsetHint,
                    help = R.string.signup_nickname_help,
                    errorTag = SignupTestTags.NICKNAME_ERROR,
                    statusTag = SignupTestTags.NICKNAME_STATUS,
                ),
                modifier = Modifier.padding(horizontal = spacing.xxs),
            )
        }
        SignupStatus(state, onRetry = actions.retry)
    }
}

/** 생년월일 단계. 만 14세 미만이면 다음으로 넘어가지 않는다(FR-005). */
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
                        inputFilter = BIRTH_DATE_FILTER,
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
        BodyCard(state, actions)
        SignupStatus(state, onRetry = actions.retry)
    }
}

/** 생년월일 아래 신체 정보 카드(FR-005a). 체중·신장·성별 모두 비워 둘 수 있다. */
@Composable
private fun BodyCard(
    state: SignupUiState,
    actions: SignupActions,
) {
    val spacing = LearnRunTheme.spacing
    // 키·몸무게는 직접 치지 않고 휠로만 고른다(019 FR-004). 스크롤 화면 안이라 창 위에 띄우는 시트를 쓴다.
    var picking by rememberSaveable { mutableStateOf<BodyWheel?>(null) }
    picking?.let { wheel ->
        BodyWheelSheet(
            wheel = wheel,
            current = if (wheel == BodyWheel.WEIGHT) state.weightKg else state.heightCm,
            onConfirm = { value ->
                val text = formatBodyNumber(value)
                if (wheel == BodyWheel.WEIGHT) actions.onWeightChange(text) else actions.onHeightChange(text)
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
    LearnRunCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.lg)) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                Text(
                    text = stringResource(R.string.signup_body_title),
                    style = LearnRunTheme.typography.title,
                    color = LearnRunTheme.colors.textPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.signup_body_message),
                    style = LearnRunTheme.typography.caption,
                    color = LearnRunTheme.colors.textSecondary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                BodyField(
                    value = state.weightKg,
                    onClick = { picking = BodyWheel.WEIGHT },
                    label = R.string.signup_body_weight,
                    isError = BodyError.WEIGHT in state.bodyErrors,
                    tag = SignupTestTags.WEIGHT_FIELD,
                    modifier = Modifier.weight(1f),
                )
                BodyField(
                    value = state.heightCm,
                    onClick = { picking = BodyWheel.HEIGHT },
                    label = R.string.signup_body_height,
                    isError = BodyError.HEIGHT in state.bodyErrors,
                    tag = SignupTestTags.HEIGHT_FIELD,
                    modifier = Modifier.weight(1f),
                )
            }
            if (BodyError.WEIGHT in state.bodyErrors) FieldError(R.string.signup_body_weight_error, tag = SignupTestTags.WEIGHT_ERROR)
            if (BodyError.HEIGHT in state.bodyErrors) FieldError(R.string.signup_body_height_error, tag = SignupTestTags.HEIGHT_ERROR)
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text(
                    text = stringResource(R.string.signup_body_sex),
                    style = LearnRunTheme.typography.label,
                    color = LearnRunTheme.colors.textPrimary,
                )
                Row(modifier = Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    SEX_OPTIONS.forEach { (sex, label) ->
                        LearnRunChoiceChip(
                            text = stringResource(label),
                            selected = state.sex == sex,
                            onClick = { actions.onSexChange(sex) },
                            modifier = Modifier.weight(1f).testTag(SignupTestTags.sex(sex)),
                        )
                    }
                }
            }
        }
    }
}

/** 휠로 고르는 신체 정보 칸. 고른 값이 없으면 "선택 안 함"을 흐리게 보인다. */
@Composable
private fun BodyField(
    value: String,
    onClick: () -> Unit,
    @StringRes label: Int,
    isError: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
) {
    LearnRunPickerField(
        value = value,
        onClick = onClick,
        label = stringResource(label),
        placeholder = stringResource(R.string.signup_body_unset),
        isError = isError,
        modifier = modifier,
        fieldModifier = Modifier.testTag(tag),
    )
}

/** 휠로 고르는 신체 정보. 범위는 001 FR-005a와 같고, 값이 없을 때 휠이 서는 자리는 019 spec 가정(키 170.0, 몸무게 65.0)이다. */
internal enum class BodyWheel(
    @StringRes val title: Int,
    @StringRes val unit: Int,
    val min: Double,
    val max: Double,
    val start: Double,
) {
    WEIGHT(R.string.signup_body_weight_title, R.string.signup_body_weight_unit, 30.0, 200.0, 65.0),
    HEIGHT(R.string.signup_body_height_title, R.string.signup_body_height_unit, 100.0, 250.0, 170.0),
}

/** 가입·프로필이 같이 쓰는 키·몸무게 휠 시트. [current]가 비었거나 숫자가 아니면 [BodyWheel.start]에서 시작한다. */
@Composable
internal fun BodyWheelSheet(
    wheel: BodyWheel,
    current: String,
    onConfirm: (Double) -> Unit,
    onDismiss: () -> Unit,
) {
    LearnRunNumberWheelModalSheet(
        title = stringResource(wheel.title),
        value = current.toDoubleOrNull() ?: wheel.start,
        min = wheel.min,
        max = wheel.max,
        unit = stringResource(wheel.unit),
        onConfirm = onConfirm,
        onDismissRequest = onDismiss,
    )
}

private val SEX_OPTIONS =
    listOf(
        Sex.MALE to R.string.signup_body_sex_male,
        Sex.FEMALE to R.string.signup_body_sex_female,
        Sex.UNSPECIFIED to R.string.signup_body_sex_unspecified,
    )

/** 카드 안 단계 제목(Jua)과 설명. [tag]는 단계가 보이는지 확인하는 test tag다. */
@Composable
internal fun StepHeader(
    @StringRes title: Int,
    @StringRes message: Int,
    tag: String,
    modifier: Modifier = Modifier,
    @StringRes eyebrow: Int? = null,
) {
    Column(modifier = modifier.testTag(tag), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        if (eyebrow != null) {
            Text(
                text = stringResource(eyebrow),
                style = LearnRunTheme.typography.labelSmall,
                color = LearnRunTheme.colors.textSecondary,
            )
        }
        Text(
            text = stringResource(title),
            style = LearnRunTheme.typography.headlineLarge,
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
    // 로그인 화면은 디오라마 아래 카드 밑에 붙어 첫 화면 밖에 걸릴 수 있다. 안내가 생기면 보이는 곳으로 끌어온다.
    val bringIntoView = remember { BringIntoViewRequester() }
    LaunchedEffect(problem) { bringIntoView.bringIntoView() }
    LearnRunCard(Modifier.fillMaxWidth().bringIntoViewRequester(bringIntoView).testTag(SignupTestTags.PROBLEM)) {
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

@Preview(name = "로그인 · Google 계정 없음", widthDp = 390, heightDp = 844)
@Composable
private fun SignupLoginNoAccountPreview() {
    LearnRunTheme { SignupContent(SignupUiState(problem = SignupProblem.NO_GOOGLE_ACCOUNT), SignupActions()) }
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

private val BIRTH_DATE_FILTER = InputFilters.digits(8)
