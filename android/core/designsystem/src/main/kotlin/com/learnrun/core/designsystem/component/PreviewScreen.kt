package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 컴포넌트 @Preview용 바탕. 흰 면과 lip이 보이도록 화면 배경색을 깐다. */
@Composable
internal fun PreviewScreen(content: @Composable ColumnScope.() -> Unit) {
    LearnRunTheme {
        Column(
            modifier = Modifier.background(LearnRunTheme.colors.screen).padding(LearnRunTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xl),
            content = content,
        )
    }
}
