package com.learnrun.feature.assessment.hud

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTextStyles
import com.learnrun.core.domain.assessment.model.AssessmentHudState
import com.learnrun.core.domain.assessment.model.Remaining
import com.learnrun.core.domain.assessment.model.SegmentKind
import com.learnrun.feature.assessment.AssessmentDimens
import com.learnrun.feature.assessment.AssessmentFormat
import com.learnrun.feature.assessment.R
import com.learnrun.feature.assessment.durationText

object AssessmentHudTestTags {
    const val HUD = "assessment_hud"
    const val STOP = "assessment_hud_stop"
}

/**
 * 006 추적 화면에 넣는 측정 HUD(FR-004·005). 값은 [com.learnrun.core.domain.assessment.AssessmentEndPolicy]가 낸 [state]를 그대로 보여 준다.
 * "더 이상 못 뛰겠어요"를 누르면 [onStop]을 부르고, 종료 처리는 006이 한다.
 */
@Composable
fun AssessmentHud(
    state: AssessmentHudState,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val time = LocalTimeFormatter.current
    Column(
        modifier = modifier.fillMaxWidth().padding(AssessmentDimens.screenPadding).testTag(AssessmentHudTestTags.HUD),
        verticalArrangement = Arrangement.spacedBy(AssessmentDimens.sectionGap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        state.segment?.let { segment ->
            AssistChip(
                onClick = {},
                label = {
                    Text(
                        stringResource(
                            if (segment == SegmentKind.RUN) R.string.assessment_hud_segment_run else R.string.assessment_hud_segment_walk,
                        ),
                    )
                },
            )
        }
        Metric(label = stringResource(R.string.assessment_hud_elapsed), value = time.elapsed(state.elapsedMs), large = true)
        Row(horizontalArrangement = Arrangement.spacedBy(AssessmentDimens.sectionGap)) {
            Metric(label = stringResource(R.string.assessment_hud_distance), value = AssessmentFormat.kilometers(state.distanceMeters))
            Metric(label = stringResource(R.string.assessment_hud_pace), value = time.pace(state.currentPaceSecPerKm))
        }
        Text(
            text =
                when (val remaining = state.remaining) {
                    is Remaining.GoalDuration -> {
                        stringResource(R.string.assessment_hud_remaining_goal, durationText(remaining.remainingMs))
                    }

                    is Remaining.GoalDistance -> {
                        stringResource(R.string.assessment_hud_remaining_goal, AssessmentFormat.kilometers(remaining.remainingMeters))
                    }

                    is Remaining.SafetyLimit -> {
                        stringResource(R.string.assessment_hud_remaining_safety, durationText(remaining.remainingMs))
                    }
                },
            style = MaterialTheme.typography.titleMedium,
        )
        LearnRunPrimaryButton(
            text = stringResource(R.string.assessment_hud_stop),
            onClick = onStop,
            modifier = Modifier.heightIn(min = AssessmentDimens.primaryButtonHeight).testTag(AssessmentHudTestTags.STOP),
        )
    }
}

@Composable
private fun Metric(
    label: String,
    value: String,
    large: Boolean = false,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, style = if (large) LearnRunTextStyles.metricLarge else LearnRunTextStyles.metricMedium)
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
