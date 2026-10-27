package com.learnrun.feature.records.list

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.feature.records.assessmentText
import com.learnrun.feature.records.distance.CumulativeDistanceCard
import com.learnrun.feature.records.distance.CumulativeDistanceLifecycle
import com.learnrun.feature.records.distance.CumulativeDistanceState
import com.learnrun.feature.records.distance.CumulativeDistanceViewModel
import com.learnrun.feature.records.distanceText
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.judgementText
import com.learnrun.feature.records.kindText
import com.learnrun.feature.records.summary.SummaryState
import com.learnrun.feature.records.summary.SummaryViewModel
import com.learnrun.feature.records.summary.WeeklySummarySection

@Composable
fun RecordsListRoute(
    viewModel: RecordsListViewModel,
    onOpenDetail: (Id) -> Unit,
    onContinue: (RecordsEntry) -> Unit,
    onReassess: () -> Unit,
    summaryViewModel: SummaryViewModel? = null,
    cumulativeDistanceViewModel: CumulativeDistanceViewModel? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val items = viewModel.pages.collectAsLazyPagingItems()
    val summary = summaryViewModel?.state?.collectAsStateWithLifecycle()?.value
    val cumulative = cumulativeDistanceViewModel?.state?.collectAsStateWithLifecycle()?.value
    if (cumulativeDistanceViewModel != null) CumulativeDistanceLifecycle(cumulativeDistanceViewModel)
    RecordsListScreen(
        state,
        items,
        onOpenDetail,
        onContinue,
        onReassess,
        summary,
        cumulative,
        { cumulativeDistanceViewModel?.rotate() },
        { cumulativeDistanceViewModel?.onEnter() },
    )
}

@Composable
fun RecordsListScreen(
    state: RecordsListState,
    records: LazyPagingItems<RecordListItem>,
    onOpenDetail: (Id) -> Unit,
    onContinue: (RecordsEntry) -> Unit,
    onReassess: () -> Unit,
    summary: SummaryState? = null,
    cumulativeDistance: CumulativeDistanceState? = null,
    onRotateComparison: () -> Unit = {},
    onRetryCumulativeDistance: () -> Unit = {},
) {
    val spacing = LearnRunTheme.spacing
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(LearnRunTheme.colors.screen).testTag("records_home"),
        contentPadding = PaddingValues(spacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(spacing.section),
    ) {
        item {
            Text("나의 기록", style = LearnRunTheme.typography.headline, color = LearnRunTheme.colors.textPrimary)
        }
        item { RecordsHeader(state.header) }
        if (cumulativeDistance != null) {
            item { CumulativeDistanceCard(cumulativeDistance, onRotateComparison, onRetryCumulativeDistance) }
        }
        if (summary != null) item { WeeklySummarySection(summary, state.entry, onContinue) }
        val entry = state.entry
        if (entry?.canReassess == true) {
            item { LearnRunTextButton("실력 재기", onReassess, Modifier.testTag("records_reassess")) }
        }
        if (summary?.summary == null && entry != null && (entry.pending != null || entry.readiness != StageReadiness.READY)) {
            item { RecordsEmptyGuide(entry, { onContinue(entry) }) }
        }
        when {
            state.failed -> item { RecordsMessage("기록 안내를 불러오지 못했어요. 화면을 다시 열어 주세요") }
            records.loadState.refresh is LoadState.Loading -> item { RecordsMessage("기록을 불러오고 있어요") }
            records.loadState.refresh is LoadState.Error -> item { RecordsRetry { records.retry() } }
            records.itemCount == 0 && entry?.readiness == StageReadiness.READY -> item { RecordsMessage("아직 달리기 기록이 없어요") }
        }
        items(count = records.itemCount, key = records.itemKey { it.runId.toString() }) { index ->
            records[index]?.let { record -> RecordRow(record) { onOpenDetail(record.runId) } }
        }
        if (records.loadState.append is LoadState.Loading) item { RecordsMessage("기록을 더 불러오고 있어요") }
        if (records.loadState.append is LoadState.Error) item { RecordsRetry { records.retry() } }
    }
}

@Composable
private fun RecordRow(
    item: RecordListItem,
    onClick: () -> Unit,
) {
    LearnRunCard(Modifier.testTag("record_${item.runId}").clickable(onClick = onClick)) {
        Text("${item.localDate} · ${kindText(item.kind)}", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
        Text(
            "${distanceText(item.distanceMeters)} · 이동 ${durationText(item.movingMs)}",
            style = LearnRunTheme.typography.numberSmall,
            color = LearnRunTheme.colors.textStrong,
        )
        if (item.isNewResult) RecordBadge("새 결과")
        if (item.notUploaded) RecordBadge("아직 올라가지 않음")
        item.assessment?.let { RecordsMessage(assessmentText(it)) }
        item.judgementBadge?.let { RecordsMessage(judgementText(it)) }
    }
}

@Composable
fun RecordBadge(text: String) {
    Text(
        text,
        modifier =
            Modifier
                .background(LearnRunTheme.colors.surfaceTint, LearnRunTheme.shapes.pill)
                .padding(horizontal = LearnRunTheme.spacing.sm, vertical = LearnRunTheme.spacing.xxs),
        style = LearnRunTheme.typography.caption,
        color = LearnRunTheme.colors.primaryText,
    )
}

@Composable
fun RecordsEmptyGuide(
    entry: RecordsEntry,
    onContinue: () -> Unit,
) {
    val label =
        when {
            entry.readiness == StageReadiness.NEEDS_ONBOARDING -> "온보딩 이어 하기"
            entry.pending != null || entry.readiness == StageReadiness.NEEDS_LADDER_SELECTION -> "측정 결과에서 이어 하기"
            else -> "첫 측정 시작"
        }
    LearnRunCard(Modifier.testTag("records_empty_guide")) {
        Text("내 수준에 맞는 달리기를 시작해요", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
        RecordsMessage("첫 측정 후 내 수준과 목표에 맞게 스테이지를 구성합니다")
        LearnRunPrimaryButton(
            label,
            onContinue,
            enabled = entry.readiness != StageReadiness.NEEDS_LADDER_SELECTION || entry.pending != null,
        )
        if (entry.readiness == StageReadiness.NEEDS_LADDER_SELECTION && entry.pending == null) {
            RecordsMessage("선택할 측정 결과를 불러오지 못했어요")
        }
    }
}

@Composable
fun RecordsMessage(text: String) {
    Text(text, style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textSecondary)
}

@Composable
private fun RecordsRetry(onRetry: () -> Unit) {
    Column {
        RecordsMessage("기록을 불러오지 못했어요")
        LearnRunTextButton("다시 시도", onRetry)
    }
}
