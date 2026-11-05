package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** [LearnRunLabeledTexts]의 칸 하나. [label]은 칸 이름, [text]는 본문이다. */
data class LearnRunLabeledText(
    val label: String,
    val text: String,
)

/**
 * 이름 붙은 짧은 글을 위에서 아래로 쌓는다. 칸마다 이름(`labelSmall`·`textSecondary`) 아래 본문(`body`·`textStrong`)을 두고, 이름과 본문 사이는
 * `spacing.xxs`, 칸 사이는 `spacing.sm`이다. 018 세 칸 러닝 리포트("잘한 점 → 아쉬운 점 → 다음엔")처럼 순서가 정해진 칸을 그린다.
 * 높이를 고정하지 않으므로 고정 높이 자리는 부모가 잰다.
 */
@Composable
fun LearnRunLabeledTexts(
    items: List<LearnRunLabeledText>,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        items.forEach { item ->
            Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
                Text(text = item.label, style = LearnRunTheme.typography.labelSmall, color = colors.textSecondary)
                Text(text = item.text, style = LearnRunTheme.typography.body, color = colors.textStrong)
            }
        }
    }
}

@Preview(name = "세 칸")
@Composable
private fun LearnRunLabeledTextsPreview() {
    PreviewScreen {
        LearnRunCard {
            LearnRunLabeledTexts(
                listOf(
                    LearnRunLabeledText("잘한 점", "오늘 목표 페이스 안에서 82% 달렸어요."),
                    LearnRunLabeledText("아쉬운 점", "중간에 페이스가 조금 흔들렸어요."),
                    LearnRunLabeledText("다음엔", "다음에도 같은 페이스를 지켜 봐요."),
                ),
            )
        }
    }
}

@Preview(name = "칸당 최대 길이")
@Composable
private fun LearnRunLabeledTextsLongPreview() {
    PreviewScreen {
        LearnRunCard {
            LearnRunLabeledTexts(
                listOf("잘한 점", "아쉬운 점", "다음엔").map { LearnRunLabeledText(it, "달리기를 ".repeat(18).take(90)) },
            )
        }
    }
}

@Preview(name = "한 칸")
@Composable
private fun LearnRunLabeledTextsSinglePreview() {
    PreviewScreen { LearnRunLabeledTexts(listOf(LearnRunLabeledText("다음엔", "다음에도 같은 페이스를 지켜 봐요."))) }
}
