package com.learnrun.feature.assessment.guide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.AssessmentRules
import com.learnrun.core.domain.assessment.model.AssessmentPlan
import com.learnrun.core.domain.assessment.model.EndTarget
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.feature.assessment.AssessmentDimens
import com.learnrun.feature.assessment.AssessmentFormat
import com.learnrun.feature.assessment.R
import com.learnrun.feature.assessment.durationText

object FirstAssessmentGuideTestTags {
    const val CARD = "assessment_guide_card"
}

/**
 * 005 측정 모드 시작 화면 상단에 붙이는 첫 측정 안내 카드(US1 AS1, FR-001·002). 붙이는 일은 005가 한다.
 * 측정 방식, 종료 조건 네 가지, 안전 상한을 보여 준다. 목표에 거리·시간이 없으면 목표 도달 조건만 빠진다(2026-11-16).
 * 스테이지 순서·목표 페이스 범위는 넣지 않는다(005 FR-001). 러닝 준비 화면의 다른 카드와 같은 흰 카드로 둔다.
 */
@Composable
fun FirstAssessmentGuideCard(
    plan: AssessmentPlan,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    LearnRunCard(
        modifier = modifier.fillMaxWidth().testTag(FirstAssessmentGuideTestTags.CARD),
        contentPadding = PaddingValues(AssessmentDimens.cardPadding),
        verticalArrangement = Arrangement.spacedBy(AssessmentDimens.itemGap),
    ) {
        val first = plan.type == MeasurementType.FIRST
        Text(
            text = stringResource(if (first) R.string.assessment_guide_title_first else R.string.assessment_guide_title_reassess),
            style = typography.title,
            color = colors.textPrimary,
        )
        // 러닝 경험과 관계없이 같은 측정이다(FR-001, 2026-11-09).
        Text(text = stringResource(R.string.assessment_guide_comfortable), style = typography.body, color = colors.textPrimary)
        HorizontalDivider(color = colors.line)
        Text(text = stringResource(R.string.assessment_guide_end_title), style = typography.label, color = colors.textPrimary)
        EndCondition(stringResource(R.string.assessment_guide_end_user))
        EndCondition(stringResource(R.string.assessment_guide_end_stop))
        plan.endTarget?.let { target ->
            val value =
                when (target) {
                    is EndTarget.Duration -> durationText(target.durationMs)
                    is EndTarget.Distance -> AssessmentFormat.goalDistance(target.distanceMeters)
                }
            // 목표가 이동 10분보다 먼저 닿을 수 있을 때(거리 목표, 10분보다 짧은 시간 목표)만 괄호를 붙인다(2026-11-16).
            val beforeMinimum = target !is EndTarget.Duration || target.durationMs < AssessmentRules.MIN_MOVING_MS
            EndCondition(
                if (beforeMinimum) {
                    stringResource(
                        R.string.assessment_guide_end_goal_after_minimum,
                        value,
                        (AssessmentRules.MIN_MOVING_MS / 60_000).toInt(),
                    )
                } else {
                    stringResource(R.string.assessment_guide_end_goal, value)
                },
            )
        }
        EndCondition(stringResource(R.string.assessment_guide_end_safety, (plan.safetyLimitMs / 60_000).toInt()))
    }
}

@Composable
private fun EndCondition(text: String) {
    Text(text = "· $text", style = LearnRunTheme.typography.bodySmall, color = LearnRunTheme.colors.textPrimary)
}
