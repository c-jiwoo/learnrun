package com.learnrun.feature.records.weekly

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunCheckRow
import com.learnrun.core.designsystem.component.LearnRunCoachRow
import com.learnrun.core.designsystem.component.LearnRunCoachTone
import com.learnrun.core.designsystem.component.LearnRunInsetTile
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.component.LearnRunSoftIconTile
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.component.LocalNavIslandInset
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
import com.learnrun.core.domain.weeklyreport.WeeklyReportRefresh
import com.learnrun.core.domain.weeklyreport.WeeklySummaryValues
import com.learnrun.core.domain.weeklyreport.WeeklyVerdict
import com.learnrun.feature.records.R
import com.learnrun.feature.records.RecordsCardTitle
import com.learnrun.feature.records.kindText
import com.learnrun.feature.records.recordsSky
import com.learnrun.feature.records.recordsZone
import kotlinx.coroutines.awaitCancellation
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import com.learnrun.core.designsystem.R as DesignR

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
    WeeklyReportDetailScreen(state, onBack, onOpenRun, viewModel::retry)
}

/**
 * 018 주간 리포트 상세(FR-015~FR-020·FR-025·FR-028). 기록 탭 하늘 바탕(`recordsSky`, 단계를 모르므로 첫 지형) 위에 기간 태그와 제목을 두고,
 * 한 주 요약(숫자 칸 2×2·지지난주 비교 줄·코치 한마디) → 러닝별 짚어보기(세로로 쌓은 카드) → 추세와 몸 상태·다음 주 계획(코치 노트 카드) 순서다.
 * 내용이 없는 영역은 빠진다. AI 글이 없으면(실패·시간 초과·탈락·미동의·중지·감춤) 수치와 카드만 보이고 오류 문구는 없다. 맨 아래에 집계 기준 시각을 두고,
 * 집계 뒤 들어와 리포트에 없는 러닝이 있으면 "이후 들어온 러닝은 이 리포트에 없어요"를 더한다(FR-013). Figma 시안이 없어 사용자가 확정한 웹 목업(B안)을
 * 공용 컴포넌트로 그린다(S15P31E104-541).
 */
@Composable
fun WeeklyReportDetailScreen(
    state: WeeklyReportDetailState,
    onBack: () -> Unit,
    onOpenRun: (RunId) -> Unit,
    onRetry: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    val report = state.report
    Column(
        Modifier
            .fillMaxSize()
            .recordsSky(recordsZone(null), fromTop = true)
            .verticalScroll(rememberScrollState())
            // 하단 메뉴 아일랜드가 본문 위에 떠 있으므로 마지막 내용이 아일랜드에 가리지 않게 그 높이만큼 더 띄운다.
            .padding(top = spacing.lg, bottom = spacing.lg + LocalNavIslandInset.current),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        LearnRunTopBar(title = stringResource(R.string.weekly_report_title), onBack = onBack)
        Column(Modifier.padding(horizontal = spacing.screenHorizontal), verticalArrangement = Arrangement.spacedBy(spacing.lg)) {
            if (report == null) {
                WeeklyReportUnavailable(state.refresh, onBack, onRetry)
            } else {
                WeeklyReportContent(report, onOpenRun)
            }
        }
    }
}

