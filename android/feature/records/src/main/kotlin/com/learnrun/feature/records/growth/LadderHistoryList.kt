package com.learnrun.feature.records.growth

import androidx.compose.runtime.Composable
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.feature.records.goalText
import com.learnrun.feature.records.list.RecordsMessage

@Composable
fun LadderHistoryList(history: List<LadderReplacementHistory>) {
    LearnRunCard {
        GrowthTitle("스테이지 구성 교체 이력")
        RecordsMessage("교체 전 기록도 그대로 남아 있어요")
        if (history.isEmpty()) RecordsMessage("스테이지 구성 교체 이력이 없어요")
        history.sortedBy { it.appliedAt }.forEach { replacement ->
            RecordsMessage("적용 주 ${replacement.appliedWeek} · 시작 스테이지 ${replacement.newStartStageNumber}")
            RecordsMessage("${axisLabel(replacement.newAxis)} · ${goalText(replacement.newGoal)}")
        }
    }
}
