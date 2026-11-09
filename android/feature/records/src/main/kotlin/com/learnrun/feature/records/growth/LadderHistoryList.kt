package com.learnrun.feature.records.growth

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.feature.records.R
import com.learnrun.feature.records.goalText
import com.learnrun.feature.records.journeyStageText
import com.learnrun.feature.records.list.RecordsMessage

/**
 * 여정 전환 이력(001 `LadderReplacementHistory`). 1.6.0부터 새 여정은 스테이지 1에서 시작하므로
 * "늘리기 여정 스테이지 30 → 줄이기 여정 스테이지 1"처럼 여정 종류와 함께 보이고 번호를 이어 붙이지 않는다(FR-014).
 * 여정이 없는 1.6.0 전 이력은 저장된 시작 번호를 여정 종류 없이 그대로 보인다.
 */
@Composable
fun LadderHistoryList(
    history: List<LadderReplacementHistory>,
    journeyKinds: Map<Id, JourneyKind> = emptyMap(),
) {
    LearnRunCard {
        GrowthTitle(stringResource(R.string.growth_transition_title))
        RecordsMessage(stringResource(R.string.growth_transition_kept))
        if (history.isEmpty()) RecordsMessage(stringResource(R.string.growth_transition_empty))
        history.sortedBy { it.appliedAt }.forEach { transition ->
            val newKind = transition.newJourneyKind
            RecordsMessage(
                if (newKind == null) {
                    stringResource(R.string.growth_transition_legacy_start, transition.newStartStageNumber)
                } else {
                    val previousKind = transition.previousJourneyId?.let { journeyKinds[it] }
                    stringResource(
                        R.string.growth_transition_stages,
                        journeyStageText(previousKind, transition.previousLastStageNumber),
                        journeyStageText(newKind, transition.newStartStageNumber),
                    )
                },
            )
            RecordsMessage(
                stringResource(
                    R.string.growth_transition_reason_week,
                    stringResource(reasonTextRes(transition.reason)),
                    transition.appliedWeek.toString(),
                ),
            )
            // 1.6.0 여정의 DISTANCE는 거리 고정이다. 여정이 없는 이력은 저장된 축 그대로 읽는다.
            val axis = if (newKind != null && transition.newAxis == Axis.DISTANCE) Axis.RECORD else transition.newAxis
            RecordsMessage(stringResource(R.string.growth_transition_axis_goal, axisLabel(axis), goalText(transition.newGoal)))
        }
    }
}

@StringRes
private fun reasonTextRes(reason: LadderReplacementReason): Int =
    when (reason) {
        LadderReplacementReason.NEXT_JOURNEY -> R.string.growth_transition_reason_next_journey
        LadderReplacementReason.REASSESSMENT -> R.string.growth_transition_reason_reassessment
        LadderReplacementReason.GOAL_CHANGE -> R.string.growth_transition_reason_goal_change
    }
