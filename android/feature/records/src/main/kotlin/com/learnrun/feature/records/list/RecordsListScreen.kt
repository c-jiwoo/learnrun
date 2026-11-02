package com.learnrun.feature.records.list

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunCardSegment
import com.learnrun.core.designsystem.component.LearnRunCardSegmentPosition
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunSoftIconTile
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.component.diorama.CityIslandScene
import com.learnrun.core.designsystem.component.diorama.CityIslandSceneKind
import com.learnrun.core.designsystem.component.diorama.Island
import com.learnrun.core.designsystem.component.diorama.IslandDetail
import com.learnrun.core.designsystem.component.diorama.MiniIslandTile
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.feature.records.assessmentText
import com.learnrun.feature.records.distance.CumulativeDistanceCard
import com.learnrun.feature.records.distance.CumulativeDistanceLifecycle
import com.learnrun.feature.records.distance.CumulativeDistanceState
import com.learnrun.feature.records.distance.CumulativeDistanceViewModel
import com.learnrun.feature.records.distanceText
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.kindText
import com.learnrun.feature.records.recordsSky
import com.learnrun.feature.records.recordsZone
import com.learnrun.feature.records.summary.SummaryState
import com.learnrun.feature.records.summary.SummaryViewModel
import com.learnrun.feature.records.summary.WeeklySummarySection
import com.learnrun.feature.records.verdictTextRes
import com.learnrun.feature.records.verdictTone
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.learnrun.core.designsystem.R as DesignR

@Composable
fun RecordsListRoute(
    viewModel: RecordsListViewModel,
    onOpenDetail: (Id) -> Unit,
    onContinue: (RecordsEntry) -> Unit,
    onReassess: () -> Unit,
    summaryViewModel: SummaryViewModel? = null,
    cumulativeDistanceViewModel: CumulativeDistanceViewModel? = null,
    onOpenAlbum: (() -> Unit)? = null,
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
        onOpenAlbum = onOpenAlbum,
    )
}

/** 고정된 목록([pages])으로 그린다. 화면 갤러리처럼 ViewModel 없이 상태만 넣어 볼 때 쓴다. */
@Composable
fun RecordsListScreen(
    state: RecordsListState,
    pages: Flow<PagingData<RecordListItem>>,
    summary: SummaryState? = null,
    cumulativeDistance: CumulativeDistanceState? = null,
    onOpenAlbum: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    RecordsListScreen(
        state,
        pages.collectAsLazyPagingItems(),
        {},
        {},
        {},
        summary,
        cumulativeDistance,
        onOpenAlbum = onOpenAlbum,
        modifier = modifier,
    )
}

