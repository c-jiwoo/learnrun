package com.learnrun.feature.friends.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunConfirmDialog
import com.learnrun.core.designsystem.component.LearnRunEmptyState
import com.learnrun.core.designsystem.component.LearnRunListRow
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.friends.Friend
import com.learnrun.core.domain.friends.FriendCode
import com.learnrun.core.domain.friends.FriendRequestItem
import com.learnrun.core.domain.friends.FriendsHome
import com.learnrun.core.domain.model.Id
import com.learnrun.feature.friends.R
import com.learnrun.feature.friends.prompt.FirstFriendSharePrompt
import com.learnrun.feature.friends.text

object FriendsHomeTestTags {
    const val SCREEN = "friends_home"
    const val CODE = "friends_home_code"
    const val COUNT = "friends_home_count"
}

/** 친구 탭 route. app 모듈이 hiltViewModel로 [viewModel]을 넘긴다. 들어올 때 서버에서 다시 받는다. */
@Composable
fun FriendsHomeRoute(
    viewModel: FriendsHomeViewModel,
    onAddFriend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val home by viewModel.home.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val sharePrompt by viewModel.sharePrompt.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(viewModel) { viewModel.refresh() }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { Toast.makeText(context, context.text(it), Toast.LENGTH_SHORT).show() }
    }
    FriendsHomeScreen(
        home = home,
        refreshing = refreshing,
        onRefresh = viewModel::refresh,
        onCopyCode = { code -> context.copyCode(code) },
        onShareLink = { code -> context.shareLink(code) },
        onAddFriend = onAddFriend,
        onAccept = viewModel::accept,
        onReject = viewModel::reject,
        onBlock = viewModel::block,
        onRemove = viewModel::remove,
        modifier = modifier,
    )
    if (sharePrompt) {
        FirstFriendSharePrompt(onAnswer = viewModel::answerSharePrompt, onDismissRequest = viewModel::dismissSharePrompt)
    }
}

