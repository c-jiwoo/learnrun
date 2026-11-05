package com.learnrun.feature.records.weekly

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunEmptyState
import com.learnrun.core.designsystem.component.LearnRunListRow
import com.learnrun.core.designsystem.component.LearnRunNewBadge
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.weeklyreport.WeeklyReportListItem
import com.learnrun.feature.records.R
import java.time.LocalDate

/**
 * @param consentNotice 동의가 꺼졌을 때 목록 위에 그릴 010 `AiFeedbackConsentNotice`. feature 모듈끼리 참조하지 않아 app에서 넘긴다
 */
@Composable
fun WeeklyReportListRoute(
    viewModel: WeeklyReportListViewModel,
    onBack: () -> Unit,
    onOpen: (LocalDate) -> Unit,
    consentNotice: @Composable () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    WeeklyReportListScreen(state, onBack, onOpen, consentNotice)
}

/**
 * 018 주간 리포트 목록(FR-028). 최신 주부터 주 기간·횟수·총 거리, 아직 열지 않은 리포트에는 "새 리포트" 표시. Figma 시안이 없어 공용 컴포넌트로만 그린다.
 * AI 피드백 동의가 꺼졌거나 재동의가 필요하면 목록 위에 [consentNotice]를 그리고, 이미 받은 리포트는 그대로 보인다(018 US5).
 */
@Composable
fun WeeklyReportListScreen(
    state: WeeklyReportListState,
    onBack: () -> Unit,
    onOpen: (LocalDate) -> Unit,
    consentNotice: @Composable () -> Unit = {},
) {
    val spacing = LearnRunTheme.spacing
    Column(
        Modifier
            .fillMaxSize()
            .background(LearnRunTheme.colors.screen)
            .verticalScroll(rememberScrollState())
            .padding(vertical = spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        LearnRunTopBar(stringResource(R.string.weekly_report_title), onBack)
        val items = state.items
        Column(Modifier.padding(horizontal = spacing.screenHorizontal), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            if (state.consentOff) {
                consentNotice()
            }
            when {
                items == null -> {
                    Text(
                        stringResource(R.string.weekly_report_loading),
                        style = LearnRunTheme.typography.body,
                        color = LearnRunTheme.colors.textSecondary,
                    )
                }

                items.isEmpty() -> {
                    LearnRunEmptyState(
                        title = stringResource(R.string.weekly_report_empty),
                        body = stringResource(R.string.weekly_report_empty_body),
                    )
                }

                else -> {
                    LearnRunCard(contentPadding = PaddingValues(spacing.xs)) {
                        items.forEach { item -> WeeklyReportRow(item, onOpen) }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeeklyReportRow(
    item: WeeklyReportListItem,
    onOpen: (LocalDate) -> Unit,
) {
    LearnRunListRow(
        title = stringResource(R.string.weekly_report_period, weeklyDayText(item.weekStart), weeklyDayText(item.weekStart.plusDays(6))),
        supporting = stringResource(R.string.weekly_report_list_summary, item.runCount, weeklyDistanceText(item.distanceMeters)),
        onClick = { onOpen(item.weekStart) },
        modifier = Modifier.testTag("weekly_report_row_${item.weekStart}"),
        trailing = { LearnRunNewBadge(text = stringResource(R.string.weekly_report_new), visible = item.isNew) },
    )
}

@Preview(name = "목록")
@Composable
private fun WeeklyReportListPreview() {
    LearnRunTheme {
        WeeklyReportListScreen(
            WeeklyReportListState(
                listOf(
                    WeeklyReportListItem(LocalDate.parse("2026-10-19"), 3, 12_400.0, isNew = true),
                    WeeklyReportListItem(LocalDate.parse("2026-10-12"), 2, 8_000.0, isNew = false),
                ),
            ),
            onBack = {},
            onOpen = {},
        )
    }
}

@Preview(name = "동의 꺼짐")
@Composable
private fun WeeklyReportListConsentOffPreview() {
    LearnRunTheme {
        WeeklyReportListScreen(
            WeeklyReportListState(
                listOf(WeeklyReportListItem(LocalDate.parse("2026-10-12"), 2, 8_000.0, isNew = false)),
                consentOff = true,
            ),
            onBack = {},
            onOpen = {},
            consentNotice = { Text("설정에서 AI 피드백을 켤 수 있어요", style = LearnRunTheme.typography.caption) },
        )
    }
}

@Preview(name = "빈 목록")
@Composable
private fun WeeklyReportListEmptyPreview() {
    LearnRunTheme { WeeklyReportListScreen(WeeklyReportListState(emptyList()), onBack = {}, onOpen = {}) }
}