/**
 * 기록 탭. 지형 하늘 바탕에 제목·보상 세 칸·누적 거리·최근 7일 요약·앨범·지난 달리기를 차례로 쌓는다.
 * 첫 유효 측정·시작 강도 선택 전([RecordsEntry.readiness]가 READY가 아니거나 이어 할 측정이 있음)에는 맨 위에 출발선 섬과 이어 하기 안내를 크게 둔다.
 */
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
    onOpenAlbum: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    val entry = state.entry
    val zone = recordsZone(entry?.currentStageNumber)
    val guide = entry != null && (entry.pending != null || entry.readiness != StageReadiness.READY)
    // 첫 측정 전이고 최근 기록도 없으면 빈 요약 대신 앞으로 생길 항목을 안내한다.
    val previewOnly = guide && summary?.summary?.runCount == 0 && records.itemCount == 0
    val header = state.header
    val showHeader = header.rewards != null || header.weeklyCompleted != null || header.weeklyTarget != null || !guide
    LazyColumn(
        modifier = modifier.fillMaxSize().recordsSky(zone, fromTop = guide).testTag("records_home"),
        contentPadding =
            PaddingValues(
                start = spacing.screenHorizontal,
                end = spacing.screenHorizontal,
                bottom = spacing.xxl + LocalNavIslandInset.current,
            ),
    ) {
        // 지난 달리기 조각은 붙여 그려야 해서 목록 간격 대신 항목마다 아래 여백을 둔다.
        if (guide && entry != null) {
            spaced { RecordsStartHero(entry, onContinue = { onContinue(entry) }) }
        } else {
            spaced { RecordsTitle(entry?.canReassess == true, onReassess) }
        }
        if (showHeader) spaced { RecordsHeader(header) }
        if (cumulativeDistance != null) {
            spaced { CumulativeDistanceCard(cumulativeDistance, onRotateComparison, onRetryCumulativeDistance) }
        }
        if (previewOnly) {
            spaced { RecordsComingCard() }
        } else if (summary != null) {
            spaced { WeeklySummarySection(summary, entry, onContinue, showGuide = !guide) }
        }
        if (guide && entry?.canReassess == true) {
            spaced {
                LearnRunKeycapButton(
                    "실력 재기",
                    onReassess,
                    Modifier.testTag("records_reassess"),
                    style = LearnRunKeycapStyle.SECONDARY,
                    leadingIcon = DesignR.drawable.ic_lucide_activity,
                )
            }
        }
        if (onOpenAlbum != null && records.itemCount > 0) {
            spaced { AlbumEntryCard(records, entry?.currentStageNumber, onOpenAlbum) }
        }
        when {
            state.failed -> spaced { RecordsMessage("기록 안내를 불러오지 못했어요. 화면을 다시 열어 주세요") }
            records.loadState.refresh is LoadState.Loading && records.itemCount == 0 -> spaced { RecordsMessage("기록을 불러오고 있어요") }
            records.loadState.refresh is LoadState.Error -> spaced { RecordsRetry { records.retry() } }
            records.itemCount == 0 && entry?.readiness == StageReadiness.READY -> spaced { RecordsMessage("아직 러닝 기록이 없어요") }
        }
        if (records.itemCount > 0) recordRows(records, entry?.currentStageNumber, onOpenDetail)
        if (records.loadState.append is LoadState.Loading) spaced { RecordsMessage("기록을 더 불러오고 있어요") }
        if (records.loadState.append is LoadState.Error) spaced { RecordsRetry { records.retry() } }
    }
}

private fun LazyListScope.spaced(content: @Composable () -> Unit) {
    item { Box(Modifier.fillMaxWidth().padding(bottom = LearnRunTheme.spacing.section)) { content() } }
}

@Composable
private fun RecordsTitle(
    canReassess: Boolean,
    onReassess: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(top = LearnRunTheme.spacing.xxl, bottom = LearnRunTheme.spacing.xxs),
        verticalAlignment = Alignment.Bottom,
    ) {
        RecordsTitleText(Modifier.weight(1f))
        if (canReassess) {
            Box(Modifier.padding(bottom = LearnRunTheme.spacing.xxs).width(IntrinsicSize.Max)) {
                LearnRunKeycapButton(
                    "실력 재기",
                    onReassess,
                    Modifier.testTag("records_reassess"),
                    style = LearnRunKeycapStyle.SECONDARY,
                    leadingIcon = DesignR.drawable.ic_lucide_activity,
                )
            }
        }
    }
}

