package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 글자만 있는 작은 키를 한 줄에 같은 폭으로 늘어놓는다. 카드 안에서 이어서 할 일을 고를 때 쓴다(최고 단계 안내 등).
 * [primaryIndex] 키는 주요 색으로 칠해 먼저 권하는 일임을 보인다. 선택 상태를 들고 있지 않은 버튼 묶음이다.
 */
@Composable
fun LearnRunTextKeyRow(
    labels: List<String>,
    onClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    primaryIndex: Int? = null,
    keyModifier: (Int) -> Modifier = { Modifier },
) {
    val colors = LearnRunTheme.colors
    val elevation = LearnRunTheme.elevation
    val shape = LearnRunTheme.shapes.segmentOption
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        labels.forEachIndexed { index, label ->
            val primary = index == primaryIndex
            val face: Brush = if (primary) colors.primary.brush() else SolidColor(colors.surface)
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .then(keyModifier(index))
                        .defaultMinSize(minHeight = LearnRunTheme.sizes.touchTarget)
                        .keycap(
                            shape,
                            if (primary) colors.primaryLip else colors.keyLip,
                            if (primary) elevation.optionPrimary else elevation.option,
                        ).clip(shape)
                        .background(face)
                        .clickable(role = Role.Button) { onClick(index) }
                        .padding(horizontal = LearnRunTheme.spacing.xxs),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (primary) colors.onAccent else colors.textStrong,
                    style = LearnRunTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

@Preview(name = "세 키 · 첫 키 권함", widthDp = 360)
@Composable
private fun LearnRunTextKeyRowPreview() {
    PreviewScreen { LearnRunTextKeyRow(labels = listOf("기록 유지", "낮은 단계 고르기", "인터벌"), onClick = {}, primaryIndex = 0) }
}
