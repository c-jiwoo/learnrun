package com.learnrun.feature.friends.blocks

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunConfirmDialog
import com.learnrun.core.designsystem.component.LearnRunEmptyState
import com.learnrun.core.designsystem.component.LearnRunListRow
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.friends.BlockedPeer
import com.learnrun.core.domain.model.Id
import com.learnrun.feature.friends.R
import com.learnrun.feature.friends.text

/** 설정 > 친구 > 차단 목록 route(T038). 들어올 때 서버에서 다시 받는다. */
@Composable
fun BlockedPeersRoute(
    viewModel: BlockedPeersViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val blocks by viewModel.blocks.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(viewModel) { viewModel.refresh() }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { Toast.makeText(context, context.text(it), Toast.LENGTH_SHORT).show() }
    }
    BlockedPeersScreen(blocks = blocks, onUnblock = viewModel::unblock, onBack = onBack, modifier = modifier)
}

/** 차단 목록과 해제(확인 dialog). 해제해도 친구 관계는 되살아나지 않는다(spec FR-005). */
@Composable
fun BlockedPeersScreen(
    blocks: List<BlockedPeer>,
    onUnblock: (Id) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirm by remember { mutableStateOf<BlockedPeer?>(null) }
    Column(modifier = modifier.fillMaxSize()) {
        LearnRunTopBar(title = stringResource(R.string.friends_blocks_title), onBack = onBack)
        if (blocks.isEmpty()) {
            LearnRunEmptyState(
                title = stringResource(R.string.friends_blocks_empty),
                modifier = Modifier.padding(LearnRunTheme.spacing.screenHorizontal),
            )
        } else {
            LazyColumn(
                modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
            ) {
                items(blocks, key = { it.peerId.toString() }) { peer ->
                    LearnRunListRow(title = peer.nickname) {
                        LearnRunTextButton(text = stringResource(R.string.friends_unblock), onClick = { confirm = peer })
                    }
                }
            }
        }
    }
    confirm?.let { peer ->
        LearnRunConfirmDialog(
            title = stringResource(R.string.friends_unblock_title),
            message = stringResource(R.string.friends_unblock_message, peer.nickname),
            confirmText = stringResource(R.string.friends_unblock),
            dismissText = stringResource(R.string.friends_cancel),
            onConfirm = {
                confirm = null
                onUnblock(peer.peerId)
            },
            onDismiss = { confirm = null },
        )
    }
}
