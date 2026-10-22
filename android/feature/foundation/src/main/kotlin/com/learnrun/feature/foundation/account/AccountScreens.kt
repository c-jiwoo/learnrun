package com.learnrun.feature.foundation.account

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunAlertDialog
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunSheet
import com.learnrun.core.designsystem.component.diorama.SettingsKey
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.component.diorama.SettingsObject
import com.learnrun.core.designsystem.component.diorama.SettingsObjectKind
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.User
import com.learnrun.core.domain.port.UnsyncedPolicy
import com.learnrun.feature.foundation.R
import com.learnrun.core.designsystem.R as DesignR

object AccountTestTags {
    const val NICKNAME_FIELD = "account_nickname_field"
    const val NICKNAME_SAVE = "account_nickname_save"
    const val NICKNAME_SAVED = "account_nickname_saved"
    const val LOGOUT = "account_logout"
    const val UPLOAD_FIRST = "account_logout_upload_first"
    const val KEEP_LOCAL = "account_logout_keep_local"
    const val DELETE = "account_delete"
}

// 계정 삭제 확인은 두 단계다(FR-004).
private const val DELETION_STEPS = 2

/** 설정 > 닉네임 변경(FR-002). */
@Composable
fun NicknameChangeScreen(
    viewModel: AccountViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AccountPage(title = R.string.account_nickname_title, modifier = modifier) {
        LearnRunCard(Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.signup_nickname_label),
                style = LearnRunTheme.typography.title,
                color = LearnRunTheme.colors.textPrimary,
            )
            NicknameField(
                value = state.nickname,
                onValueChange = viewModel::onNicknameChange,
                isError = state.nicknameError != null,
                modifier = Modifier.padding(top = LearnRunTheme.spacing.md),
            )
            val (help, color, tag) =
                when {
                    state.nicknameError != null -> {
                        Triple(R.string.signup_nickname_error_length, LearnRunTheme.colors.cautionText, null)
                    }

                    state.nicknameSaved -> {
                        Triple(R.string.account_nickname_saved, LearnRunTheme.colors.successText, AccountTestTags.NICKNAME_SAVED)
                    }

                    else -> {
                        Triple(R.string.account_nickname_help, LearnRunTheme.colors.textSecondary, null)
                    }
                }
            Text(
                text = stringResource(help),
                style = LearnRunTheme.typography.caption,
                color = color,
                modifier =
                    Modifier
                        .padding(top = LearnRunTheme.spacing.sm)
                        .then(if (tag != null) Modifier.testTag(tag) else Modifier),
            )
        }
        LearnRunKeycapButton(
            text = stringResource(R.string.account_nickname_save),
            onClick = viewModel::saveNickname,
            enabled = !state.busy,
            modifier = Modifier.padding(top = LearnRunTheme.spacing.sm).testTag(AccountTestTags.NICKNAME_SAVE),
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
    AccountPage(
        title = R.string.account_logout_title,
        modifier = modifier,
        overlay = {
            when (state.logoutDialog) {
                LogoutDialog.CONFIRM -> {
                    AccountSheet(onDismiss = viewModel::dismissLogout) {
                        SettingsKey(
                            icon = DesignR.drawable.ic_lucide_log_out,
                            tone = SettingsKeyTone.SLATE,
                            size = LearnRunTheme.sizes.controlButton,
                        )
                        SheetTitle(R.string.account_logout_confirm_title, Modifier.padding(top = LearnRunTheme.spacing.lg))
                        SheetMessage(R.string.account_logout_message)
                        SheetButtons {
                            LearnRunKeycapButton(
                                text = stringResource(R.string.account_logout_button),
                                onClick = { viewModel.logout(UnsyncedPolicy.UPLOAD_FIRST) },
                            )
                            LearnRunKeycapButton(
                                text = stringResource(R.string.account_cancel),
                                onClick = viewModel::dismissLogout,
                                style = LearnRunKeycapStyle.SECONDARY,
                            )
                        }
                    }
                }

                LogoutDialog.UNSYNCED -> {
                    LogoutChoiceSheet(
                        title = R.string.account_logout_unsynced_title,
                        message = R.string.account_logout_unsynced_message,
                        uploadText = R.string.account_logout_upload_first,
                        viewModel = viewModel,
                    )
                }

                LogoutDialog.UPLOAD_FAILED -> {
                    LogoutChoiceSheet(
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
        },
    ) {
        LearnRunCard(Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.account_logout_message),
                style = LearnRunTheme.typography.body,
                color = LearnRunTheme.colors.textStrong,
            )
        }
        LearnRunKeycapButton(
            text = stringResource(R.string.account_logout_button),
            onClick = viewModel::requestLogout,
            enabled = !state.busy,
            leadingIcon = DesignR.drawable.ic_lucide_log_out,
            modifier = Modifier.padding(top = LearnRunTheme.spacing.sm).testTag(AccountTestTags.LOGOUT),
        )
    }
}

/** 설정 > 계정 삭제(FR-004). 두 번 확인한 뒤에만 서버에 확정한다. */
@Composable
fun AccountDeletionScreen(
    viewModel: AccountViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AccountPage(
        title = R.string.account_delete_title,
        modifier = modifier,
        overlay = {
            when (state.deletionStep) {
                DeletionStep.FIRST_CONFIRM -> {
                    AccountSheet(onDismiss = viewModel::dismissDeletion) {
                        DeletionStepLabel(step = 1)
                        SheetTitle(R.string.account_delete_first_title, Modifier.padding(top = LearnRunTheme.spacing.sm))
                        SheetMessage(R.string.account_delete_first_message)
                        SheetButtons {
                            LearnRunKeycapButton(
                                text = stringResource(R.string.account_delete_continue),
                                onClick = viewModel::confirmDeletionFirst,
                                style = LearnRunKeycapStyle.SECONDARY,
                            )
                            LearnRunKeycapButton(
                                text = stringResource(R.string.account_cancel),
                                onClick = viewModel::dismissDeletion,
                            )
                        }
                    }
                }

                DeletionStep.FINAL_CONFIRM -> {
                    AccountSheet(onDismiss = viewModel::dismissDeletion) {
                        SettingsObject(
                            kind = SettingsObjectKind.Trash,
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                        )
                        DeletionStepLabel(step = 2)
                        SheetTitle(R.string.account_delete_final_title, Modifier.padding(top = LearnRunTheme.spacing.sm))
                        SheetMessage(R.string.account_delete_final_message)
                        SheetButtons {
                            LearnRunKeycapButton(
                                text = stringResource(R.string.account_delete_confirm),
                                onClick = viewModel::confirmDeletionFinal,
                                style = LearnRunKeycapStyle.DANGER,
                            )
                            LearnRunKeycapButton(
                                text = stringResource(R.string.account_cancel),
                                onClick = viewModel::dismissDeletion,
                                style = LearnRunKeycapStyle.SECONDARY,
                            )
                        }
                    }
                }

                null -> {
                    Unit
                }
            }
        },
    ) {
        LearnRunCard(Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.account_delete_message),
                style = LearnRunTheme.typography.body,
                color = LearnRunTheme.colors.textStrong,
            )
        }
        LearnRunKeycapButton(
            text = stringResource(R.string.account_delete_button),
            onClick = viewModel::startDeletion,
            enabled = !state.busy,
            style = LearnRunKeycapStyle.DANGER,
            leadingIcon = DesignR.drawable.ic_lucide_trash,
            modifier = Modifier.padding(top = LearnRunTheme.spacing.sm).testTag(AccountTestTags.DELETE),
        )
    }
    ProblemDialog(state.problem, onDismiss = viewModel::dismissProblem)
}

