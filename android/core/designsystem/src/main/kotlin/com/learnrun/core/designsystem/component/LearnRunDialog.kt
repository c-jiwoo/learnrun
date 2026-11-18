package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

// 확인·취소 두 버튼 다이얼로그. 문구는 호출하는 화면이 strings.xml에서 넘긴다.
// 계정 삭제·동의 철회처럼 되돌릴 수 없는 동작은 destructive=true로 확인 버튼을 경고색으로 보여 준다.
@Composable
fun LearnRunConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    // 뒤로가기·바깥 탭. 기본은 dismiss 버튼과 같고, 닫아도 답을 정하면 안 되는 질문은 {}를 넘겨 다이얼로그를 유지한다.
    onDismissRequest: () -> Unit = onDismiss,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        title = { Text(text = title) },
        text = { Text(text = message) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmText,
                    color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = dismissText)
            }
        },
    )
}

// 안내만 하고 닫는 한 버튼 다이얼로그.
@Composable
fun LearnRunAlertDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        onDismissRequest = onConfirm,
        modifier = modifier,
        title = { Text(text = title) },
        text = { Text(text = message) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(text = confirmText)
            }
        },
    )
}

/**
 * 버튼을 글자 대신 감싼 버튼으로 세로로 둔 확인 창. 위가 주 버튼([primaryText], 보통 "계속하기" 쪽), 아래가 보조 버튼이다.
 * 달리는 중처럼 손이 바쁜 화면에서 글자 버튼보다 누르기 쉽게 화면의 큰 버튼과 같은 모양을 쓴다.
 * 뒤로가기·바깥 탭은 기본으로 주 버튼과 같다.
 */
@Composable
fun LearnRunButtonDialog(
    title: String,
    message: String,
    primaryText: String,
    onPrimary: () -> Unit,
    secondaryText: String,
    onSecondary: () -> Unit,
    modifier: Modifier = Modifier,
    onDismissRequest: () -> Unit = onPrimary,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        title = { Text(text = title, style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary) },
        text = { Text(text = message, style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textSecondary) },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
                LearnRunPrimaryButton(text = primaryText, onClick = onPrimary)
                LearnRunSecondaryButton(text = secondaryText, onClick = onSecondary)
            }
        },
        shape = LearnRunTheme.shapes.card,
        containerColor = LearnRunTheme.colors.surface,
    )
}

/**
 * 버튼 자리를 직접 채우는 확인 창. 끝내기 전 확인(측정 10분·300m 전)처럼 [LearnRunEndConfirmButtons]를 넣을 때 쓴다.
 * 제목·본문 모양은 위 [LearnRunButtonDialog]와 같다.
 */
@Composable
fun LearnRunButtonDialog(
    title: String,
    message: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    buttons: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        title = { Text(text = title, style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary) },
        text = { Text(text = message, style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textSecondary) },
        confirmButton = buttons,
        shape = LearnRunTheme.shapes.card,
        containerColor = LearnRunTheme.colors.surface,
    )
}

@Preview(name = "끝내기 전 확인 창")
@Composable
private fun EndConfirmDialogPreview() {
    LearnRunTheme {
        LearnRunButtonDialog(title = "지금 끝내면 무효예요", message = "9분 16초만 더 달리면 측정이 인정돼요", onDismissRequest = {}) {
            LearnRunEndConfirmButtons(continueText = "계속 달리기", endText = "길게 눌러 종료", onContinue = {}, onEnd = {})
        }
    }
}

@Preview(name = "버튼 확인 창")
@Composable
private fun ButtonDialogPreview() {
    LearnRunTheme {
        LearnRunButtonDialog(
            title = "지금 끝내면 무효예요",
            message = "4분 더 달리면 측정이 인정돼요.",
            primaryText = "계속 달리기",
            onPrimary = {},
            secondaryText = "끝내기",
            onSecondary = {},
        )
    }
}

@Preview(name = "버튼 확인 창 · 긴 문구", fontScale = 1.3f)
@Composable
private fun ButtonDialogLargeFontPreview() {
    LearnRunTheme {
        LearnRunButtonDialog(
            title = "지금 끝내면 무효예요",
            message = "300m를 달려야 측정이 인정돼요. 조금만 더 달려 볼까요?",
            primaryText = "계속 달리기",
            onPrimary = {},
            secondaryText = "끝내기",
            onSecondary = {},
        )
    }
}
