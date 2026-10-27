package com.learnrun.feature.friends.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunConfirmDialog
import com.learnrun.core.designsystem.component.LearnRunListRow
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.friends.R
import com.learnrun.feature.friends.text

/** 설정 > 친구 route(T038). */
@Composable
fun FriendSettingsRoute(
    viewModel: FriendSettingsViewModel,
    onBack: () -> Unit,
    onOpenBlocks: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { Toast.makeText(context, context.text(it), Toast.LENGTH_SHORT).show() }
    }
    FriendSettingsScreen(onReissueCode = viewModel::reissueCode, onOpenBlocks = onOpenBlocks, onBack = onBack, modifier = modifier)
}

/** 차단 목록 진입과 "친구 코드 다시 만들기"(확인 dialog). */
@Composable
fun FriendSettingsScreen(
    onReissueCode: () -> Unit,
    onOpenBlocks: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmReissue by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxSize()) {
        LearnRunTopBar(title = stringResource(R.string.friends_settings_title), onBack = onBack)
        Column(
            modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
        ) {
            LearnRunListRow(title = stringResource(R.string.friends_settings_blocks), onClick = onOpenBlocks)
            LearnRunListRow(title = stringResource(R.string.friends_settings_reissue), onClick = { confirmReissue = true })
        }
    }
    if (confirmReissue) {
        LearnRunConfirmDialog(
            title = stringResource(R.string.friends_reissue_title),
            message = stringResource(R.string.friends_reissue_message),
            confirmText = stringResource(R.string.friends_reissue_confirm),
            dismissText = stringResource(R.string.friends_cancel),
            onConfirm = {
                confirmReissue = false
                onReissueCode()
            },
            onDismiss = { confirmReissue = false },
        )
    }
}
