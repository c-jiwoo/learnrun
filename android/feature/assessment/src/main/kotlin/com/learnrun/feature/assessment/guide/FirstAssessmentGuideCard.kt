package com.learnrun.feature.assessment.guide

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.diorama.SettingsKey
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.AssessmentRules
import com.learnrun.core.domain.assessment.model.AssessmentPlan
import com.learnrun.core.domain.assessment.model.EndTarget
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.feature.assessment.AssessmentDimens
import com.learnrun.feature.assessment.AssessmentFormat
import com.learnrun.feature.assessment.R
import com.learnrun.feature.assessment.durationText
import com.learnrun.core.designsystem.R as DesignR

object FirstAssessmentGuideTestTags {
    const val CARD = "assessment_guide_card"
}

/**
 * 005 측정 모드 시작 화면 상단에 붙이는 첫 측정 안내 카드(US1 AS1, FR-001·002). 붙이는 일은 005가 한다.
 * 타이머 키와 제목, 종료 조건 줄(직접 끝내기·멈춤·목표·안전 상한)을 아이콘과 함께 보여 주고, 첫 측정이면 맨 아래에 안내 띠를 붙인다.
 * 목표에 거리·시간이 없으면 목표 줄만 빠진다(2026-11-16). 2026-11-17 S15P31E104-659에서 편한 속도 안내·소제목·글머리를 빼고 이 구성으로 바꿨다.
 * 스테이지 순서·목표 페이스 범위는 넣지 않는다(005 FR-001). 러닝 준비 화면의 다른 카드와 같은 흰 카드로 둔다.
 */
@Composable
fun FirstAssessmentGuideCard(
    plan: AssessmentPlan,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    val first = plan.type == MeasurementType.FIRST
    val conditions =
        buildList {
            add(EndConditionLine(DesignR.drawable.ic_lucide_hand, AnnotatedString(stringResource(R.string.assessment_guide_end_user))))
            add(
                EndConditionLine(
                    DesignR.drawable.ic_lucide_pause,
                    emphasized(R.string.assessment_guide_end_stop, durationText(AssessmentRules.STOP_END_MS)),
                ),
            )
            plan.endTarget?.let { target ->
                val line =
                    when (target) {
                        is EndTarget.Duration -> {
                            emphasized(
                                R.string.assessment_guide_end_goal_duration,
                                durationText(target.durationMs),
                                withObjectParticle = true,
                            )
                        }

                        is EndTarget.Distance -> {
                            emphasized(
                                R.string.assessment_guide_end_goal_distance,
                                AssessmentFormat.goalDistance(target.distanceMeters),
                                withObjectParticle = true,
                            )
                        }
                    }
                add(EndConditionLine(DesignR.drawable.ic_lucide_flag, line))
            }
            add(
                EndConditionLine(
                    DesignR.drawable.ic_lucide_shield,
                    emphasized(
                        R.string.assessment_guide_end_safety,
                        stringResource(R.string.assessment_minutes, (plan.safetyLimitMs / 60_000).toInt()),
                    ),
                ),
            )
        }
    LearnRunCard(
        modifier = modifier.fillMaxWidth().testTag(FirstAssessmentGuideTestTags.CARD),
        contentPadding = PaddingValues(AssessmentDimens.cardPadding),
        verticalArrangement = Arrangement.spacedBy(AssessmentDimens.itemGap),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            SettingsKey(icon = DesignR.drawable.ic_lucide_timer, tone = SettingsKeyTone.PRIMARY)
            Text(
                text = stringResource(if (first) R.string.assessment_guide_title_first else R.string.assessment_guide_title_reassess),
                style = typography.title,
                color = colors.textPrimary,
                modifier = Modifier.semantics { heading() },
            )
        }
        Column {
            conditions.forEachIndexed { index, line ->
                if (index > 0) HorizontalDivider(color = colors.line)
                EndCondition(line)
            }
        }
        if (first) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceTint, LearnRunTheme.shapes.badge)
                        .padding(horizontal = spacing.md, vertical = spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Icon(
                    painter = painterResource(DesignR.drawable.ic_lucide_info),
                    contentDescription = null,
                    modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
                    tint = colors.primaryText,
                )
                Text(text = stringResource(R.string.assessment_guide_first), style = typography.bodySmall, color = colors.primaryText)
            }
        }
    }
}

private data class EndConditionLine(
    @param:DrawableRes val icon: Int,
    val text: AnnotatedString,
)

@Composable
private fun EndCondition(line: EndConditionLine) {
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = LearnRunTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
    ) {
        Box(
            modifier = Modifier.size(sizes.checkbox).background(colors.surfaceSunken, LearnRunTheme.shapes.checkbox),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(line.icon),
                contentDescription = null,
                modifier = Modifier.size(sizes.iconSmall),
                tint = colors.textStrong,
            )
        }
        Text(text = line.text, style = LearnRunTheme.typography.body, color = colors.textPrimary)
    }
}

/** 문구의 %1$s 자리에 [value]를 넣고 값만 강조한다. [withObjectParticle]이면 값 뒤에 을/를을 붙인다(조사는 강조하지 않는다). */
@Composable
private fun emphasized(
    template: Int,
    value: String,
    withObjectParticle: Boolean = false,
): AnnotatedString {
    val argument = if (withObjectParticle) value + objectParticle(value) else value
    val full = stringResource(template, argument)
    val style = SpanStyle(color = LearnRunTheme.colors.primaryText, fontWeight = FontWeight.ExtraBold)
    return buildAnnotatedString {
        append(full)
        val start = full.indexOf(argument)
        if (start >= 0) addStyle(style, start, start + value.length)
    }
}

/** 마지막 글자가 받침 있는 한글이면 "을", 아니면(받침 없음·"km"·"m" 등) "를". */
private fun objectParticle(word: String): String {
    val last = word.lastOrNull() ?: return "를"
    val hasFinal = last in '가'..'힣' && (last - '가') % 28 != 0
    return if (hasFinal) "을" else "를"
}
