package com.learnrun.feature.assessment.hud

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunConfirmDialog
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTextStyles
import com.learnrun.core.domain.assessment.AssessmentRules
import com.learnrun.core.domain.assessment.model.AssessmentHudState
import com.learnrun.core.domain.assessment.model.Remaining
import com.learnrun.feature.assessment.AssessmentDimens
import com.learnrun.feature.assessment.AssessmentFormat
import com.learnrun.feature.assessment.R
import com.learnrun.feature.assessment.durationText

object AssessmentHudTestTags {
    const val HUD = "assessment_hud"
    const val STOP = "assessment_hud_stop"
    const val STOPPED = "assessment_hud_stopped"
    const val STOP_CONFIRM = "assessment_hud_stop_confirm"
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
        Metric(label = stringResource(R.string.assessment_hud_moving), value = time.elapsed(state.movingMs), large = true)
        // 멈추면 20초 멈춤으로 측정이 끝나기까지 남은 초를 보인다(019 FR-008). 일시정지 중에는 세지 않아 보이지 않는다.
        state.stopEndsInMs?.let { endsIn ->
            LearnRunTag(
                text = stringResource(R.string.assessment_hud_stopped, ((endsIn + MS_PER_SECOND - 1) / MS_PER_SECOND).toInt()),
                tone = LearnRunTagTone.NEUTRAL,
                modifier = Modifier.testTag(AssessmentHudTestTags.STOPPED),
            )
        }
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

                    is Remaining.MinimumMoving -> {
                        stringResource(
                            R.string.assessment_hud_remaining_minimum,
                            (AssessmentRules.MIN_MOVING_MS / 60_000).toInt(),
                            durationText(remaining.remainingMs),
                        )
                    }
                },
            style = MaterialTheme.typography.titleMedium,
        )
        // 이동 10분 전에 끝내면 무효라(FR-009), 바로 끝내지 않고 한 번 묻는다. 10분이 지나면 지금처럼 바로 끝낸다(S15P31E104-575).
        var confirmStop by rememberSaveable { mutableStateOf(false) }
        val shortBy = AssessmentRules.MIN_MOVING_MS - state.movingMs
        LearnRunPrimaryButton(
            text = stringResource(R.string.assessment_hud_stop),
            onClick = { if (shortBy > 0) confirmStop = true else onStop() },
            modifier = Modifier.heightIn(min = AssessmentDimens.primaryButtonHeight).testTag(AssessmentHudTestTags.STOP),
        )
        if (confirmStop) {
            LearnRunConfirmDialog(
                title = stringResource(R.string.assessment_hud_stop_confirm_title),
                message = stringResource(R.string.assessment_hud_stop_confirm_body, durationText(shortBy.coerceAtLeast(0))),
                confirmText = stringResource(R.string.assessment_hud_stop_confirm_end),
                dismissText = stringResource(R.string.assessment_hud_stop_confirm_continue),
                onConfirm = {
                    confirmStop = false
                    onStop()
                },
                onDismiss = { confirmStop = false },
                destructive = true,
                modifier = Modifier.testTag(AssessmentHudTestTags.STOP_CONFIRM),
            )
        }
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

private const val MS_PER_SECOND = 1_000L
