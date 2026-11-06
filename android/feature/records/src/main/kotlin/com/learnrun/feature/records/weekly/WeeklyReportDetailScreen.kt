package com.learnrun.feature.records.weekly

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunListRow
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.weeklyreport.WeeklyAi
import com.learnrun.core.domain.weeklyreport.WeeklyAiSections
import com.learnrun.core.domain.weeklyreport.WeeklyGoal
import com.learnrun.core.domain.weeklyreport.WeeklyGoalStatus
import com.learnrun.core.domain.weeklyreport.WeeklyPick
import com.learnrun.core.domain.weeklyreport.WeeklyPickRole
import com.learnrun.core.domain.weeklyreport.WeeklyPrevious
import com.learnrun.core.domain.weeklyreport.WeeklyReport
import com.learnrun.core.domain.weeklyreport.WeeklySummaryValues
import com.learnrun.core.domain.weeklyreport.WeeklyVerdict
import com.learnrun.feature.records.R
import com.learnrun.feature.records.RecordsCardTitle
import com.learnrun.feature.records.kindText
import kotlinx.coroutines.awaitCancellation
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@Composable
fun WeeklyReportDetailRoute(
    viewModel: WeeklyReportDetailViewModel,
    onBack: () -> Unit,
    onOpenRun: (RunId) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    // 화면이 실제로 보일 때만 읽음을 남긴다.
    LaunchedEffect(viewModel, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.setVisible(true)
            try {
                awaitCancellation()
            } finally {
                viewModel.setVisible(false)
            }
        }
    }
    WeeklyReportDetailScreen(state, onBack, onOpenRun)
}

/**
 * 018 주간 리포트 상세(FR-015~FR-020·FR-025·FR-028). 한 주 요약 → 러닝별 짚어보기 → 추세와 몸 상태 → 다음 주 계획 순서이고, 내용이 없는 영역은
 * 빠진다. AI 글이 없으면(실패·시간 초과·탈락·미동의·중지·감춤) 수치와 카드만 보이고 오류 문구는 없다. 맨 아래에 집계 기준 시각을 두고, 집계 뒤
 * 들어와 리포트에 없는 러닝이 있으면 "이후 들어온 러닝은 이 리포트에 없어요"를 더한다(FR-013). Figma 시안이 없어 공용 컴포넌트로만 그린다.
 */
