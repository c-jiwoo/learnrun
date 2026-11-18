package com.learnrun.feature.records.summary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunInsetTile
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.records.WeeklySummary
import com.learnrun.feature.records.RecordStat
import com.learnrun.feature.records.RecordsCardTitle
import com.learnrun.feature.records.RecordsPaceTrack
import com.learnrun.feature.records.RecordsSignpost
import com.learnrun.feature.records.distanceText
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.list.RecordsMessage
import com.learnrun.feature.records.paceText
import java.util.Locale
import kotlin.math.roundToLong

// 구간 막대 길이. 가장 느린 구간이 막대의 이 비율까지 차도록 맞춘다.
private const val SLOWEST_FILL = 0.7f

// 최근 7일 숫자 칸의 빈 값.
private const val EMPTY_STAT = "-"

/**
 * 기록 탭 요약 카드 묶음: 최근 7일 네 칸과 1km 구간 평균 페이스.
 * 이번 주 완료 수는 맨 위 보상 칸이 보여 주므로 이번 주 카드는 따로 두지 않는다(DEC-011-13).
 */
@Composable
fun WeeklySummarySection(
    state: SummaryState,
    modifier: Modifier = Modifier,
) {
    val summary = state.summary
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.section)) {
        when {
            state.failed -> {
                RecordsMessage("요약을 불러오지 못했어요. 화면을 다시 열어 주세요")
            }

            summary == null -> {
                RecordsMessage("요약을 불러오고 있어요")
            }

            else -> {
                SevenDayCard(summary)
                SplitPaceCard(summary)
            }
        }
    }
}

@Composable
private fun SevenDayCard(summary: WeeklySummary) {
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        Modifier.fillMaxWidth().testTag("records_seven_day_card"),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        // 달린 기록이 없으면 "0회 달림"은 숨기고 아래 안내 한 줄만 둔다.
        RecordsCardTitle("최근 7일", trailing = if (summary.runCount > 0) "${summary.runCount}회 달림" else null)
        if (summary.runCount == 0) {
            RecordsMessage("최근 7일 기록이 없어요")
        } else {
            // 값이 없는 칸은 큰 숫자 자리에 "-"만 둔다(가입 화면 빈 값과 같은 표기).
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                StatTile("1회 평균 거리", summary.avgDistanceMeters?.let(::distanceText) ?: EMPTY_STAT, Modifier.weight(1f))
                StatTile("1회 평균 이동 시간", summary.avgMovingMs?.let { durationText(it.roundToLong()) } ?: EMPTY_STAT, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                StatTile("평균 페이스", summary.aggregatePaceSecPerKm?.let(::paceText) ?: EMPTY_STAT, Modifier.weight(1f), accent = true)
                StatTile(
                    "평균 케이던스",
                    summary.weightedCadenceSpm?.let { String.format(Locale.KOREA, "%.1f SPM", it) } ?: EMPTY_STAT,
                    Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    modifier: Modifier,
    accent: Boolean = false,
) {
    LearnRunInsetTile(
        modifier,
        contentPadding = PaddingValues(horizontal = LearnRunTheme.spacing.lg, vertical = LearnRunTheme.spacing.md),
    ) {
        RecordStat(
            value,
            label,
            valueStyle = LearnRunTheme.typography.numberMedium,
            valueColor = if (accent) LearnRunTheme.colors.primaryText else LearnRunTheme.colors.textPrimary,
        )
    }
}

@Composable
private fun SplitPaceCard(summary: WeeklySummary) {
    val spacing = LearnRunTheme.spacing
    val title = "1km 구간별 평균 페이스"
    LearnRunCard(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        RecordsCardTitle(title)
        if (summary.splitPaces.isEmpty()) {
            RecordsMessage("완성된 1km 구간 기록이 없어요")
        } else {
            val slowest = summary.splitPaces.maxOf { it.paceSecPerKm }
            val description = title + summary.splitPaces.joinToString("") { ". ${it.index + 1}km: ${paceText(it.paceSecPerKm)}" }
            Column(
                Modifier.clearAndSetSemantics { contentDescription = description },
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                summary.splitPaces.forEach { split ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                        RecordsSignpost("${split.index + 1}km")
                        RecordsPaceTrack(
                            fraction = (split.paceSecPerKm / slowest).toFloat() * SLOWEST_FILL,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            paceText(split.paceSecPerKm),
                            style = LearnRunTheme.typography.numberSmall,
                            color = LearnRunTheme.colors.primaryText,
                        )
                    }
                }
            }
        }
    }
}