@Composable
private fun LogoutChoiceSheet(
    @StringRes title: Int,
    @StringRes message: Int,
    @StringRes uploadText: Int,
    viewModel: AccountViewModel,
) {
    AccountSheet(onDismiss = viewModel::dismissLogout) {
        SettingsKey(
            icon = DesignR.drawable.ic_lucide_log_out,
            tone = SettingsKeyTone.SLATE,
            size = LearnRunTheme.sizes.controlButton,
        )
        SheetTitle(title, Modifier.padding(top = LearnRunTheme.spacing.lg))
        SheetMessage(message)
        SheetButtons {
            LearnRunKeycapButton(
                text = stringResource(uploadText),
                onClick = { viewModel.logout(UnsyncedPolicy.UPLOAD_FIRST) },
                modifier = Modifier.testTag(AccountTestTags.UPLOAD_FIRST),
            )
            LearnRunKeycapButton(
                text = stringResource(R.string.account_logout_keep_local),
                onClick = { viewModel.logout(UnsyncedPolicy.KEEP_LOCAL) },
                style = LearnRunKeycapStyle.SECONDARY,
                modifier = Modifier.testTag(AccountTestTags.KEEP_LOCAL),
            )
            LearnRunKeycapButton(
                text = stringResource(R.string.account_cancel),
                onClick = viewModel::dismissLogout,
                style = LearnRunKeycapStyle.SECONDARY,
            )
        }
    }
}

