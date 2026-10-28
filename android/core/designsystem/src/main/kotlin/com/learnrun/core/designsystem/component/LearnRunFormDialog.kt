package com.learnrun.core.designsystem.component

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

@Composable
fun LearnRunFormDialog(
    title: String,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (enabled) onDismiss() },
        title = { Text(title, style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary) },
        text = content,
        confirmButton = { LearnRunTextButton(confirmText, onConfirm, enabled = enabled) },
        dismissButton = { LearnRunTextButton(dismissText, onDismiss, enabled = enabled) },
        shape = LearnRunTheme.shapes.card,
        containerColor = LearnRunTheme.colors.surface,
    )
}

@Preview(name = "입력")
@Composable
private fun FormPreview() {
    LearnRunTheme {
        LearnRunFormDialog("체중 기록", "저장", "취소", {}, {}) {
            LearnRunTextField("70.2", {}, label = "체중 (kg)")
        }
    }
}

@Preview(name = "오류")
@Composable
private fun FormErrorPreview() {
    LearnRunTheme {
        LearnRunFormDialog("체중 기록", "저장", "취소", {}, {}) {
            LearnRunTextField("29.9", {}, label = "체중 (kg)", errorText = "30~200kg 범위에서 0.1kg 단위로 입력해 주세요")
        }
    }
}

@Preview(name = "저장 중")
@Composable
private fun FormSavingPreview() {
    LearnRunTheme {
        LearnRunFormDialog("체중 기록", "저장 중", "취소", {}, {}, enabled = false) {
            LearnRunTextField("70.2", {}, label = "체중 (kg)", enabled = false)
        }
    }
}
