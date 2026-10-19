package com.learnrun.feature.foundation.account

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunAlertDialog
import com.learnrun.core.designsystem.component.LearnRunConfirmDialog
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.domain.port.UnsyncedPolicy
import com.learnrun.feature.foundation.R

object AccountTestTags {
    const val NICKNAME_FIELD = "account_nickname_field"
    const val NICKNAME_SAVE = "account_nickname_save"
    const val NICKNAME_SAVED = "account_nickname_saved"
    const val LOGOUT = "account_logout"
    const val UPLOAD_FIRST = "account_logout_upload_first"
    const val KEEP_LOCAL = "account_logout_keep_local"
    const val DELETE = "account_delete"
}

/** 설정 > 닉네임 변경(FR-002). */
@Composable
fun NicknameChangeScreen(
    viewModel: AccountViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AccountPage(title = R.string.account_nickname_title, modifier = modifier) {
        OutlinedTextField(
            value = state.nickname,
            onValueChange = viewModel::onNicknameChange,
            singleLine = true,
            isError = state.nicknameError != null,
            supportingText =
                when {
                    state.nicknameError != null -> {
                        { Text(stringResource(R.string.signup_nickname_error_length)) }
                    }

                    state.nicknameSaved -> {
                        {
                            Text(
                                stringResource(R.string.account_nickname_saved),
                                modifier = Modifier.testTag(AccountTestTags.NICKNAME_SAVED),
                            )
                        }
                    }

                    else -> {
                        null
                    }
                },
            label = { Text(stringResource(R.string.signup_nickname_label)) },
            modifier = Modifier.fillMaxWidth().testTag(AccountTestTags.NICKNAME_FIELD),
        )
        LearnRunPrimaryButton(
            text = stringResource(R.string.account_nickname_save),
            onClick = viewModel::saveNickname,
            enabled = !state.busy,
            modifier = Modifier.testTag(AccountTestTags.NICKNAME_SAVE),
        )
    }
    ProblemDialog(state.problem.takeIf { state.logoutDialog == null }, onDismiss = viewModel::dismissProblem)
}

/** 설정 > 로그아웃(FR-004). 미반영 기록이 있으면 올릴지 기기에 둘지 고르게 한다(spec Edge Cases). */
@Composable
fun LogoutScreen(
    viewModel: AccountViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AccountPage(title = R.string.account_logout_title, modifier = modifier) {
        Text(text = stringResource(R.string.account_logout_message), style = MaterialTheme.typography.bodyLarge)
        LearnRunPrimaryButton(
            text = stringResource(R.string.account_logout_button),
            onClick = viewModel::requestLogout,
            enabled = !state.busy,
            modifier = Modifier.testTag(AccountTestTags.LOGOUT),
        )
    }
    when (state.logoutDialog) {
        LogoutDialog.CONFIRM -> {
            LearnRunConfirmDialog(
                title = stringResource(R.string.account_logout_confirm_title),
                message = stringResource(R.string.account_logout_message),
                confirmText = stringResource(R.string.account_logout_button),
                dismissText = stringResource(R.string.account_cancel),
                onConfirm = { viewModel.logout(UnsyncedPolicy.UPLOAD_FIRST) },
                onDismiss = viewModel::dismissLogout,
            )
        }

        LogoutDialog.UNSYNCED -> {
            LogoutChoiceDialog(
                title = R.string.account_logout_unsynced_title,
                message = R.string.account_logout_unsynced_message,
                uploadText = R.string.account_logout_upload_first,
                viewModel = viewModel,
            )
        }

        LogoutDialog.UPLOAD_FAILED -> {
            LogoutChoiceDialog(
                title = R.string.account_logout_upload_failed_title,
                message = R.string.account_logout_upload_failed_message,
                uploadText = R.string.signup_retry,
                viewModel = viewModel,
            )
        }

        null -> {
            Unit
        }
    }
}

/** 설정 > 계정 삭제(FR-004). 두 번 확인한 뒤에만 서버에 확정한다. */
@Composable
fun AccountDeletionScreen(
    viewModel: AccountViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AccountPage(title = R.string.account_delete_title, modifier = modifier) {
        Text(text = stringResource(R.string.account_delete_message), style = MaterialTheme.typography.bodyLarge)
        LearnRunPrimaryButton(
            text = stringResource(R.string.account_delete_button),
            onClick = viewModel::startDeletion,
            enabled = !state.busy,
            modifier = Modifier.testTag(AccountTestTags.DELETE),
        )
    }
    when (state.deletionStep) {
        DeletionStep.FIRST_CONFIRM -> {
            LearnRunConfirmDialog(
                title = stringResource(R.string.account_delete_first_title),
                message = stringResource(R.string.account_delete_first_message),
                confirmText = stringResource(R.string.account_delete_continue),
                dismissText = stringResource(R.string.account_cancel),
                onConfirm = viewModel::confirmDeletionFirst,
                onDismiss = viewModel::dismissDeletion,
            )
        }

        DeletionStep.FINAL_CONFIRM -> {
            LearnRunConfirmDialog(
                title = stringResource(R.string.account_delete_final_title),
                message = stringResource(R.string.account_delete_final_message),
                confirmText = stringResource(R.string.account_delete_confirm),
                dismissText = stringResource(R.string.account_cancel),
                onConfirm = viewModel::confirmDeletionFinal,
                onDismiss = viewModel::dismissDeletion,
                destructive = true,
            )
        }

        null -> {
            Unit
        }
    }
    ProblemDialog(state.problem, onDismiss = viewModel::dismissProblem)
}

@Composable
private fun LogoutChoiceDialog(
    @StringRes title: Int,
    @StringRes message: Int,
    @StringRes uploadText: Int,
    viewModel: AccountViewModel,
) {
    AlertDialog(
        onDismissRequest = viewModel::dismissLogout,
        title = { Text(text = stringResource(title)) },
        text = { Text(text = stringResource(message)) },
        confirmButton = {
            Column {
                TextButton(
                    onClick = { viewModel.logout(UnsyncedPolicy.UPLOAD_FIRST) },
                    modifier = Modifier.testTag(AccountTestTags.UPLOAD_FIRST),
                ) { Text(text = stringResource(uploadText)) }
                TextButton(
                    onClick = { viewModel.logout(UnsyncedPolicy.KEEP_LOCAL) },
                    modifier = Modifier.testTag(AccountTestTags.KEEP_LOCAL),
                ) { Text(text = stringResource(R.string.account_logout_keep_local)) }
                TextButton(onClick = viewModel::dismissLogout) { Text(text = stringResource(R.string.account_cancel)) }
            }
        },
    )
}

@Composable
private fun ProblemDialog(
    problem: AccountProblem?,
    onDismiss: () -> Unit,
) {
    val message =
        when (problem ?: return) {
            AccountProblem.OFFLINE -> R.string.account_problem_offline
            AccountProblem.SERVER_UNAVAILABLE -> R.string.account_problem_server
            AccountProblem.UNKNOWN -> R.string.account_problem_unknown
        }
    LearnRunAlertDialog(
        title = stringResource(R.string.account_problem_title),
        message = stringResource(message),
        confirmText = stringResource(R.string.account_ok),
        onConfirm = onDismiss,
    )
}

@Composable
private fun AccountPage(
    @StringRes title: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(text = stringResource(title), style = MaterialTheme.typography.headlineSmall)
        content()
    }
}