/** 화면 맨 위에 올리는 확인 시트. 뒤로 가기와 어둠막 누르기는 [onDismiss]로 닫는다. */
@Composable
private fun AccountSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onDismiss)
    LearnRunSheet(onDismissRequest = onDismiss, content = content)
}

@Composable
private fun DeletionStepLabel(step: Int) {
    Text(
        text = stringResource(R.string.account_delete_step, step, DELETION_STEPS),
        style = LearnRunTheme.typography.labelSmall,
        color = LearnRunTheme.colors.cautionText,
    )
}

@Composable
private fun SheetTitle(
    @StringRes title: Int,
    modifier: Modifier = Modifier,
) {
    Text(
        text = stringResource(title),
        style = LearnRunTheme.typography.headline,
        color = LearnRunTheme.colors.textPrimary,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
private fun SheetMessage(
    @StringRes message: Int,
) {
    Text(
        text = stringResource(message),
        style = LearnRunTheme.typography.body,
        color = LearnRunTheme.colors.textStrong,
        modifier = Modifier.padding(top = LearnRunTheme.spacing.sm),
    )
}

@Composable
private fun SheetButtons(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = LearnRunTheme.spacing.xl),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        content = content,
    )
}

/** 원본 `.fld`. 오목한 회색 칸에 글자를 쓰고 오른쪽에 글자 수를 보인다. */
@Composable
private fun NicknameField(
    value: String,
    onValueChange: (String) -> Unit,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.field
    val errorText = stringResource(R.string.signup_nickname_error_length)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = LearnRunTheme.typography.title.copy(color = colors.textPrimary),
        cursorBrush = SolidColor(colors.primaryText),
        modifier =
            modifier
                .fillMaxWidth()
                .testTag(AccountTestTags.NICKNAME_FIELD)
                .semantics { if (isError) error(errorText) },
        decorationBox = { innerTextField ->
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = LearnRunTheme.sizes.field)
                        .clip(shape)
                        .background(if (isError) colors.warningBackground else colors.field)
                        .padding(horizontal = spacing.lg),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) { innerTextField() }
                Text(
                    text =
                        stringResource(
                            R.string.account_nickname_count,
                            value.codePointCount(0, value.length),
                            User.NICKNAME_LENGTH.last,
                        ),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                )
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

/** 계정 화면 공통 틀. 제목 아래 [content]를 쌓고, 확인 시트([overlay])는 그 위 레이어에 둔다. */
@Composable
private fun AccountPage(
    @StringRes title: Int,
    modifier: Modifier = Modifier,
    overlay: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    Box(modifier.fillMaxSize()) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.screenHorizontal)
                    .padding(top = spacing.xl, bottom = spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(spacing.section),
        ) {
            Text(
                text = stringResource(title),
                style = LearnRunTheme.typography.headline,
                color = LearnRunTheme.colors.textPrimary,
                modifier = Modifier.padding(horizontal = spacing.xs).semantics { heading() },
            )
            content()
        }
        overlay()
    }
}
