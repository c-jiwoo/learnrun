package com.learnrun.feature.friends.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunAvatar
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunConfirmDialog
import com.learnrun.core.designsystem.component.LearnRunEmptyState
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunModalSheet
import com.learnrun.core.designsystem.component.LearnRunPageHeading
import com.learnrun.core.designsystem.component.LearnRunSettingsCard
import com.learnrun.core.designsystem.component.LearnRunSettingsGroupHeader
import com.learnrun.core.designsystem.component.LearnRunSettingsRow
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.component.ScrollToTopOnTabReselect
import com.learnrun.core.designsystem.component.diorama.SettingsKey
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.component.settingsBackdrop
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.friends.Friend
import com.learnrun.core.domain.friends.FriendCode
import com.learnrun.core.domain.friends.FriendRequestItem
import com.learnrun.core.domain.friends.FriendsHome
import com.learnrun.core.domain.model.Id
import com.learnrun.feature.friends.R
import com.learnrun.feature.friends.prompt.FirstFriendSharePrompt
import com.learnrun.feature.friends.text
import com.learnrun.core.designsystem.R as DesignR

object FriendsHomeTestTags {
    const val SCREEN = "friends_home"
    const val CODE = "friends_home_code"
    const val COUNT = "friends_home_count"
    const val SETTINGS = "friends_home_settings"

    fun more(peerId: Id) = "friends_home_more_$peerId"
}

/** 친구 탭 route. app 모듈이 hiltViewModel로 [viewModel]을 넘긴다. 들어올 때 서버에서 다시 받는다. */
@Composable
fun FriendsHomeRoute(
    viewModel: FriendsHomeViewModel,
    onAddFriend: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenSettings: () -> Unit = {},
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
        onOpenSettings = onOpenSettings,
    )
    if (sharePrompt) {
        FirstFriendSharePrompt(onAnswer = viewModel::answerSharePrompt, onDismissRequest = viewModel::dismissSharePrompt)
    }
}

