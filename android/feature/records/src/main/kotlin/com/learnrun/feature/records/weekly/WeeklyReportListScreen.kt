package com.learnrun.feature.records.weekly

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunEmptyState
import com.learnrun.core.designsystem.component.LearnRunInsetTile
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunListRow
import com.learnrun.core.designsystem.component.LearnRunNewBadge
import com.learnrun.core.designsystem.component.LearnRunSoftIconTile
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.weeklyreport.WeeklyReportListItem
import com.learnrun.feature.records.R
import com.learnrun.feature.records.RecordsCardTitle
import com.learnrun.feature.records.recordsSky
import com.learnrun.feature.records.recordsZone
import java.time.LocalDate
import com.learnrun.core.designsystem.R as DesignR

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
 * 018 주간 리포트 목록(FR-028). 기록 탭 하늘 바탕(`recordsSky`, 첫 지형) 위에 가장 최근 주를 큰 카드(주 기간, 횟수·총 거리 숫자 칸, "리포트 열기")로,
 * 그 전 주들은 "지난 리포트" 목록 줄(주 기간, 횟수·총 거리)로 보인다. 아직 열지 않은 리포트에는 "새 리포트" 표시를 단다.
 * Figma 시안이 없어 사용자가 확정한 웹 목업을 공용 컴포넌트로 그린다(S15P31E104-541).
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
            .recordsSky(recordsZone(null), fromTop = true)
            .verticalScroll(rememberScrollState())
            // 하단 메뉴 아일랜드가 본문 위에 떠 있으므로 마지막 내용이 아일랜드에 가리지 않게 그 높이만큼 더 띄운다.
            .padding(top = spacing.lg, bottom = spacing.lg + LocalNavIslandInset.current),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        LearnRunTopBar(stringResource(R.string.weekly_report_title), onBack)
        val items = state.items
        Column(Modifier.padding(horizontal = spacing.screenHorizontal), verticalArrangement = Arrangement.spacedBy(spacing.lg)) {
            if (!items.isNullOrEmpty()) {
                Text(
                    stringResource(R.string.weekly_report_list_hint),
                    style = LearnRunTheme.typography.bodySmall,
                    color = LearnRunTheme.colors.textStrong,
                )
            }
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
                    LatestReportCard(items.first(), onOpen)
                    val older = items.drop(1)
                    if (older.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                            RecordsCardTitle(stringResource(R.string.weekly_report_older_title))
                            LearnRunCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(spacing.xs)) {
                                older.forEach { item -> WeeklyReportRow(item, onOpen) }
                            }
                        }
                    }
                }
            }
        }
    }
}

// 가장 최근 주. "리포트 열기"가 그 주 상세를 연다. 카드까지 누르게 하면 버튼 안에 버튼이 생겨 TalkBack이 같은 동작을 두 번 읽는다.
@Composable
private fun LatestReportCard(
    item: WeeklyReportListItem,
    onOpen: (LocalDate) -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        Modifier.fillMaxWidth().testTag("weekly_report_row_${item.weekStart}"),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            LearnRunSoftIconTile(
                icon = DesignR.drawable.ic_lucide_chart_column,
                background = colors.surfaceTint,
                lip = colors.cardLip,
                tint = colors.primaryText,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                Text(stringResource(R.string.weekly_report_latest), style = LearnRunTheme.typography.labelSmall, color = colors.primaryText)
                Text(periodText(item), style = LearnRunTheme.typography.headlineSmall, color = colors.textPrimary)
            }
            LearnRunNewBadge(text = stringResource(R.string.weekly_report_new), visible = item.isNew)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            CountTile(
                value = stringResource(R.string.weekly_report_runs_value, item.runCount),
                label = R.string.weekly_report_stat_runs,
                modifier = Modifier.weight(1f),
            )
            CountTile(weeklyDistanceText(item.distanceMeters), R.string.weekly_report_stat_distance, Modifier.weight(1f))
        }
        LearnRunKeycapButton(
            text = stringResource(R.string.weekly_report_open),
            onClick = { onOpen(item.weekStart) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CountTile(
    value: String,
    @StringRes label: Int,
    modifier: Modifier,
) {
    LearnRunInsetTile(
        modifier,
        contentPadding = PaddingValues(horizontal = LearnRunTheme.spacing.lg, vertical = LearnRunTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
    ) {
        Text(value, style = LearnRunTheme.typography.numberMedium, color = LearnRunTheme.colors.textPrimary, maxLines = 1)
        Text(stringResource(label), style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
    }
}

@Composable
private fun WeeklyReportRow(
    item: WeeklyReportListItem,
    onOpen: (LocalDate) -> Unit,
) {
    LearnRunListRow(
        title = periodText(item),
        supporting = stringResource(R.string.weekly_report_list_summary, item.runCount, weeklyDistanceText(item.distanceMeters)),
        onClick = { onOpen(item.weekStart) },
        modifier = Modifier.testTag("weekly_report_row_${item.weekStart}"),
        trailing = {
            LearnRunNewBadge(text = stringResource(R.string.weekly_report_new), visible = item.isNew)
            Icon(
                painter = painterResource(DesignR.drawable.ic_lucide_chevron_right),
                contentDescription = null,
                tint = LearnRunTheme.colors.textSecondary,
                modifier = Modifier.size(LearnRunTheme.sizes.icon),
            )
        },
    )
}

@Composable
private fun periodText(item: WeeklyReportListItem): String =
    stringResource(R.string.weekly_report_period, weeklyDayText(item.weekStart), weeklyDayText(item.weekStart.plusDays(6)))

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

@Preview(name = "한 주만")
@Composable
private fun WeeklyReportListSinglePreview() {
    LearnRunTheme {
        WeeklyReportListScreen(
            WeeklyReportListState(listOf(WeeklyReportListItem(LocalDate.parse("2026-10-19"), 3, 12_400.0, isNew = false))),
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