@Composable
private fun RecordsTitleText(modifier: Modifier = Modifier) {
    Column(modifier) {
        Text("나의 기록", style = LearnRunTheme.typography.labelSmall, color = LearnRunTheme.colors.textStrong)
        Text(
            "기록",
            style = LearnRunTheme.typography.display,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
    }
}

/** 지난 달리기. 여러 항목을 위·가운데·아래 조각으로 이어 한 장의 카드처럼 그린다. */
private fun LazyListScope.recordRows(
    records: LazyPagingItems<RecordListItem>,
    stage: Int?,
    onOpenDetail: (Id) -> Unit,
) {
    item(key = "records_rows_top") {
        LearnRunCardSegment(LearnRunCardSegmentPosition.TOP, Modifier.fillMaxWidth()) {
            Text(
                "지난 러닝",
                style = LearnRunTheme.typography.title,
                color = LearnRunTheme.colors.textPrimary,
                modifier = Modifier.padding(top = LearnRunTheme.spacing.cardPadding, bottom = LearnRunTheme.spacing.sm),
            )
        }
    }
    items(count = records.itemCount, key = records.itemKey { it.runId.toString() }) { index ->
        val record = records[index]
        LearnRunCardSegment(LearnRunCardSegmentPosition.MIDDLE, Modifier.fillMaxWidth()) {
            HorizontalDivider(color = LearnRunTheme.colors.line)
            record?.let { RecordRow(it, stage) { onOpenDetail(it.runId) } }
        }
    }
    item(key = "records_rows_bottom") {
        LearnRunCardSegment(LearnRunCardSegmentPosition.BOTTOM, Modifier.fillMaxWidth()) {
            Box(Modifier.height(LearnRunTheme.spacing.sm))
        }
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("M월 d일 EEEE", Locale.KOREAN)

internal fun dateText(date: LocalDate): String = date.format(dateFormat)

@Composable
private fun RecordRow(
    item: RecordListItem,
    stage: Int?,
    onClick: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("record_${item.runId}")
            .clickable(onClick = onClick)
            .padding(vertical = spacing.md),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Island(stage = stage ?: 1, detail = IslandDetail.MINI, modifier = Modifier.size(LearnRunTheme.sizes.iconTile))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
            Text(dateText(item.localDate), style = LearnRunTheme.typography.caption, color = colors.textSecondary)
            if (item.isNewResult || item.notUploaded) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                    if (item.isNewResult) RecordBadge("새 결과", LearnRunStatusPillTone.VIOLET)
                    if (item.notUploaded) RecordBadge("아직 올라가지 않음", LearnRunStatusPillTone.ORANGE)
                }
            }
            Text(kindText(item.kind), style = LearnRunTheme.typography.title, color = colors.textPrimary)
            item.assessment?.let {
                Text(assessmentText(it), style = LearnRunTheme.typography.caption, color = colors.textSecondary)
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(
                "${distanceText(item.distanceMeters)} · ${durationText(item.movingMs)}",
                style = LearnRunTheme.typography.numberSmall,
                color = colors.textPrimary,
                textAlign = TextAlign.End,
            )
            item.verdict?.let { RecordBadge(stringResource(verdictTextRes(it)), verdictTone(it)) }
        }
    }
}

internal fun judgementTone(status: JudgementStatus): LearnRunStatusPillTone =
    when (status) {
        JudgementStatus.PASSED -> LearnRunStatusPillTone.BLUE
        JudgementStatus.FAILED -> LearnRunStatusPillTone.GRAY
        JudgementStatus.PENDING -> LearnRunStatusPillTone.AMBER
        JudgementStatus.NOT_APPLICABLE -> LearnRunStatusPillTone.GRAY
    }

@Composable
fun RecordBadge(
    text: String,
    tone: LearnRunStatusPillTone = LearnRunStatusPillTone.BLUE,
) {
    LearnRunStatusPill(text, tone = tone, small = true)
}

/** 앨범으로 가는 카드. 최근 기록 날짜 네 개를 지형 섬 타일로 미리 보인다. */
@Composable
private fun AlbumEntryCard(
    records: LazyPagingItems<RecordListItem>,
    stage: Int?,
    onOpenAlbum: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    val recent =
        records.itemSnapshotList.items
            .map { it.localDate }
            .distinct()
            .take(ALBUM_PREVIEW)
    val zoneIndex = ((stage ?: 1) - 1) / STAGES_PER_ZONE
    LearnRunCard(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                recent.firstOrNull()?.let { "앨범 · ${it.monthValue}월" } ?: "앨범",
                style = LearnRunTheme.typography.title,
                color = LearnRunTheme.colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            LearnRunTextLink("전체", onOpenAlbum)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            repeat(ALBUM_PREVIEW) { index ->
                val date = recent.getOrNull(index)
                Box(Modifier.weight(1f).aspectRatio(1f)) {
                    if (date != null) {
                        MiniIslandTile(zoneIndex, Modifier.fillMaxSize().clip(LearnRunTheme.shapes.inset).clickable(onClick = onOpenAlbum))
                        Text(
                            date.dayOfMonth.toString(),
                            style = LearnRunTheme.typography.numberSmall,
                            color = LearnRunTheme.colors.textPrimary,
                            modifier = Modifier.padding(spacing.xs),
                        )
                    }
                }
            }
        }
    }
}

