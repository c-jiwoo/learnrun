package com.learnrun.feature.records.list

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.records.RecordsRewards

data class RecordsHeaderState(
    val weeklyCompleted: Int? = null,
    val weeklyTarget: Int? = null,
    val rewards: RecordsRewards? = null,
)

@Composable
fun RecordsHeader(state: RecordsHeaderState) {
    LearnRunCard(Modifier.testTag("records_header")) {
        Text(
            if (state.weeklyCompleted != null && state.weeklyTarget != null) {
                "이번 주 ${state.weeklyCompleted}/${state.weeklyTarget}회 완료"
            } else {
                "이번 주 진행 정보 없음"
            },
            style = LearnRunTheme.typography.title,
            color = LearnRunTheme.colors.textPrimary,
        )
        Text(
            "누적 XP ${state.rewards?.totalXp?.let { "${it}XP" } ?: "정보 없음"}",
            style = LearnRunTheme.typography.body,
            color = LearnRunTheme.colors.textSecondary,
        )
        Text(
            "현재 연속 ${state.rewards?.currentStreak?.let { "${it}주" } ?: "정보 없음"} · " +
                "최고 연속 ${state.rewards?.bestStreak?.let { "${it}주" } ?: "정보 없음"}",
            style = LearnRunTheme.typography.bodySmall,
            color = LearnRunTheme.colors.textSecondary,
        )
    }
}
