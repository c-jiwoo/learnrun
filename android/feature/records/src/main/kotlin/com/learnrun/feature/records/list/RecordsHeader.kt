package com.learnrun.feature.records.list

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.records.RecordsRewards
import java.text.NumberFormat
import java.util.Locale
import com.learnrun.core.designsystem.R as DesignR

data class RecordsHeaderState(
    val weeklyCompleted: Int? = null,
    val weeklyTarget: Int? = null,
    val rewards: RecordsRewards? = null,
)

internal const val MISSING = "정보 없음"

/** 기록 탭 위 세 칸: 누적 XP, 지금·최고 연속, 이번 주 완료 수. 값이 없으면 칸마다 "정보 없음"을 쓴다. */
@Composable
fun RecordsHeader(
    state: RecordsHeaderState,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val rewards = state.rewards
    Row(
        modifier.fillMaxWidth().testTag("records_header"),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
    ) {
        HeaderChip(
            value = rewards?.totalXp?.let { AnnotatedString(NumberFormat.getIntegerInstance(Locale.KOREA).format(it)) },
            label = "누적 XP",
            icon = DesignR.drawable.ic_lucide_zap,
            iconTint = colors.warning,
            modifier = Modifier.weight(1f),
        )
        HeaderChip(
            value = rewards?.currentStreak?.let { AnnotatedString("${it}주") },
            label = "연속 · 최고 ${rewards?.bestStreak?.let { "${it}주" } ?: MISSING}",
            icon = DesignR.drawable.ic_lucide_flame,
            iconTint = colors.danger.end,
            modifier = Modifier.weight(1f),
        )
        val completed = state.weeklyCompleted
        val target = state.weeklyTarget
        HeaderChip(
            value =
                if (completed != null && target != null) {
                    buildAnnotatedString {
                        append(completed.toString())
                        withStyle(SpanStyle(color = colors.textDisabled)) { append("/$target") }
                    }
                } else {
                    null
                },
            label = "이번 주 완료",
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun HeaderChip(
    value: AnnotatedString?,
    label: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    iconTint: Color = Color.Unspecified,
) {
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        modifier.semantics(mergeDescendants = true) {},
        contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.xxs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.xxs)) {
            if (icon != null && value != null) {
                Icon(painterResource(icon), contentDescription = null, tint = iconTint, modifier = Modifier.size(LearnRunTheme.sizes.icon))
            }
            if (value != null) {
                Text(value, style = LearnRunTheme.typography.numberMedium, color = LearnRunTheme.colors.textPrimary, maxLines = 1)
            } else {
                Text(MISSING, style = LearnRunTheme.typography.label, color = LearnRunTheme.colors.textSecondary, maxLines = 1)
            }
        }
        Text(label, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary, maxLines = 1)
    }
}
