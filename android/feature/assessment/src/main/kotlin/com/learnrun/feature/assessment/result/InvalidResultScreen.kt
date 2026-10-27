package com.learnrun.feature.assessment.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.InvalidTip
import com.learnrun.feature.assessment.AssessmentDimens
import com.learnrun.feature.assessment.R

object InvalidResultTestTags {
    const val RETRY = "assessment_invalid_retry"
    const val EMPHASIS = "assessment_invalid_emphasis"
}

/**
 * 무효 측정 결과(FR-017·021, research R6·R12). 체감 강도를 묻지 않고 이유·해결 방법과 "다시 재기"만 준다.
 * 마지막 유효 측정 뒤 3회 이상 이어지면 반복된 사유의 해결 방법을 강조한다. 첫 유효 측정 전이면 스테이지 잠금이 그대로라고 알린다.
 */
@Composable
fun InvalidResultScreen(
    state: AssessmentResultUiState.Invalid,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(AssessmentDimens.screenPadding),
        verticalArrangement = Arrangement.spacedBy(AssessmentDimens.sectionGap),
    ) {
        Text(text = stringResource(R.string.assessment_invalid_title), style = MaterialTheme.typography.headlineSmall)
        Text(text = stringResource(reasonText(state.reason)), style = MaterialTheme.typography.titleMedium)
        if (state.saveFailed) {
            Text(
                text = stringResource(R.string.assessment_result_save_failed),
                style = LearnRunTheme.typography.body,
                color = LearnRunTheme.colors.cautionText,
            )
        }
        val advice = state.advice
        if (advice.emphasis) {
            Card(
                shape = RoundedCornerShape(AssessmentDimens.largeCardRadius),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth().testTag(InvalidResultTestTags.EMPHASIS),
            ) {
                Column(
                    modifier = Modifier.padding(AssessmentDimens.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(AssessmentDimens.itemGap),
                ) {
                    Text(
                        text = stringResource(R.string.assessment_invalid_streak, advice.streak),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = stringResource(tipText(advice.tip, emphasis = true)),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        } else {
            Text(text = stringResource(tipText(advice.tip, emphasis = false)), style = MaterialTheme.typography.bodyLarge)
        }
        if (state.firstMeasurement) {
            Text(
                text = stringResource(R.string.assessment_invalid_locked),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LearnRunPrimaryButton(
            text = stringResource(if (state.saveFailed) R.string.assessment_invalid_retry_save else R.string.assessment_invalid_retry),
            onClick = onRetry,
            modifier = Modifier.heightIn(min = AssessmentDimens.primaryButtonHeight).testTag(InvalidResultTestTags.RETRY),
        )
    }
}

private fun reasonText(reason: InvalidReason?): Int =
    when (reason) {
        InvalidReason.PERMISSION_REVOKED -> R.string.assessment_invalid_reason_permission
        InvalidReason.POOR_GPS -> R.string.assessment_invalid_reason_poor_gps
        InvalidReason.SHORT_MOVING_TIME -> R.string.assessment_invalid_reason_short_time
        InvalidReason.SHORT_DISTANCE -> R.string.assessment_invalid_reason_short_distance
        null -> R.string.assessment_invalid_reason_unknown
    }

private fun tipText(
    tip: InvalidTip,
    emphasis: Boolean,
): Int =
    when (tip) {
        InvalidTip.ENABLE_PERMISSION -> R.string.assessment_invalid_tip_permission
        InvalidTip.OPEN_SKY -> if (emphasis) R.string.assessment_invalid_tip_open_sky_emphasis else R.string.assessment_invalid_tip_open_sky
        InvalidTip.WALKING_IS_NOT_STOP -> R.string.assessment_invalid_tip_walking
        InvalidTip.RUN_LONGER -> R.string.assessment_invalid_tip_run_longer
        InvalidTip.RUN_FARTHER -> R.string.assessment_invalid_tip_run_farther
    }
