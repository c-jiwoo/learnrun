package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 결과·기록 상세의 시간 보조 설명. 값의 계산과 단위 포맷은 호출하는 화면이 맡는다. */
@Composable
fun LearnRunTimeSummary(
    totalTime: String?,
    restTime: String?,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
        TimeNote(stringResource(R.string.run_time_moving_explanation))
        totalTime?.let { TimeNote(stringResource(R.string.run_time_total_value, it)) }
        restTime?.let { TimeNote(stringResource(R.string.run_time_rest_value, it)) }
    }
}

/** 완료 여부는 저장된 값을 표시한다. 스테이지 통과 배지와 별개로 목표·인정량을 보여 준다. */
@Composable
fun LearnRunGoalProgress(
    isDuration: Boolean,
    target: String,
    actual: String?,
    achieved: Boolean?,
    modifier: Modifier = Modifier,
) {
    val state =
        stringResource(
            when (achieved) {
                true -> R.string.run_goal_achieved
                false -> R.string.run_goal_not_achieved
                null -> R.string.run_goal_unknown
            },
        )
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
        Text(
            stringResource(if (isDuration) R.string.run_goal_time_value else R.string.run_goal_distance_value, target, state),
            style = LearnRunTheme.typography.label,
            color = LearnRunTheme.colors.textPrimary,
        )
        actual?.let {
            TimeNote(stringResource(if (isDuration) R.string.run_goal_time_actual else R.string.run_goal_distance_actual, it))
        }
    }
}

@Composable
private fun TimeNote(text: String) {
    Text(text, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
}

@Preview
@Composable
private fun TimeSummaryPreview() {
    LearnRunTheme {
        LearnRunCard {
            LearnRunGoalProgress(true, "10:00", "10:00", true)
            LearnRunTimeSummary("10:20", "0:20")
        }
    }
}

@Preview
@Composable
private fun UnknownGoalPreview() {
    LearnRunTheme {
        LearnRunCard {
            LearnRunGoalProgress(false, "2.00km", null, null)
            LearnRunTimeSummary("6:30", null)
        }
    }
}

@Preview
@Composable
private fun UnmetTimeGoalPreview() {
    LearnRunTheme {
        LearnRunCard {
            LearnRunGoalProgress(true, "20:00", "10:00", false)
            LearnRunTimeSummary("25:00", "5:00")
        }
    }
}
