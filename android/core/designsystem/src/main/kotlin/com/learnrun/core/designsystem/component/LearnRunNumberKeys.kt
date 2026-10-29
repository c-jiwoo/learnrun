package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 큰 숫자와 짧은 라벨이 있는 키를 한 줄로 늘어놓고 하나를 고른다(기록 상세 체감 강도 1~5).
 * 숫자는 1부터 매긴다. 고르지 않은 키는 흰 키, 고른 키는 주요 색 키가 눌린 채로 내려앉는다.
 * [selected]는 고른 숫자(1부터)이고 null이면 아무것도 고르지 않은 상태다. [enabled]가 false면 누를 수 없다.
 */
@Composable
fun LearnRunNumberKeys(
    labels: List<String>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LearnRunTheme.colors
    val elevation = LearnRunTheme.elevation
    val shape = LearnRunTheme.shapes.key
    val selectedKeycap = elevation.primary.copy(lip = elevation.primary.pressedLip)
    val sink = elevation.key.lip - selectedKeycap.lip
    Row(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
    ) {
        labels.forEachIndexed { index, label ->
            val number = index + 1
            val isSelected = number == selected
            val face: Brush = if (isSelected) colors.primary.brush() else SolidColor(colors.surface)
            val content = if (isSelected) colors.onAccent else colors.textStrong
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .graphicsLayer { translationY = if (isSelected) sink.toPx() else 0f }
                        .keycap(
                            shape,
                            if (isSelected) colors.primaryLip else colors.keyLip,
                            if (isSelected) selectedKeycap else elevation.key,
                        ).clip(shape)
                        .background(face)
                        .selectable(selected = isSelected, enabled = enabled, role = Role.RadioButton) { onSelect(number) }
                        .heightIn(min = LearnRunTheme.sizes.choiceTile)
                        .padding(horizontal = LearnRunTheme.spacing.xxs, vertical = LearnRunTheme.spacing.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs, Alignment.CenterVertically),
            ) {
                Text(number.toString(), style = LearnRunTheme.typography.numberMedium, color = content)
                Text(label, style = LearnRunTheme.typography.micro, color = content, maxLines = 1, overflow = TextOverflow.Clip)
            }
        }
    }
}

private val previewLabels = listOf("거뜬해요", "괜찮아요", "적당해요", "힘들어요", "한계예요")

@Preview(name = "아무것도 안 고름", widthDp = 390)
@Composable
private fun LearnRunNumberKeysEmptyPreview() {
    PreviewScreen { LearnRunNumberKeys(previewLabels, selected = null, onSelect = {}) }
}

@Preview(name = "3 고름", widthDp = 390)
@Composable
private fun LearnRunNumberKeysSelectedPreview() {
    PreviewScreen { LearnRunNumberKeys(previewLabels, selected = 3, onSelect = {}) }
}

@Preview(name = "저장 중 · 누를 수 없음", widthDp = 390)
@Composable
private fun LearnRunNumberKeysDisabledPreview() {
    PreviewScreen { LearnRunNumberKeys(previewLabels, selected = 2, onSelect = {}, enabled = false) }
}
