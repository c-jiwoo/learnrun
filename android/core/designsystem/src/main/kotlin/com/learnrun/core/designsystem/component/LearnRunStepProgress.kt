package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 첫 실행 단계 진행 막대. 지난 칸·지금 칸·남은 칸을 색과 lip으로 나누고 오른쪽에 [label](예: 질문 1 / 5)을 붙인다.
 * [current]는 0부터 센다. 접근성 서비스는 막대 대신 [label]을 읽는다. 지금 칸은 `motion.medium`으로 채워진다.
 */
@Composable
fun LearnRunStepProgress(
    total: Int,
    current: Int,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.pill
    Row(
        modifier =
            modifier.semantics(mergeDescendants = true) {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo((current + 1).toFloat(), 0f..total.toFloat())
            },
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
            repeat(total) { index ->
                // 지난 칸은 처음부터 차 있고, 지금 칸은 왼쪽부터 채워진다. 단계가 넘어가면 새 칸이 이어서 찬다.
                val filled = index <= current
                val fill by animatedProgress(target = if (filled) 1f else 0f, initial = if (index < current) 1f else 0f)
                val (face: Brush, lip) =
                    when {
                        index < current -> SolidColor(colors.progressDone) to colors.progressDoneLip
                        else -> colors.primary.brush() to colors.primaryLip
                    }
                // 채움 칸의 lip이 빈 칸의 lip을 덮도록 둘을 겹쳐 그리고 바깥 상자는 자르지 않는다.
                Box(Modifier.weight(1f).height(LearnRunTheme.sizes.progressBar)) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .keycap(shape, colors.glassLip, LearnRunTheme.elevation.mark)
                            .clip(shape)
                            .background(colors.glass),
                    )
                    if (fill > 0f) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(fill)
                                .keycap(shape, lip, LearnRunTheme.elevation.mark)
                                .clip(shape)
                                .background(face),
                        )
                    }
                }
            }
        }
        LearnRunTag(text = label)
    }
}

@Preview(name = "질문 2 / 5")
@Composable
private fun LearnRunStepProgressPreview() {
    PreviewScreen {
        LearnRunStepProgress(total = 5, current = 1, label = "질문 2 / 5")
        LearnRunStepProgress(total = 3, current = 0, label = "가입 1 / 3")
    }
}