private const val ALBUM_PREVIEW = 4
private const val STAGES_PER_ZONE = 3

/**
 * 첫 측정 전 머리. 도시 섬 출발선 위에 제목을 얹고, 아래 카드에서 미완료 절차(온보딩·측정 결과 선택·첫 측정)로 이어 준다.
 */
@Composable
private fun RecordsStartHero(
    entry: RecordsEntry,
    onContinue: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
        Box(Modifier.fillMaxWidth().height(LearnRunTheme.sizes.recordHero)) {
            CityIslandScene(
                CityIslandSceneKind.START,
                Modifier.fillMaxSize().padding(top = LearnRunTheme.spacing.xxl * 2, end = LearnRunTheme.spacing.xxl),
                nodeLabel = "출발선",
            )
            RecordsTitleText(Modifier.statusBarsPadding().padding(top = LearnRunTheme.spacing.xxl))
        }
        RecordsEmptyGuide(entry, onContinue)
    }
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
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        Modifier.fillMaxWidth().testTag("records_empty_guide"),
        contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, top = spacing.xl, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Text(
            "아직 출발선에 서 있어요",
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "먼저 실력을 재면 지금 몸에 맞는 스테이지 1과 페이스 범위를 정해 드려요. 걷기를 섞어도 괜찮아요.",
            style = LearnRunTheme.typography.body,
            color = LearnRunTheme.colors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        LearnRunKeycapButton(
            label,
            onContinue,
            Modifier.padding(top = spacing.sm),
            enabled = entry.readiness != StageReadiness.NEEDS_LADDER_SELECTION || entry.pending != null,
            leadingIcon = DesignR.drawable.ic_lucide_timer,
        )
        if (entry.readiness == StageReadiness.NEEDS_LADDER_SELECTION && entry.pending == null) {
            RecordsMessage("선택할 측정 결과를 불러오지 못했어요")
        }
    }
}

/** 첫 측정 뒤 이 화면에 생길 항목 안내. */
@Composable
private fun RecordsComingCard() {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val rows =
        listOf(
            Triple(DesignR.drawable.ic_lucide_activity, "성장세", "이어 달린 시간이 늘어나는 모습"),
            Triple(DesignR.drawable.ic_lucide_chart_column, "최근 7일 요약과 1km 구간", "거리, 시간, 평균 페이스"),
            Triple(DesignR.drawable.ic_lucide_flag, "이번 주 기록과 앨범", "주 목표를 채워 가는 날들"),
        )
    val tiles =
        listOf(
            Triple(colors.surfaceTint, colors.cardLip, colors.primaryText),
            Triple(colors.selectedSurface, colors.focusLip, colors.accentText),
            Triple(colors.successBackground, colors.successLip, colors.successText),
        )
    LearnRunCard(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text("첫 측정을 마치면 여기에 생겨요", style = LearnRunTheme.typography.labelSmall, color = colors.textStrong)
        rows.forEachIndexed { index, (icon, title, body) ->
            val (background, lip, tint) = tiles[index]
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
                LearnRunSoftIconTile(icon, background, lip, tint)
                Column {
                    Text(title, style = LearnRunTheme.typography.label, color = colors.textPrimary)
                    Text(
                        body,
                        style = LearnRunTheme.typography.caption,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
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
