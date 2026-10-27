package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LearnRunSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = LearnRunTheme.shapes.sheet,
        containerColor = LearnRunTheme.colors.surface,
        contentColor = LearnRunTheme.colors.textPrimary,
    ) {
        Column(
            Modifier.padding(LearnRunTheme.spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
            content = content,
        )
    }
}

@Preview
@Composable
private fun SheetPreview() {
    LearnRunTheme { LearnRunSheet({}) { Text("달린 날의 기록", style = LearnRunTheme.typography.title) } }
}

@Preview
@Composable
private fun EmptySheetPreview() {
    LearnRunTheme { LearnRunSheet({}) { Text("카드가 아직 없어요", style = LearnRunTheme.typography.body) } }
}
