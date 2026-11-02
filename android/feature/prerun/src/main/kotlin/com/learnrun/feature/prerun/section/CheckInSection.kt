package com.learnrun.feature.prerun.section

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceButton
import com.learnrun.core.designsystem.component.LearnRunSegmentOption
import com.learnrun.core.designsystem.component.LearnRunSegmentStyle
import com.learnrun.core.designsystem.component.LearnRunSegmented
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.prerun.model.PreRunCheckIn
import com.learnrun.feature.prerun.R
import com.learnrun.core.designsystem.R as DesignR

/** 통증과 피로도는 필수이고 통증 부위는 선택이다. 안내 시점과 저장은 ViewModel이 결정한다. */
@Composable
fun CheckInSection(
    value: PreRunCheckIn,
    onPain: (Boolean) -> Unit,
    onArea: (PainArea) -> Unit,
    onFatigue: (Int) -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.prerun_section_check_in),
                style = LearnRunTheme.typography.title,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (value.complete) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.xxs), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(DesignR.drawable.ic_lucide_check),
                        contentDescription = null,
                        tint = colors.successText,
                        modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
                    )
                    Text(stringResource(R.string.start_answered), style = LearnRunTheme.typography.micro, color = colors.successText)
                }
            }
            // 두 답을 모두 고르면 ViewModel이 자동으로 확인한다. "다음"은 같은 확인을 다시 부르고 달리기 방식으로 넘긴다.
            // 필수 응답 검증은 ViewModel이 한다(FR-006).
            TitleLink(
                stringResource(R.string.start_check_in_next),
                onConfirm,
                Modifier.padding(start = spacing.sm).testTag("checkin_confirm"),
            )
        }
        FieldLabel(stringResource(R.string.start_pain_question), Modifier.padding(top = spacing.md))
        LearnRunSegmented(
            options =
                listOf(
                    LearnRunSegmentOption(stringResource(R.string.start_pain_no), testTag = "checkin_pain_no"),
                    LearnRunSegmentOption(stringResource(R.string.start_pain_yes), testTag = "checkin_pain_yes"),
                ),
            selectedIndex =
                when (value.pain) {
                    false -> 0
                    true -> 1
                    null -> null
                },
            onSelect = { onPain(it == 1) },
            modifier = Modifier.padding(top = spacing.xs),
        )
        if (value.pain == true) {
            FieldLabel(stringResource(R.string.start_pain_area_question), Modifier.padding(top = spacing.lg))
            PainArea.displayOrder.chunked(2).forEach { pair ->
                Row(
                    Modifier.fillMaxWidth().padding(top = spacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    pair.forEach { area ->
                        LearnRunChoiceButton(
                            area.label(),
                            area in value.painAreas,
                            { onArea(area) },
                            Modifier.weight(1f).testTag("checkin_area_${area.name}"),
                            accent = false,
                            multiple = true,
                        )
                    }
                }
            }
        }
        FieldLabel(stringResource(R.string.start_fatigue), Modifier.padding(top = spacing.section))
        LearnRunSegmented(
            options = (1..5).map { LearnRunSegmentOption("$it", testTag = "checkin_fatigue_$it") },
            selectedIndex = value.fatigue?.minus(1),
            onSelect = { onFatigue(it + 1) },
            style = LearnRunSegmentStyle.PRIMARY,
            numeric = true,
            modifier = Modifier.padding(top = spacing.xs),
        )
        Row(Modifier.fillMaxWidth().padding(top = spacing.xxs)) {
            Text(
                stringResource(R.string.start_fatigue_low),
                style = LearnRunTheme.typography.caption,
                color = colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            Text(stringResource(R.string.start_fatigue_high), style = LearnRunTheme.typography.caption, color = colors.textSecondary)
        }
    }
}

@Composable
private fun FieldLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text, style = LearnRunTheme.typography.labelSmall, color = LearnRunTheme.colors.textSecondary, modifier = modifier)
}

private fun PainArea.label(): String =
    when (this) {
        PainArea.KNEE -> "무릎"
        PainArea.ANKLE -> "발목"
        PainArea.SOLE -> "발바닥"
        PainArea.SHIN -> "정강이"
        PainArea.CALF -> "종아리"
        PainArea.THIGH -> "허벅지"
        PainArea.LOWER_BACK -> "허리"
        PainArea.OTHER -> "기타"
    }
