package com.learnrun.feature.records.list

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.theme.LearnRunTheme

data class RecordsHeaderState(
    val weeklyCompleted: Int? = null,
    val weeklyTarget: Int? = null,
)

internal const val MISSING = "정보 없음"

/**
 * 기록 탭 위 "이번 주 완료" 칸. 값이 없으면 "정보 없음"을 쓴다.
 * 누적 XP·연속 칸은 홈 상단과 겹쳐 뺐다(2026-11-06).
 */
@Composable
fun RecordsHeader(
    state: RecordsHeaderState,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val completed = state.weeklyCompleted
    val target = state.weeklyTarget
    val value =
        if (completed != null && target != null) {
            buildAnnotatedString {
                append(completed.toString())
                withStyle(SpanStyle(color = colors.textDisabled)) { append("/$target") }
            }
        } else {
            null
        }
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("records_header"),
        // 양옆은 아래 누적 거리 카드와 같은 안쪽 여백이다(2026-11-16 UI 검수).
        contentPadding = PaddingValues(horizontal = spacing.cardPadding, vertical = spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "이번 주 완료",
                style = LearnRunTheme.typography.label,
                color = colors.textSecondary,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (value != null) {
                Text(value, style = LearnRunTheme.typography.numberMedium, color = colors.textPrimary, maxLines = 1)
            } else {
                Text(MISSING, style = LearnRunTheme.typography.label, color = colors.textSecondary, maxLines = 1)
            }
        }
    }
}
