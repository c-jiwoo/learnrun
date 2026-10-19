package com.learnrun.feature.foundation.signup

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.feature.foundation.R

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
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when (state.step) {
            SignupStep.LOGIN -> LoginStep(state, onGoogle = viewModel::signInWithGoogle)
            SignupStep.NICKNAME -> NicknameStep(state, viewModel)
            SignupStep.BIRTH_DATE -> BirthDateStep(state, viewModel)
            SignupStep.CONSENT -> SignupConsentStep(state, viewModel)
        }
        state.problem?.let { SignupProblemCard(it, onRetry = viewModel::retry) }
        if (state.busy) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally).testTag(SignupTestTags.BUSY))
        }
    }
}

@Composable
private fun LoginStep(
    state: SignupUiState,
    onGoogle: () -> Unit,
) {
    StepHeader(R.string.signup_login_title, R.string.signup_login_message, tag = SignupTestTags.LOGIN)
    LearnRunPrimaryButton(
        text = stringResource(R.string.signup_login_google),
        onClick = onGoogle,
        enabled = !state.busy,
        modifier = Modifier.testTag(SignupTestTags.GOOGLE_BUTTON),
    )
}

@Composable
private fun NicknameStep(
    state: SignupUiState,
    viewModel: SignupViewModel,
) {
    StepHeader(R.string.signup_nickname_title, R.string.signup_nickname_message, tag = SignupTestTags.NICKNAME)
    OutlinedTextField(
        value = state.nickname,
        onValueChange = viewModel::onNicknameChange,
        label = { Text(stringResource(R.string.signup_nickname_label)) },
        singleLine = true,
        isError = state.nicknameError != null,
        supportingText =
            state.nicknameError?.let {
                { Text(stringResource(R.string.signup_nickname_error_length), modifier = Modifier.testTag(SignupTestTags.NICKNAME_ERROR)) }
            },
        modifier = Modifier.fillMaxWidth().testTag(SignupTestTags.NICKNAME_FIELD),
    )
    StepButtons(state, onNext = viewModel::submitNickname, onBack = viewModel::back)
}

@Composable
private fun BirthDateStep(
    state: SignupUiState,
    viewModel: SignupViewModel,
) {
    StepHeader(R.string.signup_birth_title, R.string.signup_birth_message, tag = SignupTestTags.BIRTH_DATE)
    OutlinedTextField(
        value = state.birthDate,
        onValueChange = viewModel::onBirthDateChange,
        label = { Text(stringResource(R.string.signup_birth_label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = state.birthDateError != null,
        supportingText =
            state.birthDateError?.let { error ->
                {
                    val text =
                        when (error) {
                            BirthDateError.INVALID -> R.string.signup_birth_error_invalid
                            BirthDateError.UNDER_AGE -> R.string.signup_birth_error_under_age
                        }
                    Text(stringResource(text), modifier = Modifier.testTag(SignupTestTags.BIRTH_DATE_ERROR))
                }
            },
        modifier = Modifier.fillMaxWidth().testTag(SignupTestTags.BIRTH_DATE_FIELD),
    )
    StepButtons(state, onNext = viewModel::submitBirthDate, onBack = viewModel::back)
}

@Composable
internal fun StepHeader(
    @StringRes title: Int,
    @StringRes message: Int,
    tag: String,
) {
    Column(modifier = Modifier.testTag(tag), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = stringResource(title), style = MaterialTheme.typography.headlineSmall)
        Text(
            text = stringResource(message),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun StepButtons(
    state: SignupUiState,
    onNext: () -> Unit,
    onBack: () -> Unit,
    @StringRes nextText: Int = R.string.signup_next,
    nextTag: String = SignupTestTags.NEXT,
) {
    LearnRunPrimaryButton(
        text = stringResource(nextText),
        onClick = onNext,
        enabled = !state.busy,
        modifier = Modifier.testTag(nextTag),
    )
    LearnRunSecondaryButton(
        text = stringResource(R.string.signup_back),
        onClick = onBack,
        enabled = !state.busy,
        modifier = Modifier.testTag(SignupTestTags.BACK),
    )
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
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().testTag(SignupTestTags.PROBLEM),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = stringResource(message), color = MaterialTheme.colorScheme.onErrorContainer)
            // 삭제 대기 계정은 다시 해도 같은 결과라 재시도를 두지 않는다.
            if (problem != SignupProblem.DELETION_PENDING) {
                LearnRunTextButton(
                    text = stringResource(R.string.signup_retry),
                    onClick = onRetry,
                    modifier = Modifier.testTag(SignupTestTags.RETRY),
                )
            }
        }
    }
}
