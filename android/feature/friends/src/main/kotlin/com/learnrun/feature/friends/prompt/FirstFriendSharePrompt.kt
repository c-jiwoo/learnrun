package com.learnrun.feature.friends.prompt

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunConfirmDialog
import com.learnrun.core.domain.friends.FriendPhrases
import com.learnrun.feature.friends.R

/**
 * 첫 친구가 생겼을 때 한 번 묻는 "달리기를 끝내면 친구에게 알릴까요?"(T059, research R9). 질문 문구는 001 코치 규칙 검사를 받는
 * [FriendPhrases.SHARE_PROMPT]다. 바깥을 눌러 닫으면 답하지 않은 것으로 보고 다음에 다시 묻는다.
 */
@Composable
fun FirstFriendSharePrompt(
    onAnswer: (share: Boolean) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LearnRunConfirmDialog(
        title = stringResource(R.string.friends_share_prompt_title),
        message = FriendPhrases.screenText(FriendPhrases.SHARE_PROMPT),
        confirmText = stringResource(R.string.friends_share_prompt_confirm),
        dismissText = stringResource(R.string.friends_share_prompt_dismiss),
        onConfirm = { onAnswer(true) },
        onDismiss = { onAnswer(false) },
        onDismissRequest = onDismissRequest,
        modifier = modifier.testTag(FIRST_FRIEND_PROMPT_TAG),
    )
}

const val FIRST_FRIEND_PROMPT_TAG = "friends_share_prompt"
