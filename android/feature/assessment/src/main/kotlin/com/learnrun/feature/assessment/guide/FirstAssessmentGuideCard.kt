package com.learnrun.feature.assessment.guide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
    LearnRunCard(
        modifier = modifier.fillMaxWidth().testTag(FirstAssessmentGuideTestTags.CARD),
        contentPadding = PaddingValues(AssessmentDimens.cardPadding),
        verticalArrangement = Arrangement.spacedBy(AssessmentDimens.itemGap),
    ) {
        // LearnRunCard는 글자색을 정하지 않아 Material Card가 주던 본문 색을 토큰으로 준다.
        CompositionLocalProvider(LocalContentColor provides LearnRunTheme.colors.textPrimary) { GuideContent(plan) }
    }
}

@Composable
private fun GuideContent(plan: AssessmentPlan) {
    val first = plan.type == MeasurementType.FIRST
    Text(
        text = stringResource(if (first) R.string.assessment_guide_title_first else R.string.assessment_guide_title_reassess),
        style = MaterialTheme.typography.titleMedium,
    )
    // 러닝 경험과 관계없이 같은 측정이다(FR-001, 2026-11-09).
    Text(text = stringResource(R.string.assessment_guide_comfortable), style = MaterialTheme.typography.bodyLarge)
    HorizontalDivider()
    Text(text = stringResource(R.string.assessment_guide_end_title), style = MaterialTheme.typography.labelLarge)
    EndCondition(stringResource(R.string.assessment_guide_end_user))
    EndCondition(stringResource(R.string.assessment_guide_end_stop))
    plan.endTarget?.let { target ->
        val value =
            when (target) {
                is EndTarget.Duration -> durationText(target.durationMs)
                is EndTarget.Distance -> AssessmentFormat.goalDistance(target.distanceMeters)
            }
        EndCondition(stringResource(R.string.assessment_guide_end_goal, value, (AssessmentRules.MIN_MOVING_MS / 60_000).toInt()))
    }
    EndCondition(stringResource(R.string.assessment_guide_end_safety, (plan.safetyLimitMs / 60_000).toInt()))
    if (first) {
        Text(
            text = stringResource(R.string.assessment_guide_first),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun EndCondition(text: String) {
    Text(text = "· $text", style = MaterialTheme.typography.bodyMedium)
}
