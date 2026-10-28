package com.learnrun.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 하나만 고르는 toy 카드. 고르면 면이 `selectedSurface`로 바뀌고 lip이 얇아지면서 그만큼 내려앉는다(`motion.short`).
 * 같은 질문의 카드는 `Modifier.selectableGroup()` 안에 둔다. 안쪽 배치는 [content]가 정한다.
 */
@Composable
fun LearnRunChoiceCard(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(LearnRunTheme.spacing.lg),
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LearnRunTheme.colors
    val elevation = LearnRunTheme.elevation
    val shape = LearnRunTheme.shapes.choice
    // 고른 정도(0~1). 면·lip·그림자·테두리를 이 값으로 섞어 `motion.short` 동안 바뀌게 한다.
    val fraction by animateFloatAsState(if (selected) 1f else 0f, LearnRunTheme.motion.short.tween(), label = "choiceSelected")
    val keycap = lerpKeycap(elevation.choice, elevation.choiceSelected, fraction)
    val sink = elevation.choice.lip - keycap.lip
    Box(
        modifier =
            modifier
                .graphicsLayer { translationY = sink.toPx() }
                .keycap(shape, lerp(colors.cardLip, colors.selectedLip, fraction), keycap)
                .clip(shape)
                .background(lerp(colors.surface, colors.selectedSurface, fraction))
                .then(
                    if (fraction > 0f) {
                        Modifier.border(
                            LearnRunTheme.sizes.selectionBorder,
                            colors.primary.mid.copy(alpha = colors.primary.mid.alpha * fraction),
                            shape,
                        )
                    } else {
                        Modifier
                    },
                ).selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = LearnRunTheme.sizes.touchTarget)
                .padding(contentPadding),
        content = content,
    )
}

/** 제목·설명과 오른쪽 라디오 표시가 있는 선택 카드 한 줄. [leading]에는 미니 섬 타일 같은 그림을 둔다. */
@Composable
fun LearnRunChoiceRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    description: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunChoiceCard(
        selected = selected,
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        contentPadding =
            PaddingValues(
                start = if (leading != null) spacing.md else spacing.cardPadding,
                end = spacing.lg,
                top = spacing.md,
                bottom = spacing.md,
            ),
    ) {
        Row(
            modifier = Modifier.align(Alignment.CenterStart),
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.invoke()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                val titleColor by animateColorAsState(
                    when {
                        !enabled -> colors.textDisabled
                        selected -> colors.primaryText
                        else -> colors.textPrimary
                    },
                    LearnRunTheme.motion.short.tween(),
                    label = "choiceTitle",
                )
                Text(text = title, style = LearnRunTheme.typography.title, color = titleColor)
                if (description != null) {
                    Text(text = description, style = LearnRunTheme.typography.bodySmall, color = colors.textSecondary)
                }
            }
            trailing?.invoke()
            LearnRunRadioMark(selected = selected)
        }
    }
}

/** 라디오 표시. 고르면 주요 그라데이션 원에 흰 체크, 아니면 흰 원에 테두리다. 누르는 동작은 감싼 카드가 맡는다. */
@Composable
fun LearnRunRadioMark(
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.circle
    SelectionMark(
        checked = selected,
        modifier =
            modifier
                .size(LearnRunTheme.sizes.radio)
                .then(if (selected) Modifier.keycap(shape, colors.primaryLip, LearnRunTheme.elevation.mark) else Modifier)
                .clip(shape),
        shape = shape,
    )
}

/** 체크 칸. 고르면 주요 그라데이션 칸에 흰 체크다. 누르는 동작은 감싼 줄이 `toggleable`로 맡는다. */
@Composable
fun LearnRunCheckBox(
    checked: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.checkbox
    SelectionMark(
        checked = checked,
        modifier =
            modifier
                .size(LearnRunTheme.sizes.checkbox)
                .keycap(shape, if (checked) colors.primaryLip else colors.cardLip, LearnRunTheme.elevation.option)
                .clip(shape)
                .graphicsLayer { alpha = if (enabled) 1f else DISABLED_ALPHA },
        shape = shape,
    )
}

@Composable
private fun SelectionMark(
    checked: Boolean,
    modifier: Modifier,
    shape: Shape,
) {
    val colors = LearnRunTheme.colors
    Box(
        modifier =
            if (checked) {
                modifier.background(colors.primary.brush())
            } else {
                modifier.background(colors.surface).border(LearnRunTheme.sizes.selectionBorder, colors.controlBorder, shape)
            },
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(
                painter = painterResource(R.drawable.ic_lucide_check),
                contentDescription = null,
                tint = colors.onAccent,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
            )
        }
    }
}

// 비활성 체크 칸은 흐리게만 보인다. 상태는 감싼 줄의 문구로 따로 알린다.
private const val DISABLED_ALPHA = 0.5f

/**
 * 작은 선택 칩. 고르면 `selectedSurface` 면에 주요 테두리, 아니면 오목한 `field` 면이다.
 * [onClick]이 null이면 누를 수 없는 표시(눈금)로만 쓴다.
 */
@Composable
fun LearnRunChoiceChip(
    text: String,
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    numeric: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val elevation = LearnRunTheme.elevation
    val shape = LearnRunTheme.shapes.segmentOption
    val keycap = if (selected) elevation.mark else elevation.option
    val sink = elevation.option.lip - keycap.lip
    Box(
        modifier =
            modifier
                .graphicsLayer { translationY = sink.toPx() }
                .keycap(shape, if (selected) colors.selectedLip else colors.cardLip, keycap)
                .clip(shape)
                .background(if (selected) colors.selectedSurface else colors.field)
                .then(if (selected) Modifier.border(LearnRunTheme.sizes.selectionBorder, colors.primary.mid, shape) else Modifier)
                .then(
                    // 누를 수 없는 표시용 칩은 터치 영역을 넓히지 않고 글자 둘레만 감싼다.
                    if (onClick != null) {
                        Modifier
                            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
                            .heightIn(min = LearnRunTheme.sizes.touchTarget)
                    } else {
                        Modifier.padding(vertical = LearnRunTheme.spacing.xxs + LearnRunTheme.spacing.xs)
                    },
                ).padding(horizontal = LearnRunTheme.spacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = if (numeric) LearnRunTheme.typography.numberSmall else LearnRunTheme.typography.label,
            color =
                when {
                    !enabled -> colors.textDisabled
                    selected -> colors.primaryText
                    else -> colors.textSecondary
                },
            maxLines = 1,
        )
    }
}

@Preview(name = "선택 카드 · 고름/안 고름/비활성")
@Composable
private fun LearnRunChoiceRowPreview() {
    PreviewScreen {
        LearnRunChoiceRow("처음 달려요", selected = true, onClick = {})
        LearnRunChoiceRow("예전에 달렸어요", selected = false, onClick = {}, description = "한 달에 몇 번 가볍게 달려요")
        LearnRunChoiceRow("지금도 달려요", selected = false, onClick = {}, enabled = false)
    }
}

@Preview(name = "라디오 · 체크 칸 · 칩")
@Composable
private fun LearnRunSelectionMarksPreview() {
    PreviewScreen {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.lg)) {
            LearnRunRadioMark(selected = true)
            LearnRunRadioMark(selected = false)
            LearnRunCheckBox(checked = true)
            LearnRunCheckBox(checked = false)
            LearnRunCheckBox(checked = false, enabled = false)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            LearnRunChoiceChip("5km", selected = false, onClick = {})
            LearnRunChoiceChip("10km", selected = true, onClick = {})
            LearnRunChoiceChip("3", selected = false, onClick = null, numeric = true)
        }
    }
}