/**
 * 친구 탭 화면(T036, contracts/android-interfaces.md). 설정 탭과 같은 머리말·그룹 머리·카드로 내 코드(복사·링크 공유·친구 추가),
 * 요청(받은 요청 수락·거절·차단, 보낸 요청 대기), 친구 목록과 친구 수/상한을 보여 준다. 친구별 삭제·차단은 더보기 시트에서 고르고
 * 확인 dialog를 한 번 더 띄운다. 친구의 기록·스테이지는 보여 주지 않는다(spec FR-016·FR-023).
 * 머리 오른쪽 설정 키는 친구 설정(알림 토글·차단 목록·코드 다시 만들기)을 연다. 설정 탭의 친구 그룹을 여기로 옮겼다(2026-11-06).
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
    onOpenSettings: () -> Unit = {},
) {
    val spacing = LearnRunTheme.spacing
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var actions by remember { mutableStateOf<Friend?>(null) }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize().settingsBackdrop().testTag(FriendsHomeTestTags.SCREEN),
    ) {
        // 친구는 상한(50명)이 있어 설정 탭처럼 LazyColumn 대신 모두 그린다.
        val scroll = rememberScrollState()
        ScrollToTopOnTabReselect(scroll)
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(horizontal = spacing.screenHorizontal)
                    .padding(top = spacing.xxl + spacing.xl + spacing.sm, bottom = spacing.xxl + LocalNavIslandInset.current),
            // 설정 탭과 같은 그룹 사이 간격이다.
            verticalArrangement = Arrangement.spacedBy(spacing.xl + spacing.xxs / 2),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LearnRunPageHeading(
                    eyebrow = stringResource(R.string.friends_eyebrow),
                    title = stringResource(R.string.friends_title),
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onOpenSettings, modifier = Modifier.testTag(FriendsHomeTestTags.SETTINGS)) {
                    Icon(
                        painter = painterResource(DesignR.drawable.ic_lucide_settings),
                        contentDescription = stringResource(R.string.friends_settings_title),
                        tint = LearnRunTheme.colors.textSecondary,
                        modifier = Modifier.size(LearnRunTheme.sizes.icon),
                    )
                }
            }
            FriendsGroup(
                title = stringResource(R.string.friends_my_code),
                icon = DesignR.drawable.ic_lucide_link,
                tone = SettingsKeyTone.PRIMARY,
            ) {
                CodeCard(code = home.code, onCopy = onCopyCode, onShare = onShareLink, onAddFriend = onAddFriend)
            }
            if (home.incoming.isNotEmpty() || home.outgoing.isNotEmpty()) {
                FriendsGroup(
                    title = stringResource(R.string.friends_requests_title),
                    icon = DesignR.drawable.ic_lucide_inbox,
                    tone = SettingsKeyTone.ORANGE,
                    trailing =
                        if (home.incoming.isNotEmpty()) {
                            {
                                LearnRunTag(
                                    text = stringResource(R.string.friends_requests_new, home.incoming.size),
                                    tone = LearnRunTagTone.WARNING,
                                )
                            }
                        } else {
                            null
                        },
                ) {
                    RequestsCard(
                        incoming = home.incoming,
                        outgoing = home.outgoing,
                        onAccept = onAccept,
                        onReject = onReject,
                        onBlock = { request -> confirm = Confirm.Block(request.peerId, request.nickname) },
                    )
                }
            }
            FriendsGroup(
                title = stringResource(R.string.friends_list_title),
                icon = DesignR.drawable.ic_lucide_users,
                tone = SettingsKeyTone.GREEN,
                trailing = {
                    Text(
                        text = stringResource(R.string.friends_count, home.friends.size, home.friendLimit),
                        modifier = Modifier.testTag(FriendsHomeTestTags.COUNT),
                        style = LearnRunTheme.typography.labelSmall,
                        color = LearnRunTheme.colors.textSecondary,
                    )
                },
            ) {
                if (home.friends.isEmpty()) {
                    LearnRunCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues()) {
                        LearnRunEmptyState(
                            title = stringResource(R.string.friends_empty_title),
                            body = stringResource(R.string.friends_empty_body),
                        )
                    }
                } else {
                    LearnRunSettingsCard {
                        home.friends.forEachIndexed { index, friend ->
                            FriendRow(friend = friend, divider = index > 0, onMore = { actions = friend })
                        }
                    }
                }
            }
            Text(
                text = stringResource(R.string.friends_privacy_note),
                style = LearnRunTheme.typography.caption,
                color = LearnRunTheme.colors.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    actions?.let { friend ->
        FriendActionsSheet(
            friend = friend,
            onDismiss = { actions = null },
            onRemove = {
                actions = null
                confirm = Confirm.Remove(friend.peerId, friend.nickname)
            },
            onBlock = {
                actions = null
                confirm = Confirm.Block(friend.peerId, friend.nickname)
            },
        )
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

/** 설정 탭 그룹처럼 색 아이콘 키 머리 아래에 카드를 둔다. */
@Composable
private fun FriendsGroup(
    title: String,
    @DrawableRes icon: Int,
    tone: SettingsKeyTone,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
        LearnRunSettingsGroupHeader(title = title, icon = icon, tone = tone, trailing = trailing)
        content()
    }
}

/** 옅은 칸에 코드를 크게 두고, 아래에 복사·링크 공유 보조 키와 친구 추가 주요 키를 둔다. */
@Composable
private fun CodeCard(
    code: FriendCode?,
    onCopy: (FriendCode) -> Unit,
    onShare: (FriendCode) -> Unit,
    onAddFriend: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.section)) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(LearnRunTheme.shapes.inset)
                    .background(colors.surfaceTint)
                    .padding(horizontal = spacing.lg, vertical = spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(
                text = stringResource(R.string.friends_code_hint),
                style = LearnRunTheme.typography.caption,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = code?.code ?: stringResource(R.string.friends_code_loading),
                modifier = Modifier.testTag(FriendsHomeTestTags.CODE),
                style = if (code != null) LearnRunTheme.typography.numberTitle else LearnRunTheme.typography.body,
                color = colors.textPrimary,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            LearnRunKeycapButton(
                text = stringResource(R.string.friends_copy_code),
                onClick = { code?.let(onCopy) },
                modifier = Modifier.weight(1f),
                style = LearnRunKeycapStyle.SECONDARY,
                enabled = code != null,
                leadingIcon = DesignR.drawable.ic_lucide_copy,
            )
            LearnRunKeycapButton(
                text = stringResource(R.string.friends_share_link),
                onClick = { code?.let(onShare) },
                modifier = Modifier.weight(1f),
                style = LearnRunKeycapStyle.SECONDARY,
                enabled = code != null,
                leadingIcon = DesignR.drawable.ic_lucide_share_2,
            )
        }
        LearnRunKeycapButton(
            text = stringResource(R.string.friends_add),
            onClick = onAddFriend,
            leadingIcon = DesignR.drawable.ic_lucide_user_plus,
        )
    }
}

