package com.learnrun.feature.friends.add

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunTextField
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.input.InputFilters
import com.learnrun.feature.friends.R
import com.learnrun.feature.friends.resolve

object AddFriendTestTags {
    const val RESULT = "add_friend_result"
    const val SEND = "add_friend_send"
}

/** 친구 추가 route(T037). 링크로 들어오면 코드가 채워져 있다. */
@Composable
fun AddFriendRoute(
    viewModel: AddFriendViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AddFriendScreen(
        state = state,
        onInputChange = viewModel::onInputChange,
        onSend = viewModel::send,
        onBack = onBack,
        modifier = modifier,
    )
}

/** 8자 코드 입력(자동 대문자)과 결과 문구(research R8). */
@Composable
fun AddFriendScreen(
    state: AddFriendState,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        LearnRunTopBar(title = stringResource(R.string.friends_add_title), onBack = onBack)
        Column(
            modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        ) {
            LearnRunTextField(
                value = state.input,
                onValueChange = onInputChange,
                label = stringResource(R.string.friends_add_code_label),
                placeholder = stringResource(R.string.friends_add_code_placeholder),
                errorText = state.result?.takeIf { !state.succeeded }?.resolve(),
                enabled = !state.sending,
                inputFilter = InputFilters.friendCode,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
            )
            if (state.succeeded && state.result != null) {
                Text(
                    text = state.result.resolve(),
                    modifier = Modifier.testTag(AddFriendTestTags.RESULT),
                    style = LearnRunTheme.typography.body,
                    color = LearnRunTheme.colors.textPrimary,
                )
            }
            LearnRunPrimaryButton(
                text = stringResource(R.string.friends_add_send),
                onClick = onSend,
                modifier = Modifier.fillMaxWidth().testTag(AddFriendTestTags.SEND),
                enabled = state.canSend,
            )
        }
    }
}
