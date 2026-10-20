package com.learnrun.feature.assessment.guide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.domain.assessment.model.AssessmentPlan
import com.learnrun.core.domain.assessment.model.EndTarget
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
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
 * 측정 방식, 종료 조건 네 가지, 안전 상한, 목표가 없을 때의 안내를 보여 준다. 스테이지 순서·목표 페이스 범위는 넣지 않는다(005 FR-001).
 */
@Composable
fun FirstAssessmentGuideCard(
    plan: AssessmentPlan,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth().testTag(FirstAssessmentGuideTestTags.CARD),
        shape = RoundedCornerShape(AssessmentDimens.largeCardRadius),
    ) {
        Column(
            modifier = Modifier.padding(AssessmentDimens.cardPadding),
            verticalArrangement = Arrangement.spacedBy(AssessmentDimens.itemGap),
        ) {
            val first = plan.type == MeasurementType.FIRST
            Text(
                text = stringResource(if (first) R.string.assessment_guide_title_first else R.string.assessment_guide_title_reassess),
                style = MaterialTheme.typography.titleMedium,
            )
            when (plan.configuration) {
                AssessmentConfiguration.WALK_RUN -> {
                    Text(text = stringResource(R.string.assessment_guide_walk_run), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = stringResource(R.string.assessment_guide_walk_run_detail),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                AssessmentConfiguration.COMFORTABLE -> {
                    Text(text = stringResource(R.string.assessment_guide_comfortable), style = MaterialTheme.typography.bodyLarge)
                }
            }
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
                EndCondition(stringResource(R.string.assessment_guide_end_goal, value))
            }
            EndCondition(stringResource(R.string.assessment_guide_end_safety, (plan.safetyLimitMs / 60_000).toInt()))
            if (plan.endTarget == null) {
                Text(
                    text = stringResource(R.string.assessment_guide_no_goal),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (first) {
                Text(
                    text = stringResource(R.string.assessment_guide_first),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun EndCondition(text: String) {
    Text(text = "· $text", style = MaterialTheme.typography.bodyMedium)
}