@Composable
fun WeeklyReportDetailScreen(
    state: WeeklyReportDetailState,
    onBack: () -> Unit,
    onOpenRun: (RunId) -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    val report = state.report
    Column(
        Modifier
            .fillMaxSize()
            .background(LearnRunTheme.colors.screen)
            .verticalScroll(rememberScrollState())
            .padding(vertical = spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        LearnRunTopBar(
            title = stringResource(R.string.weekly_report_title),
            onBack = onBack,
            eyebrow =
                report?.let {
                    stringResource(R.string.weekly_report_period, weeklyDayText(it.weekStart), weeklyDayText(it.weekStart.plusDays(6)))
                },
        )
        Column(Modifier.padding(horizontal = spacing.screenHorizontal), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            if (report == null) {
                Text(
                    stringResource(R.string.weekly_report_loading),
                    style = LearnRunTheme.typography.body,
                    color = LearnRunTheme.colors.textSecondary,
                )
            } else {
                WeeklyReportContent(report, onOpenRun)
            }
        }
    }
}

@Composable
private fun ColumnScope.WeeklyReportContent(
    report: WeeklyReport,
    onOpenRun: (RunId) -> Unit,
) {
    val sections = (report.ai as? WeeklyAi.Shown)?.sections
    SummaryCard(report.summary, sections?.summary.orEmpty())
    if (report.picks.isNotEmpty()) {
        Section(R.string.weekly_report_picks_title, "weekly_report_picks") {
            report.picks.forEach { pick ->
                PickCard(
                    pick = pick,
                    reasons = if (pick.role == WeeklyPickRole.WORST) sections?.worst.orEmpty() else sections?.best.orEmpty(),
                    onOpenRun = onOpenRun,
                )
            }
        }
    }
    if (sections != null && sections.trends.isNotEmpty()) {
        Section(R.string.weekly_report_trends_title, "weekly_report_trends") {
            LearnRunCard { Sentences(sections.trends) }
        }
    }
    if (sections != null && sections.plan.isNotEmpty()) {
        Section(R.string.weekly_report_plan_title, "weekly_report_plan") {
            LearnRunCard { Sentences(sections.plan) }
        }
    }
    Basis(report)
}

// 집계 기준 시각과 늦은 러닝 안내(FR-013).
@Composable
private fun Basis(report: WeeklyReport) {
    Column(Modifier.testTag("weekly_report_basis"), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
        Text(
            stringResource(R.string.weekly_report_aggregated_at, weeklyDayTimeText(report.aggregatedAt, ZoneId.systemDefault())),
            style = LearnRunTheme.typography.caption,
            color = LearnRunTheme.colors.textSecondary,
        )
        if (report.hasLaterRuns) {
            Text(
                stringResource(R.string.weekly_report_later_runs),
                style = LearnRunTheme.typography.caption,
                color = LearnRunTheme.colors.textSecondary,
            )
        }
    }
}

@Composable
private fun SummaryCard(
    summary: WeeklySummaryValues,
    aiSentences: List<String>,
) {
    LearnRunCard(Modifier.testTag("weekly_report_summary"), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        RecordsCardTitle(stringResource(R.string.weekly_report_summary_title))
        Text(
            stringResource(
                R.string.weekly_report_summary_values,
                summary.runCount,
                weeklyDistanceText(summary.distanceMeters),
                weeklyDurationText(summary.movingMs),
            ),
            style = LearnRunTheme.typography.numberCard,
            color = LearnRunTheme.colors.textPrimary,
        )
        Text(goalText(summary), style = LearnRunTheme.typography.label, color = LearnRunTheme.colors.textStrong)
        comparisonTexts(summary).forEach {
            Text(it, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
        }
        Sentences(aiSentences)
    }
}

@Composable
private fun goalText(summary: WeeklySummaryValues): String {
    val goal = summary.goal
    val completed = goal.completed
    val target = goal.target
    return when {
        goal.status == WeeklyGoalStatus.NOT_APPLICABLE || completed == null || target == null -> {
            stringResource(R.string.weekly_report_goal_not_applicable)
        }

        goal.status == WeeklyGoalStatus.ACHIEVED -> {
            stringResource(R.string.weekly_report_goal_achieved, completed, target)
        }

        else -> {
            stringResource(R.string.weekly_report_goal, completed, target)
        }
    }
}

// 차이는 화면이 `현재 - 지지난주`로 계산한다(data-model 2절).
@Composable
private fun comparisonTexts(summary: WeeklySummaryValues): List<String> {
    val previous = summary.previous ?: return listOf(stringResource(R.string.weekly_report_no_comparison))
    val runs = summary.runCount - previous.runCount
    val distance = summary.distanceMeters - previous.distanceMeters
    return listOfNotNull(
        when {
            runs > 0 -> stringResource(R.string.weekly_report_compare_more, runs)
            runs < 0 -> stringResource(R.string.weekly_report_compare_less, -runs)
            else -> stringResource(R.string.weekly_report_compare_same)
        },
        when {
            weeklyDistanceDiffText(distance) == weeklyDistanceText(0.0) -> null
            distance > 0 -> stringResource(R.string.weekly_report_compare_distance_more, weeklyDistanceDiffText(distance))
            else -> stringResource(R.string.weekly_report_compare_distance_less, weeklyDistanceDiffText(distance))
        },
    )
}

@Composable
private fun PickCard(
    pick: WeeklyPick,
    reasons: List<String>,
    onOpenRun: (RunId) -> Unit,
) {
    val title =
        stringResource(
            when (pick.role) {
                WeeklyPickRole.BEST -> R.string.weekly_report_pick_best
                WeeklyPickRole.WORST -> R.string.weekly_report_pick_worst
                WeeklyPickRole.ONLY -> R.string.weekly_report_pick_only
            },
        )
    val verdict =
        stringResource(
            if (pick.verdict ==
                WeeklyVerdict.PASSED
            ) {
                R.string.record_verdict_passed
            } else {
                R.string.record_verdict_failed
            },
        )
    LearnRunCard(
        Modifier.testTag("weekly_report_pick_${pick.role}"),
        contentPadding = PaddingValues(LearnRunTheme.spacing.xs),
    ) {
        LearnRunListRow(
            title = title,
            supporting =
                stringResource(
                    R.string.weekly_report_pick_values,
                    weeklyDayOfWeekText(pick.localDate),
                    kindText(pick.kind),
                    weeklyDistanceText(pick.distanceMeters),
                ),
            onClick = { onOpenRun(pick.runId) },
            trailing = {
                LearnRunStatusPill(
                    text = verdict,
                    tone = if (pick.verdict == WeeklyVerdict.PASSED) LearnRunStatusPillTone.BLUE else LearnRunStatusPillTone.GRAY,
                    small = true,
                )
            },
        )
        if (reasons.isNotEmpty()) {
            Column(Modifier.padding(LearnRunTheme.spacing.md)) { Sentences(reasons) }
        }
    }
}

@Composable
private fun Section(
    title: Int,
    tag: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.testTag(tag), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        RecordsCardTitle(stringResource(title))
        content()
    }
}

@Composable
private fun Sentences(sentences: List<String>) {
    sentences.forEach { Text(it, style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textStrong) }
}

@Preview(name = "AI 글 있음")
@Composable
private fun WeeklyReportDetailPreview() {
    LearnRunTheme { WeeklyReportDetailScreen(previewState(PreviewScenario.NORMAL), {}, {}) }
}

@Preview(name = "AI 글 숨김")
@Composable
private fun WeeklyReportDetailHiddenPreview() {
    LearnRunTheme { WeeklyReportDetailScreen(previewState(PreviewScenario.HIDDEN), {}, {}) }
}

@Preview(name = "AI 글 숨김 · 이후 들어온 러닝 있음")
@Composable
private fun WeeklyReportDetailLaterRunsPreview() {
    LearnRunTheme { WeeklyReportDetailScreen(previewState(PreviewScenario.LATER_RUNS), {}, {}) }
}

@Preview(name = "짚어보기 없음 · 비교 없음")
@Composable
private fun WeeklyReportDetailNoPicksPreview() {
    LearnRunTheme { WeeklyReportDetailScreen(previewState(PreviewScenario.NO_PICKS), {}, {}) }
}

private fun previewState(scenario: PreviewScenario): WeeklyReportDetailState {
    val week = LocalDate.parse("2026-10-19")
    val best = WeeklyPick(WeeklyPickRole.BEST, PREVIEW_BEST, week.plusDays(5), RunKind.CHALLENGE, 4_100.0, WeeklyVerdict.PASSED)
    val worst = WeeklyPick(WeeklyPickRole.WORST, PREVIEW_WORST, week.plusDays(2), RunKind.MAINTENANCE, 4_200.0, WeeklyVerdict.FAILED)
    val noPicks = scenario == PreviewScenario.NO_PICKS
    return WeeklyReportDetailState(
        WeeklyReport(
            weekStart = week,
            summary =
                WeeklySummaryValues(
                    runCount = 3,
                    distanceMeters = 12_400.0,
                    movingMs = 4_680_000,
                    goal =
                        if (noPicks) {
                            WeeklyGoal(
                                WeeklyGoalStatus.NOT_APPLICABLE,
                                null,
                                null,
                            )
                        } else {
                            WeeklyGoal(WeeklyGoalStatus.ACHIEVED, 3, 3)
                        },
                    previous = if (noPicks) null else WeeklyPrevious(2, 8_000.0, 3_000_000),
                ),
            picks = if (noPicks) emptyList() else listOf(best, worst),
            ai =
                if (scenario == PreviewScenario.HIDDEN || scenario == PreviewScenario.LATER_RUNS) {
                    WeeklyAi.Hidden
                } else {
                    WeeklyAi.Shown(
                        WeeklyAiSections(
                            summary = listOf("지난주 3회 12.4km를 1시간 18분 동안 달렸어요."),
                            best = if (noPicks) null else listOf("목표 범위 안에서 가장 오래 달린 러닝이었어요."),
                            worst = if (noPicks) null else listOf("후반에 발걸음이 조금 느려졌어요."),
                            trends = listOf("페이스가 대체로 고르게 유지됐어요.", "무릎이 아프다고 한 번 답했어요. 아프면 가볍게 가요."),
                            plan = listOf("이번 주도 기록 유지 러닝으로 가볍게 시작해요.", "세 번째 러닝에서 기록 도전을 해 봐요."),
                        ),
                    )
                },
            aggregatedAt = Instant.parse("2026-10-25T18:05:00Z"),
            hasLaterRuns = scenario == PreviewScenario.LATER_RUNS,
        ),
        loaded = true,
    )
}

private enum class PreviewScenario { NORMAL, HIDDEN, LATER_RUNS, NO_PICKS }

private val PREVIEW_BEST = RunId(UUID.fromString("00000000-0000-4000-8000-0000000018b1"))
private val PREVIEW_WORST = RunId(UUID.fromString("00000000-0000-4000-8000-0000000018b2"))
