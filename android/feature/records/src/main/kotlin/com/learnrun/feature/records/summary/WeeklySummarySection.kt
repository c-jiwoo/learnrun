package com.learnrun.feature.records.summary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.learnrun.core.designsystem.chart.BarChart
import com.learnrun.core.designsystem.chart.BarChartItem
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.feature.records.distanceText
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.list.RecordsEmptyGuide
import com.learnrun.feature.records.list.RecordsEntry
import com.learnrun.feature.records.list.RecordsMessage
import com.learnrun.feature.records.paceText
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToLong

@Composable
fun WeeklySummarySection(
    state: SummaryState,
    entry: RecordsEntry?,
    onContinue: (RecordsEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val summary = state.summary
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.section)) {
        when {
            state.failed -> {
                RecordsMessage("요약을 불러오지 못했어요. 화면을 다시 열어 주세요")
            }

            summary == null -> {
                RecordsMessage("요약을 불러오고 있어요")
            }

            else -> {
                LearnRunCard(Modifier.testTag("records_seven_day_card")) {
                    SummaryTitle("최근 7일")
                    RecordsMessage("${summary.window.from} ~ ${summary.window.to}")
                    if (summary.runCount == 0) {
                        RecordsMessage("최근 7일 기록이 없어요")
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
                            SummaryMetric("1회 평균 거리", distanceText(summary.avgDistanceMeters), Modifier.weight(1f))
                            SummaryMetric("1회 평균 이동 시간", durationText(summary.avgMovingMs?.roundToLong()), Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
                            SummaryMetric("합산 평균 페이스", paceText(summary.aggregatePaceSecPerKm), Modifier.weight(1f))
                            SummaryMetric(
                                "가중 평균 케이던스",
                                summary.weightedCadenceSpm?.let { String.format(Locale.KOREA, "%.1f SPM", it) } ?: "측정 안 됨",
                                Modifier.weight(1f),
                            )
                        }
                    }
                }
                LearnRunCard(Modifier.testTag("records_week_card")) {
                    SummaryTitle("이번 주")
                    RecordsMessage("${summary.weekStart} ~ ${summary.weekStart.plusDays(6)}")
                    if (summary.weeklyCompleted != null && summary.weeklyTarget != null) {
                        SummaryTitle("이번 주 ${summary.weeklyCompleted}/${summary.weeklyTarget}회 완료")
                    } else if (entry?.readiness == StageReadiness.READY) {
                        RecordsMessage("이번 주 진행 정보를 불러오지 못했어요")
                    }
                    entry?.currentStageNumber?.let { RecordsMessage("현재 난이도 · ${it}단계") }
                    if (entry != null && (entry.pending != null || entry.readiness != StageReadiness.READY)) {
                        RecordsEmptyGuide(entry) { onContinue(entry) }
                    }
                }
                LearnRunCard {
                    SummaryTitle("1km 구간별 평균 페이스")
                    if (summary.splitPaces.isEmpty()) {
                        RecordsMessage("완성된 1km 구간 기록이 없어요")
                    } else {
                        BarChart(
                            summary.splitPaces.map { BarChartItem("${it.index + 1}km", it.paceSecPerKm) },
                            "1km 구간별 평균 페이스",
                            valueFormatter = ::paceText,
                        )
                    }
                }
                LearnRunCard {
                    SummaryTitle("이번 주 요일별 거리")
                    BarChart(
                        summary.dailyDistances.map {
                            BarChartItem(it.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.KOREAN), it.meters)
                        },
                        "이번 주 요일별 거리",
                        valueFormatter = ::distanceText,
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryTitle(text: String) {
    Text(text, style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
}

@Composable
private fun SummaryMetric(
    label: String,
    value: String,
    modifier: Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
        Text(label, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
        Text(value, style = LearnRunTheme.typography.numberSmall, color = LearnRunTheme.colors.textStrong)
    }
}
