package com.learnrun.feature.report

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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunInfoCardTitle
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme

object PerceivedExertionTestTags {
    const val CHOSEN = "report_exertion_chosen"

    fun option(level: Int): String = "report_exertion_$level"
}

/**
 * 체감 강도 5단계(T051, FR-014). 거뜬해요(1)·괜찮아요(2)·적당해요(3)·힘들어요(4)·한계예요(5) 중 하나를 숫자 키로 고른다.
 * 한 번 고르면 바꿀 수 없어(2026-11-16) [selected]가 있으면 다섯 키를 그대로 두고 고른 키만 눌린 주요 색으로, 나머지는 흐리게 그리며
 * 더 누를 수 없다(2026-11-17, 예전에는 "3 · 적당해요" 한 줄만 보였다).
 * 고르면 [onSelect]로 값을 넘기고, 저장과 다시 그리기는 부르는 쪽이 한다. 결과 화면과 기록 상세가 같이 쓴다.
 */
@Composable
fun PerceivedExertionPicker(
    selected: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    LearnRunCard(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.lg)) {
        val title = stringResource(R.string.report_exertion_card_title)
        val chosen = selected?.takeIf { it in 1..EXERTION_LABELS.size }
        if (chosen != null) {
            LearnRunInfoCardTitle(title = title)
        } else {
            LearnRunInfoCardTitle(title = title, trailing = stringResource(R.string.report_exertion_title))
        }
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
        ) {
            EXERTION_LABELS.forEachIndexed { index, label ->
                val level = index + 1
                ExertionKey(
                    level = level,
                    label = stringResource(label),
                    selected = level == chosen,
                    locked = chosen != null,
                    onSelect = { onSelect(level) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 숫자와 이름이 있는 키 한 칸. 고른 키는 주요 색 키가 눌린 채로 내려앉는다. [locked]면 누를 수 없고, 고르지 않은 키는 흐린 평면으로 그린다. */
@Composable
private fun ExertionKey(
    level: Int,
    label: String,
    selected: Boolean,
    locked: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    val elevation = LearnRunTheme.elevation
    val shape = LearnRunTheme.shapes.key
    // 고른 키는 누른 키처럼 lip을 줄이고 면을 그 차이만큼 내린다.
    val keycap = if (selected) elevation.primary.copy(lip = elevation.primary.pressedLip) else elevation.key
    val sink = elevation.key.lip - keycap.lip
    val dimmed = locked && !selected
    val content =
        when {
            selected -> colors.onAccent
            dimmed -> colors.textSecondary
            else -> colors.textPrimary
        }
    val keyed =
        if (dimmed) {
            modifier
        } else {
            modifier
                .graphicsLayer { translationY = if (selected) sink.toPx() else 0f }
                .keycap(shape, if (selected) colors.primaryLip else colors.keyLip, keycap)
        }
    Column(
        modifier =
            keyed
                .clip(shape)
                .background(
                    when {
                        selected -> colors.primary.brush()
                        dimmed -> SolidColor(colors.surfaceSunken)
                        else -> SolidColor(colors.surface)
                    },
                ).selectable(selected = selected, enabled = !locked, onClick = onSelect, role = Role.RadioButton)
                .heightIn(min = LearnRunTheme.sizes.touchTarget)
                .padding(vertical = LearnRunTheme.spacing.md)
                .testTag(if (selected) PerceivedExertionTestTags.CHOSEN else PerceivedExertionTestTags.option(level)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
    ) {
        Text(text = level.toString(), style = LearnRunTheme.typography.numberMedium, color = content)
        // 색만으로 고른 값을 알리지 않게 굵기도 바꾼다.
        Text(
            text = label,
            style = if (selected) LearnRunTheme.typography.micro else LearnRunTheme.typography.caption,
            color =
                when {
                    selected -> colors.onAccent
                    dimmed -> colors.textSecondary
                    else -> colors.textStrong
                },
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

private val EXERTION_LABELS =
    listOf(
        R.string.report_exertion_1,
        R.string.report_exertion_2,
        R.string.report_exertion_3,
        R.string.report_exertion_4,
        R.string.report_exertion_5,
    )