/** 리포트가 아직 없을 때. 조회 중이면 불러오는 중, 서버에 없으면 없음과 뒤로, 실패면 다시 시도를 보인다(S15P31E104-607). */
@Composable
private fun WeeklyReportUnavailable(
    refresh: WeeklyReportRefresh?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
) {
    val (message, body) =
        when (refresh) {
            WeeklyReportRefresh.MISSING -> R.string.weekly_report_missing to R.string.weekly_report_missing_body
            WeeklyReportRefresh.FAILED -> R.string.weekly_report_failed to R.string.weekly_report_failed_body
            else -> R.string.weekly_report_loading to null
        }
    Column(Modifier.testTag("weekly_report_unavailable"), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
        Text(stringResource(message), style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
        body?.let { Text(stringResource(it), style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textSecondary) }
        when (refresh) {
            WeeklyReportRefresh.MISSING -> LearnRunSecondaryButton(stringResource(R.string.weekly_report_back), onBack)
            WeeklyReportRefresh.FAILED -> LearnRunPrimaryButton(stringResource(R.string.weekly_report_retry), onRetry)
            else -> Unit
        }
    }
}

@Composable
private fun ColumnScope.WeeklyReportContent(
    report: WeeklyReport,
    onOpenRun: (RunId) -> Unit,
) {
    val sections = (report.ai as? WeeklyAi.Shown)?.sections
    Header(report)
    SummaryCard(report.summary, sections?.summary.orEmpty())
    if (report.picks.isNotEmpty()) {
        Column(Modifier.testTag("weekly_report_picks"), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            RecordsCardTitle(stringResource(R.string.weekly_report_picks_title))
            report.picks.forEach { pick ->
                PickCard(
                    pick = pick,
                    reasons = if (pick.role == WeeklyPickRole.WORST) sections?.worst.orEmpty() else sections?.best.orEmpty(),
                    onOpenRun = onOpenRun,
                )
            }
        }
    }
    if (sections != null && (sections.trends.isNotEmpty() || sections.plan.isNotEmpty())) {
        CoachNoteCard(sections)
    }
    Basis(report)
}

// 하늘 위 머리: 흰 기간 태그와 그 주에 달린 횟수 제목. 숫자는 서버가 계산한 summary.runCount다.
@Composable
private fun Header(report: WeeklyReport) {
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        LearnRunTag(
            text =
                stringResource(
                    R.string.weekly_report_period,
                    weeklyDayText(report.weekStart),
                    weeklyDayText(report.weekStart.plusDays(6)),
                ),
        )
        Text(
            stringResource(R.string.weekly_report_headline, report.summary.runCount),
            style = LearnRunTheme.typography.headlineLarge,
            color = LearnRunTheme.colors.textPrimary,
        )
    }
}