/** 받은 요청은 수락·거절 키와 차단 아이콘을, 보낸 요청은 "기다리는 중" 태그를 단다. */
@Composable
private fun RequestsCard(
    incoming: List<FriendRequestItem>,
    outgoing: List<FriendRequestItem>,
    onAccept: (Id) -> Unit,
    onReject: (Id) -> Unit,
    onBlock: (FriendRequestItem) -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    LearnRunSettingsCard {
        incoming.forEachIndexed { index, request ->
            LearnRunSettingsRow(
                title = request.nickname,
                titleBold = true,
                description = stringResource(R.string.friends_incoming_body),
                divider = index > 0,
                leading = { LearnRunAvatar(initial = request.nickname.take(1), compact = true) },
                trailing = {
                    IconButton(onClick = { onBlock(request) }) {
                        Icon(
                            painter = painterResource(DesignR.drawable.ic_lucide_ban),
                            contentDescription = stringResource(R.string.friends_block_peer, request.nickname),
                            tint = LearnRunTheme.colors.textSecondary,
                            modifier = Modifier.size(LearnRunTheme.sizes.icon),
                        )
                    }
                },
            )
            Row(
                modifier = Modifier.padding(start = spacing.xxs, end = spacing.xxs, bottom = spacing.lg),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                LearnRunKeycapButton(
                    text = stringResource(R.string.friends_reject),
                    onClick = { onReject(request.requestId) },
                    modifier = Modifier.weight(1f),
                    style = LearnRunKeycapStyle.SECONDARY,
                )
                LearnRunKeycapButton(
                    text = stringResource(R.string.friends_accept),
                    onClick = { onAccept(request.requestId) },
                    modifier = Modifier.weight(1f),
                    compact = true,
                )
            }
        }
        outgoing.forEachIndexed { index, request ->
            LearnRunSettingsRow(
                title = request.nickname,
                titleBold = true,
                description = stringResource(R.string.friends_outgoing_body),
                divider = incoming.isNotEmpty() || index > 0,
                leading = { LearnRunAvatar(initial = request.nickname.take(1), compact = true) },
                trailing = { LearnRunTag(stringResource(R.string.friends_request_waiting)) },
            )
        }
    }
}

@Composable
private fun FriendRow(
    friend: Friend,
    divider: Boolean,
    onMore: () -> Unit,
) {
    LearnRunSettingsRow(
        title = friend.nickname,
        titleBold = true,
        divider = divider,
        leading = { LearnRunAvatar(initial = friend.nickname.take(1), compact = true) },
        trailing = {
            IconButton(onClick = onMore, modifier = Modifier.testTag(FriendsHomeTestTags.more(friend.peerId))) {
                Icon(
                    painter = painterResource(DesignR.drawable.ic_lucide_ellipsis),
                    contentDescription = stringResource(R.string.friends_more, friend.nickname),
                    tint = LearnRunTheme.colors.textSecondary,
                    modifier = Modifier.size(LearnRunTheme.sizes.icon),
                )
            }
        },
    )
}

/** 친구 한 명의 동작 시트. 삭제·차단을 고르면 시트를 닫고 확인 dialog로 넘어간다. */
@Composable
private fun FriendActionsSheet(
    friend: Friend,
    onDismiss: () -> Unit,
    onRemove: () -> Unit,
    onBlock: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunModalSheet(onDismissRequest = onDismiss) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
            LearnRunAvatar(initial = friend.nickname.take(1), compact = true)
            Column {
                Text(text = friend.nickname, style = LearnRunTheme.typography.headline, color = colors.textPrimary)
                Text(
                    text = stringResource(R.string.friends_sheet_body),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                )
            }
        }
        LearnRunSettingsCard(Modifier.padding(top = spacing.xl)) {
            LearnRunSettingsRow(
                title = stringResource(R.string.friends_remove_action),
                titleBold = true,
                description = stringResource(R.string.friends_remove_note),
                onClick = onRemove,
                leading = { SettingsKey(icon = DesignR.drawable.ic_lucide_user_minus, tone = SettingsKeyTone.SLATE) },
            )
            LearnRunSettingsRow(
                title = stringResource(R.string.friends_block),
                titleBold = true,
                titleColor = colors.cautionText,
                description = stringResource(R.string.friends_block_note),
                divider = true,
                onClick = onBlock,
                leading = { SettingsKey(icon = DesignR.drawable.ic_lucide_ban, tone = SettingsKeyTone.ORANGE) },
            )
        }
        LearnRunKeycapButton(
            text = stringResource(R.string.friends_close),
            onClick = onDismiss,
            modifier = Modifier.padding(top = spacing.xl),
            style = LearnRunKeycapStyle.SECONDARY,
        )
    }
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
