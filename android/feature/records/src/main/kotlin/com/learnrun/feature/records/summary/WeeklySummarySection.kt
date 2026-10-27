package com.learnrun.feature.records.summary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunInsetTile
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.records.WeeklySummary
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.feature.records.RecordStat
import com.learnrun.feature.records.RecordsCardTitle
import com.learnrun.feature.records.RecordsIsoBlock
import com.learnrun.feature.records.RecordsPaceTrack
import com.learnrun.feature.records.RecordsSignpost
import com.learnrun.feature.records.distanceText
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.list.RecordsEmptyGuide
import com.learnrun.feature.records.list.RecordsEntry
import com.learnrun.feature.records.list.RecordsMessage
import com.learnrun.feature.records.paceText
import com.learnrun.feature.records.recordsZone
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToLong

// 구간 막대 길이. 가장 느린 구간이 막대의 이 비율까지 차도록 맞춘다.
private const val SLOWEST_FILL = 0.7f

/**
 * 기록 탭 요약 카드 묶음: 최근 7일 네 칸, 1km 구간 평균 페이스, 이번 주 달린 날 블록.
 * [showGuide]가 false면 이번 주 카드 안의 첫 측정 안내를 빼고(위에서 따로 보일 때) 나머지는 그대로 둔다.
 */
@Composable
fun WeeklySummarySection(
    state: SummaryState,
    entry: RecordsEntry?,
    onContinue: (RecordsEntry) -> Unit,
    modifier: Modifier = Modifier,
    showGuide: Boolean = true,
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
                WeekCard(summary, entry, onContinue, showGuide)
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
        RecordsCardTitle("최근 7일", trailing = "${summary.runCount}회 달림")
        if (summary.runCount == 0) {
            RecordsMessage("최근 7일 기록이 없어요")
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                StatTile("1회 평균 거리", distanceText(summary.avgDistanceMeters), Modifier.weight(1f))
                StatTile("1회 평균 이동 시간", durationText(summary.avgMovingMs?.roundToLong()), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                StatTile("합산 평균 페이스", paceText(summary.aggregatePaceSecPerKm), Modifier.weight(1f), accent = true)
                StatTile(
                    "가중 평균 케이던스",
                    summary.weightedCadenceSpm?.let { String.format(Locale.KOREA, "%.1f SPM", it) } ?: "측정 안 됨",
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

@Composable
private fun WeekCard(
    summary: WeeklySummary,
    entry: RecordsEntry?,
    onContinue: (RecordsEntry) -> Unit,
    showGuide: Boolean,
) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    val zone = recordsZone(entry?.currentStageNumber)
    val completed = summary.weeklyCompleted
    val target = summary.weeklyTarget
    LearnRunCard(
        Modifier.fillMaxWidth().testTag("records_week_card"),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        RecordsCardTitle(
            "이번 주",
            trailing = if (completed != null && target != null) "$completed/${target}회 완료" else null,
            trailingColor = colors.primaryText,
            trailingStrong = true,
        )
        val days = summary.dailyDistances
        val description =
            "이번 주 요일별 거리" +
                days.joinToString(
                    "",
                ) { ". ${it.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.KOREAN)}: ${distanceText(it.meters)}" }
        val ran = days.filter { it.meters > 0 }
        val remaining = if (completed != null && target != null) (target - completed).coerceAtLeast(0) else 0
        Row(
            Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            ran.forEach { day ->
                WeekDay(
                    day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.KOREAN),
                    distanceText(day.meters),
                    Modifier.weight(1f),
                ) {
                    RecordsIsoBlock(zone.islandTop, zone.islandLip, zone.islandSoil)
                }
            }
            if (remaining > 0) {
                WeekDay("남은 ${remaining}회", null, Modifier.weight(1f), accent = true) {
                    RecordsIsoBlock(zone.islandTop, zone.islandLip, zone.islandSoil, dashed = true)
                }
            }
            if (ran.isEmpty() && remaining == 0) {
                RecordsMessage("이번 주에는 아직 달리지 않았어요")
            }
        }
        if (completed == null || target == null) {
            if (entry?.readiness == StageReadiness.READY) RecordsMessage("이번 주 진행 정보를 불러오지 못했어요")
        }
        entry?.currentStageNumber?.let {
            Text("현재 난이도 · ${it}단계", style = LearnRunTheme.typography.caption, color = colors.textSecondary)
        }
        if (showGuide && entry != null && (entry.pending != null || entry.readiness != StageReadiness.READY)) {
            RecordsEmptyGuide(entry) { onContinue(entry) }
        }
    }
}

@Composable
private fun WeekDay(
    label: String,
    value: String?,
    modifier: Modifier,
    accent: Boolean = false,
    block: @Composable () -> Unit,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        block()
        Text(
            label,
            style = LearnRunTheme.typography.label,
            color = if (accent) LearnRunTheme.colors.primaryText else LearnRunTheme.colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = LearnRunTheme.spacing.xs),
        )
        if (value != null) Text(value, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
    }
}