/**
 * 친구 탭 화면(T036, contracts/android-interfaces.md). 내 코드·코드 복사·링크 공유·친구 추가, 받은 요청(수락·거절·차단), 보낸 요청("요청 보냄"),
 * 친구 목록(삭제·차단, 확인 dialog), 친구 수/상한, 빈 상태를 보여 준다. 친구의 기록·스테이지는 보여 주지 않는다(spec FR-016·FR-023).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendsHomeScreen(
    home: FriendsHome,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onCopyCode: (FriendCode) -> Unit,
    onShareLink: (FriendCode) -> Unit,
    onAddFriend: () -> Unit,
    onAccept: (Id) -> Unit,
    onReject: (Id) -> Unit,
    onBlock: (Id) -> Unit,
    onRemove: (Id) -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize().testTag(FriendsHomeTestTags.SCREEN),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = LearnRunTheme.spacing.screenHorizontal),
            contentPadding = PaddingValues(bottom = LearnRunTheme.spacing.xxl + LocalNavIslandInset.current),
            verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        ) {
            item { Title(stringResource(R.string.friends_title)) }
            item {
                CodeCard(
                    code = home.code,
                    onCopy = onCopyCode,
                    onShare = onShareLink,
                    onAddFriend = onAddFriend,
                )
            }
            item {
                Text(
                    text = stringResource(R.string.friends_count, home.friends.size, home.friendLimit),
                    modifier = Modifier.testTag(FriendsHomeTestTags.COUNT),
                    style = LearnRunTheme.typography.label,
                    color = LearnRunTheme.colors.textSecondary,
                )
            }
            if (home.incoming.isNotEmpty()) {
                item { Section(stringResource(R.string.friends_incoming_title)) }
                items(home.incoming, key = { it.requestId.toString() }) { request ->
                    IncomingRow(
                        request = request,
                        onAccept = { onAccept(request.requestId) },
                        onReject = { onReject(request.requestId) },
                        onBlock = { confirm = Confirm.Block(request.peerId, request.nickname) },
                    )
                }
            }
            if (home.outgoing.isNotEmpty()) {
                item { Section(stringResource(R.string.friends_outgoing_title)) }
                items(home.outgoing, key = { it.requestId.toString() }) { request ->
                    LearnRunListRow(title = request.nickname, supporting = stringResource(R.string.friends_request_sent))
                }
            }
            item { Section(stringResource(R.string.friends_list_title)) }
            if (home.friends.isEmpty()) {
                item {
                    LearnRunEmptyState(
                        title = stringResource(R.string.friends_empty_title),
                        body = stringResource(R.string.friends_empty_body),
                        actionText = stringResource(R.string.friends_add),
                        onAction = onAddFriend,
                    )
                }
            } else {
                items(home.friends, key = { it.peerId.toString() }) { friend ->
                    FriendRow(
                        friend = friend,
                        onRemove = { confirm = Confirm.Remove(friend.peerId, friend.nickname) },
                        onBlock = { confirm = Confirm.Block(friend.peerId, friend.nickname) },
                    )
                }
            }
        }
    }
    when (val pending = confirm) {
        is Confirm.Remove -> {
            LearnRunConfirmDialog(
                title = stringResource(R.string.friends_remove_title),
                message = stringResource(R.string.friends_remove_message, pending.nickname),
                confirmText = stringResource(R.string.friends_remove),
                dismissText = stringResource(R.string.friends_cancel),
                onConfirm = {
                    confirm = null
                    onRemove(pending.peerId)
                },
                onDismiss = { confirm = null },
                destructive = true,
            )
        }

        is Confirm.Block -> {
            LearnRunConfirmDialog(
                title = stringResource(R.string.friends_block_title),
                message = stringResource(R.string.friends_block_message, pending.nickname),
                confirmText = stringResource(R.string.friends_block),
                dismissText = stringResource(R.string.friends_cancel),
                onConfirm = {
                    confirm = null
                    onBlock(pending.peerId)
                },
                onDismiss = { confirm = null },
                destructive = true,
            )
        }

        null -> {
            Unit
        }
    }
}

private sealed interface Confirm {
    data class Remove(
        val peerId: Id,
        val nickname: String,
    ) : Confirm

    data class Block(
        val peerId: Id,
        val nickname: String,
    ) : Confirm
}

@Composable
private fun CodeCard(
    code: FriendCode?,
    onCopy: (FriendCode) -> Unit,
    onShare: (FriendCode) -> Unit,
    onAddFriend: () -> Unit,
) {
    LearnRunCard {
        Text(
            text = stringResource(R.string.friends_my_code),
            style = LearnRunTheme.typography.label,
            color = LearnRunTheme.colors.textSecondary,
        )
        Text(
            text = code?.code ?: stringResource(R.string.friends_code_loading),
            modifier = Modifier.testTag(FriendsHomeTestTags.CODE),
            style = if (code != null) LearnRunTheme.typography.numberLarge else LearnRunTheme.typography.body,
            color = LearnRunTheme.colors.textPrimary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            LearnRunSecondaryButton(
                text = stringResource(R.string.friends_copy_code),
                onClick = { code?.let(onCopy) },
                modifier = Modifier.weight(1f),
                enabled = code != null,
            )
            LearnRunSecondaryButton(
                text = stringResource(R.string.friends_share_link),
                onClick = { code?.let(onShare) },
                modifier = Modifier.weight(1f),
                enabled = code != null,
            )
        }
        LearnRunPrimaryButton(
            text = stringResource(R.string.friends_add),
            onClick = onAddFriend,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun IncomingRow(
    request: FriendRequestItem,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onBlock: () -> Unit,
) {
    LearnRunListRow(title = request.nickname) {
        LearnRunTextButton(text = stringResource(R.string.friends_accept), onClick = onAccept)
        LearnRunTextButton(text = stringResource(R.string.friends_reject), onClick = onReject)
        LearnRunTextButton(text = stringResource(R.string.friends_block), onClick = onBlock)
    }
}

@Composable
private fun FriendRow(
    friend: Friend,
    onRemove: () -> Unit,
    onBlock: () -> Unit,
) {
    LearnRunListRow(title = friend.nickname) {
        LearnRunTextButton(text = stringResource(R.string.friends_remove), onClick = onRemove)
        LearnRunTextButton(text = stringResource(R.string.friends_block), onClick = onBlock)
    }
}

@Composable
private fun Title(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(top = LearnRunTheme.spacing.lg),
        style = LearnRunTheme.typography.headline,
        color = LearnRunTheme.colors.textPrimary,
    )
}

@Composable
private fun Section(text: String) {
    Text(text = text, style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
}

private fun Context.copyCode(code: FriendCode) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(code.code, code.code))
    Toast.makeText(this, getString(R.string.friends_code_copied), Toast.LENGTH_SHORT).show()
}

// OS 공유 시트로 링크를 보낸다(spec FR-010).
private fun Context.shareLink(code: FriendCode) {
    val send =
        Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, FriendShare.message(this, code))
    startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** 공유 문구. 코드와 링크를 함께 넣어 앱이 없는 사람도 코드를 입력할 수 있게 한다. */
object FriendShare {
    fun message(
        context: Context,
        code: FriendCode,
    ): String = context.getString(R.string.friends_share_message, code.code, code.shareUrl)
}
