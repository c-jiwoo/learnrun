package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 선택 키 한 칸. [icon]은 [iconBackground] 타일 위에 [iconTint]로 그린다. 고른 키에서는 흰색으로 바뀐다. */
@Immutable
data class LearnRunChoiceKey(
    val label: String,
    @param:DrawableRes val icon: Int,
    val iconTint: Color,
    val iconBackground: Color,
)

// 고른 키의 아이콘 타일은 주요 색 위에 흰색을 옅게 깐다.
private const val SELECTED_TILE_ALPHA = 0.2f

/**
 * 아이콘 타일과 라벨이 있는 키를 한 줄로 늘어놓고 하나를 고른다(체감 강도처럼 그림으로 고르는 선택).
 * 고르지 않은 키는 흰 키, 고른 키는 주요 색 키가 눌린 채로 내려앉는다. [selectedIndex]가 null이면 아무것도 고르지 않은 상태다.
 * [keyModifier]로 키마다 testTag 같은 modifier를 붙인다.
 */
@Composable
fun LearnRunChoiceKeys(
    options: List<LearnRunChoiceKey>,
    selectedIndex: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    keyModifier: (Int) -> Modifier = { Modifier },
) {
    val colors = LearnRunTheme.colors
    val elevation = LearnRunTheme.elevation
    val shape = LearnRunTheme.shapes.key
    // 고른 키는 누른 키처럼 lip을 주요 키의 pressedLip으로 줄이고 면을 그 차이만큼 내린다.
    val selectedKeycap = elevation.primary.copy(lip = elevation.primary.pressedLip)
    val sink = elevation.key.lip - selectedKeycap.lip
    Row(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
    ) {
        options.forEachIndexed { index, option ->
            val selected = index == selectedIndex
            val face: Brush = if (selected) colors.primary.brush() else SolidColor(colors.surface)
            val labelColor = if (selected) colors.onAccent else colors.textStrong
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .then(keyModifier(index))
                        .graphicsLayer { translationY = if (selected) sink.toPx() else 0f }
                        .keycap(shape, if (selected) colors.primaryLip else colors.keyLip, if (selected) selectedKeycap else elevation.key)
                        .clip(shape)
                        .background(face)
                        .selectable(selected = selected, role = Role.RadioButton) { onSelect(index) }
                        // 아래 lip이 키 높이에 더해지므로 아래 여백은 위보다 lip만큼 좁힌다.
                        .padding(
                            start = LearnRunTheme.spacing.xxs,
                            end = LearnRunTheme.spacing.xxs,
                            top = LearnRunTheme.spacing.md,
                            bottom = LearnRunTheme.spacing.sm,
                        ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
            ) {
                Box(
                    modifier =
                        Modifier
                            .clip(LearnRunTheme.shapes.segmentOption)
                            .background(if (selected) colors.onAccent.copy(alpha = SELECTED_TILE_ALPHA) else option.iconBackground)
                            .padding(LearnRunTheme.spacing.sm),
                ) {
                    Icon(
                        painter = painterResource(option.icon),
                        contentDescription = null,
                        tint = if (selected) colors.onAccent else option.iconTint,
                        modifier = Modifier.size(LearnRunTheme.sizes.controlIcon),
                    )
                }
                Text(
                    text = option.label,
                    color = labelColor,
                    style = LearnRunTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    }
}

@Composable
private fun previewWeather(): List<LearnRunChoiceKey> {
    val colors = LearnRunTheme.colors
    return listOf(
        LearnRunChoiceKey("거뜬해요", R.drawable.ic_lucide_sun, colors.warningText, colors.warningBackground),
        LearnRunChoiceKey("괜찮아요", R.drawable.ic_lucide_cloud_sun, colors.paceSlow.text, colors.paceSlow.background),
        LearnRunChoiceKey("적당해요", R.drawable.ic_lucide_cloud, colors.primaryText, colors.surfaceTint),
        LearnRunChoiceKey("힘들어요", R.drawable.ic_lucide_cloud_rain, colors.textStrong, colors.surfaceSunken),
        LearnRunChoiceKey("한계예요", R.drawable.ic_lucide_cloud_lightning, colors.accentText, colors.surfaceTint),
    )
}

@Preview(name = "아무것도 안 고름", widthDp = 390)
@Composable
private fun LearnRunChoiceKeysEmptyPreview() {
    PreviewScreen { LearnRunChoiceKeys(options = previewWeather(), selectedIndex = null, onSelect = {}) }
}

@Preview(name = "가운데 고름", widthDp = 390)
@Composable
private fun LearnRunChoiceKeysSelectedPreview() {
    PreviewScreen { LearnRunChoiceKeys(options = previewWeather(), selectedIndex = 2, onSelect = {}) }
}