// 집계 기준 시각과 늦은 러닝 안내(FR-013).
@Composable
private fun Basis(report: WeeklyReport) {
    Column(
        Modifier.fillMaxWidth().testTag("weekly_report_basis"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
    ) {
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
    val spacing = LearnRunTheme.spacing
    LearnRunCard(Modifier.fillMaxWidth().testTag("weekly_report_summary"), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RecordsCardTitle(stringResource(R.string.weekly_report_summary_title), Modifier.weight(1f))
            if (summary.goal.status == WeeklyGoalStatus.ACHIEVED) {
                LearnRunStatusPill(
                    text = stringResource(R.string.weekly_report_goal_done),
                    tone = LearnRunStatusPillTone.GREEN,
                    leadingIcon = DesignR.drawable.ic_lucide_check,
                    small = true,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            StatTile(
                value = stringResource(R.string.weekly_report_runs_value, summary.runCount),
                label = R.string.weekly_report_stat_runs,
                modifier = Modifier.weight(1f),
            )
            StatTile(weeklyDistanceText(summary.distanceMeters), R.string.weekly_report_stat_distance, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            StatTile(weeklyDurationText(summary.movingMs), R.string.weekly_report_stat_moving, Modifier.weight(1f))
            val ratio = summary.goal.isRatio()
            StatTile(goalText(summary.goal), R.string.weekly_report_stat_goal, Modifier.weight(1f), accent = ratio, muted = !ratio)
        }
        Comparisons(summary)
        if (aiSentences.isNotEmpty()) {
            LearnRunCoachRow(
                icon = DesignR.drawable.ic_lucide_activity,
                label = stringResource(R.string.weekly_report_coach),
                tone = LearnRunCoachTone.VIOLET,
            ) { Sentences(aiSentences) }
        }
    }
}

// 기록 탭 "최근 7일"과 같은 옅은 숫자 칸. 숫자가 없는 값("해당 없음")은 호출부가 [muted]로 알려 작은 회색 글자로 쓴다.
@Composable
private fun StatTile(
    value: String,
    @StringRes label: Int,
    modifier: Modifier,
    accent: Boolean = false,
    muted: Boolean = false,
) {
    LearnRunInsetTile(
        modifier,
        contentPadding = PaddingValues(horizontal = LearnRunTheme.spacing.lg, vertical = LearnRunTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
    ) {
        Text(
            value,
            style = if (muted) LearnRunTheme.typography.label else LearnRunTheme.typography.numberMedium,
            color =
                when {
                    muted -> LearnRunTheme.colors.textSecondary
                    accent -> LearnRunTheme.colors.primaryText
                    else -> LearnRunTheme.colors.textPrimary
                },
            maxLines = 1,
        )
        Text(stringResource(label), style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
    }
}

private fun WeeklyGoal.isRatio(): Boolean = status != WeeklyGoalStatus.NOT_APPLICABLE && completed != null && target != null

@Composable
private fun goalText(goal: WeeklyGoal): String {
    val completed = goal.completed
    val target = goal.target
    return if (goal.isRatio() && completed != null && target != null) {
        stringResource(R.string.weekly_report_goal_ratio, completed, target)
    } else {
        stringResource(R.string.weekly_report_goal_none)
    }
}

// 지지난주 비교 줄. 늘었으면 초록 더하기, 줄었거나 같으면 회색 빼기다. 차이는 화면이 `현재 - 지지난주`로 계산한다(data-model 2절).
@Composable
private fun Comparisons(summary: WeeklySummaryValues) {
    val previous = summary.previous
    if (previous == null) {
        Text(
            stringResource(R.string.weekly_report_no_comparison),
            style = LearnRunTheme.typography.caption,
            color = LearnRunTheme.colors.textSecondary,
        )
        return
    }
    val runs = summary.runCount - previous.runCount
    val distance = summary.distanceMeters - previous.distanceMeters
    val lines =
        listOfNotNull(
            when {
                runs > 0 -> stringResource(R.string.weekly_report_compare_more, runs) to true
                runs < 0 -> stringResource(R.string.weekly_report_compare_less, -runs) to false
                else -> stringResource(R.string.weekly_report_compare_same) to false
            },
            when {
                weeklyDistanceDiffText(distance) == weeklyDistanceText(0.0) -> null
                distance > 0 -> stringResource(R.string.weekly_report_compare_distance_more, weeklyDistanceDiffText(distance)) to true
                else -> stringResource(R.string.weekly_report_compare_distance_less, weeklyDistanceDiffText(distance)) to false
            },
        )
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        lines.forEach { (text, more) ->
            LearnRunCheckRow(good = more, icon = if (more) DesignR.drawable.ic_lucide_plus else DesignR.drawable.ic_lucide_minus) {
                Text(text, style = LearnRunTheme.typography.label, color = LearnRunTheme.colors.textStrong)
            }
        }
    }
}

// 짚어보기 카드 하나. 카드 전체를 누르면 그 run의 011 상세가 열린다. AI 이유가 있으면 아래 옅은 칸에 쓴다.
@Composable
private fun PickCard(
    pick: WeeklyPick,
    reasons: List<String>,
    onOpenRun: (RunId) -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val style =
        when (pick.role) {
            WeeklyPickRole.BEST -> PickStyle(R.string.weekly_report_pick_best, DesignR.drawable.ic_lucide_circle_check, PickTone.GOOD)
            WeeklyPickRole.WORST -> PickStyle(R.string.weekly_report_pick_worst, DesignR.drawable.ic_lucide_flag, PickTone.SHORT)
            WeeklyPickRole.ONLY -> PickStyle(R.string.weekly_report_pick_only, DesignR.drawable.ic_lucide_person_running, PickTone.PLAIN)
        }
    val (background, lip, tint) =
        when (style.tone) {
            PickTone.GOOD -> Triple(colors.successBackground, colors.successLip, colors.successText)
            PickTone.SHORT -> Triple(colors.warningBackground, colors.warningLip, colors.warningText)
            PickTone.PLAIN -> Triple(colors.surfaceTint, colors.cardLip, colors.primaryText)
        }
    val verdict =
        stringResource(if (pick.verdict == WeeklyVerdict.PASSED) R.string.record_verdict_passed else R.string.record_verdict_failed)
    LearnRunCard(
        Modifier.fillMaxWidth().testTag("weekly_report_pick_${pick.role}"),
        contentPadding = PaddingValues(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
        onClick = { onOpenRun(pick.runId) },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            LearnRunSoftIconTile(icon = style.icon, background = background, lip = lip, tint = tint)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                Text(stringResource(style.title), style = LearnRunTheme.typography.labelSmall, color = tint)
                Text(
                    stringResource(R.string.weekly_report_pick_title, weeklyDayOfWeekText(pick.localDate), kindText(pick.kind)),
                    style = LearnRunTheme.typography.title,
                    color = colors.textPrimary,
                )
                Text(
                    stringResource(R.string.weekly_report_pick_caption, weeklyDistanceText(pick.distanceMeters), verdict),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                )
            }
            Icon(
                painter = painterResource(DesignR.drawable.ic_lucide_chevron_right),
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(LearnRunTheme.sizes.icon),
            )
        }
        if (reasons.isNotEmpty()) {
            LearnRunInsetTile(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.sm),
                verticalArrangement = Arrangement.spacedBy(spacing.xxs),
            ) { Sentences(reasons) }
        }
    }
}

private enum class PickTone { GOOD, SHORT, PLAIN }

private data class PickStyle(
    @StringRes val title: Int,
    @DrawableRes val icon: Int,
    val tone: PickTone,
)

// 추세와 몸 상태·다음 주 계획을 카드 한 장에 코치 줄 두 개로 둔다. 계획은 번호를 붙인다. 둘 다 AI 글이다.
@Composable
private fun CoachNoteCard(sections: WeeklyAiSections) {
    val spacing = LearnRunTheme.spacing
    LearnRunCard(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.lg)) {
        if (sections.trends.isNotEmpty()) {
            LearnRunCoachRow(
                icon = DesignR.drawable.ic_lucide_chart_column,
                label = stringResource(R.string.weekly_report_trends_title),
                tone = LearnRunCoachTone.BLUE,
                modifier = Modifier.testTag("weekly_report_trends"),
            ) { Sentences(sections.trends) }
        }
        if (sections.plan.isNotEmpty()) {
            LearnRunCoachRow(
                icon = DesignR.drawable.ic_lucide_target,
                label = stringResource(R.string.weekly_report_plan_title),
                tone = LearnRunCoachTone.VIOLET,
                modifier = Modifier.testTag("weekly_report_plan"),
            ) {
                sections.plan.forEachIndexed { index, sentence ->
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        Text(
                            (index + 1).toString(),
                            style = LearnRunTheme.typography.numberSmall,
                            color = LearnRunTheme.colors.accentText,
                            modifier = Modifier.padding(top = spacing.xxs),
                        )
                        Text(sentence, style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textStrong)
                    }
                }
            }
        }
        Text(
            stringResource(R.string.weekly_report_ai_caption),
            modifier = Modifier.align(Alignment.End),
            style = LearnRunTheme.typography.micro,
            color = LearnRunTheme.colors.textSecondary,
        )
    }
}

@Composable
private fun Sentences(sentences: List<String>) {
    sentences.forEach { Text(it, style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textStrong) }
}

@Preview(name = "AI 글 있음")
@Composable
private fun WeeklyReportDetailPreview() {
    LearnRunTheme { WeeklyReportDetailScreen(previewState(PreviewScenario.NORMAL), {}, {}, {}) }
}

@Preview(name = "AI 글 숨김")
@Composable
private fun WeeklyReportDetailHiddenPreview() {
    LearnRunTheme { WeeklyReportDetailScreen(previewState(PreviewScenario.HIDDEN), {}, {}, {}) }
}

@Preview(name = "AI 글 숨김 · 이후 들어온 러닝 있음")
@Composable
private fun WeeklyReportDetailLaterRunsPreview() {
    LearnRunTheme { WeeklyReportDetailScreen(previewState(PreviewScenario.LATER_RUNS), {}, {}, {}) }
}

@Preview(name = "짚어보기 없음 · 비교 없음")
@Composable
private fun WeeklyReportDetailNoPicksPreview() {
    LearnRunTheme { WeeklyReportDetailScreen(previewState(PreviewScenario.NO_PICKS), {}, {}, {}) }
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
