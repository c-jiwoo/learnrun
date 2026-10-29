package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 세그먼트 한 칸. 잠긴 칸은 [enabled]를 끄고 [icon]에 자물쇠를 넣는다. [testTag]는 칸(선택 노드)에 붙는다. */
@Immutable
data class LearnRunSegmentOption(
    val label: String,
    val enabled: Boolean = true,
    @param:DrawableRes val icon: Int? = null,
    val testTag: String? = null,
)

enum class LearnRunSegmentStyle {
    /** 고른 칸이 흰 키로 떠오른다. 예·아니요 같은 일반 선택. */
    KEY,

    /** 고른 칸이 주요 색 키가 된다. 달리기 종류·피로도처럼 화면의 핵심 선택. */
    PRIMARY,
}

/**
 * 오목한 홈 안에서 칸 하나를 고르는 선택. [selectedIndex]가 null이면 아무것도 고르지 않은 상태다.
 * [numeric]이면 라벨을 숫자 글꼴로 쓴다(피로도 1~5).
 * 고른 칸의 키는 칸 사이를 미끄러져 옮겨 가고(`motion.medium`), 글자색은 `motion.short`로 바뀐다.
 */
@Composable
fun LearnRunSegmented(
    options: List<LearnRunSegmentOption>,
    selectedIndex: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    style: LearnRunSegmentStyle = LearnRunSegmentStyle.KEY,
    numeric: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val elevation = LearnRunTheme.elevation
    val motion = LearnRunTheme.motion
    val optionShape = LearnRunTheme.shapes.segmentOption
    val gap = LearnRunTheme.spacing.xs
    val primary = style == LearnRunSegmentStyle.PRIMARY
    val face: Brush = if (primary) colors.primary.brush() else SolidColor(colors.surface)

    // 고른 칸 키의 위치(칸 번호, 소수). 아무것도 안 고른 상태에서 처음 고를 때는 그 칸에서 바로 나타난다.
    val position = remember { Animatable((selectedIndex ?: 0).toFloat()) }
    val hadSelection = remember { booleanArrayOf(selectedIndex != null) }
    LaunchedEffect(selectedIndex) {
        if (selectedIndex == null) return@LaunchedEffect
        if (hadSelection[0]) {
            position.animateTo(selectedIndex.toFloat(), motion.medium.tween())
        } else {
            position.snapTo(selectedIndex.toFloat())
        }
        hadSelection[0] = true
    }
    val keyAlpha by animateFloatAsState(if (selectedIndex != null) 1f else 0f, motion.short.tween(), label = "segmentKey")

    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.segment)
                .background(colors.surfaceSunken)
                .padding(LearnRunTheme.spacing.segmentInset),
    ) {
        val count = options.size.coerceAtLeast(1)
        val optionWidth = (maxWidth - gap * (count - 1)) / count
        Box(Modifier.matchParentSize()) {
            Box(
                Modifier
                    .offset { IntOffset(((optionWidth + gap) * position.value).roundToPx(), 0) }
                    .width(optionWidth)
                    .fillMaxHeight()
                    .graphicsLayer { alpha = keyAlpha }
                    .keycap(
                        optionShape,
                        if (primary) colors.primaryLip else colors.keyLip,
                        if (primary) elevation.optionPrimary else elevation.option,
                    ).clip(optionShape)
                    .background(face),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            options.forEachIndexed { index, option ->
                val selected = index == selectedIndex
                val contentColor by animateColorAsState(
                    when {
                        !option.enabled -> colors.textDisabled
                        selected && primary -> colors.onAccent
                        selected -> colors.textPrimary
                        else -> colors.textSecondary
                    },
                    motion.short.tween(),
                    label = "segmentContent",
                )
                Row(
                    modifier =
                        Modifier
                            .weight(1f)
                            .heightIn(min = LearnRunTheme.sizes.segmentOption)
                            .clip(optionShape)
                            .selectable(selected = selected, enabled = option.enabled, role = Role.RadioButton) { onSelect(index) }
                            .then(if (option.testTag != null) Modifier.testTag(option.testTag) else Modifier)
                            .padding(horizontal = LearnRunTheme.spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (option.icon != null) {
                        Icon(
                            painter = painterResource(option.icon),
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
                        )
                    }
                    Text(
                        text = option.label,
                        color = contentColor,
                        style = if (numeric) LearnRunTheme.typography.numberMedium else LearnRunTheme.typography.label,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Preview(name = "주요 · 가운데 고름")
@Composable
private fun LearnRunSegmentedPrimaryPreview() {
    PreviewScreen {
        LearnRunSegmented(
            options = listOf("기록 유지", "기록 도전", "인터벌").map { LearnRunSegmentOption(it) },
            selectedIndex = 1,
            onSelect = {},
            style = LearnRunSegmentStyle.PRIMARY,
        )
    }
}

@Preview(name = "키 · 고름")
@Composable
private fun LearnRunSegmentedKeyPreview() {
    PreviewScreen {
        LearnRunSegmented(options = listOf("없어요", "있어요").map { LearnRunSegmentOption(it) }, selectedIndex = 0, onSelect = {})
    }
}

@Preview(name = "키 · 아무것도 안 고름")
@Composable
private fun LearnRunSegmentedEmptyPreview() {
    PreviewScreen {
        LearnRunSegmented(options = listOf("주머니", "암밴드", "손").map { LearnRunSegmentOption(it) }, selectedIndex = null, onSelect = {})
    }
}

@Preview(name = "키 · 잠긴 칸")
@Composable
private fun LearnRunSegmentedLockedPreview() {
    PreviewScreen {
        LearnRunSegmented(
            options =
                listOf(
                    LearnRunSegmentOption("휴대폰만"),
                    LearnRunSegmentOption("휴대폰+워치"),
                    LearnRunSegmentOption("워치만", enabled = false, icon = R.drawable.ic_lucide_lock),
                ),
            selectedIndex = 0,
            onSelect = {},
        )
    }
}

@Preview(name = "주요 · 숫자")
@Composable
private fun LearnRunSegmentedNumericPreview() {
    PreviewScreen {
        LearnRunSegmented(
            options = (1..5).map { LearnRunSegmentOption("$it") },
            selectedIndex = 1,
            onSelect = {},
            style = LearnRunSegmentStyle.PRIMARY,
            numeric = true,
        )
    }
}
