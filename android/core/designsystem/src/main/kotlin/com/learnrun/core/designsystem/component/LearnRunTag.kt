package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunColors
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 태그의 뜻. 색만으로 구분하지 않도록 글자도 함께 바꿔 쓴다. */
enum class LearnRunTagTone {
    NEUTRAL,
    SUCCESS,
    WARNING,
}

/**
 * 상태 태그(DESIGN.md 공용 UI `LearnRunTag`). `pill` 모양에 `micro` 글자를 쓴다.
 * 시안의 아랫단(lip)은 아직 그리지 않는다.
 */
@Composable
fun LearnRunTag(
    text: String,
    modifier: Modifier = Modifier,
    tone: LearnRunTagTone = LearnRunTagTone.NEUTRAL,
) {
    val colors = LearnRunTheme.colors
    Text(
        text = text,
        modifier =
            modifier
                .background(tone.background(colors), LearnRunTheme.shapes.pill)
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.xxs),
        style = LearnRunTheme.typography.micro,
        color = tone.text(colors),
    )
}

private fun LearnRunTagTone.background(colors: LearnRunColors): Color =
    when (this) {
        LearnRunTagTone.WARNING -> colors.warningBackground
        LearnRunTagTone.NEUTRAL, LearnRunTagTone.SUCCESS -> colors.surfaceSunken
    }

private fun LearnRunTagTone.text(colors: LearnRunColors): Color =
    when (this) {
        LearnRunTagTone.NEUTRAL -> colors.textSecondary
        LearnRunTagTone.SUCCESS -> colors.successText
        LearnRunTagTone.WARNING -> colors.warningText
    }

@Preview(name = "태그 · 세 가지", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun LearnRunTagPreview() {
    LearnRunTheme(darkTheme = false) {
        Column(modifier = Modifier.padding(LearnRunTheme.spacing.lg)) {
            LearnRunTag(text = "연결 안 됨")
            LearnRunTag(text = "연결됨", tone = LearnRunTagTone.SUCCESS)
            LearnRunTag(text = "권한 없음", tone = LearnRunTagTone.WARNING)
        }
    }
}
