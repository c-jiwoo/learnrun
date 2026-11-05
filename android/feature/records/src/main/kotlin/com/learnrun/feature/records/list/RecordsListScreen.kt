package com.learnrun.feature.records.list

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunCardSegment
import com.learnrun.core.designsystem.component.LearnRunCardSegmentPosition
import com.learnrun.core.designsystem.component.LearnRunSoftIconTile
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.component.diorama.Island
import com.learnrun.core.designsystem.component.diorama.IslandDetail
import com.learnrun.core.designsystem.component.diorama.MiniIslandTile
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.feature.records.R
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
    summaryViewModel: SummaryViewModel? = null,
    cumulativeDistanceViewModel: CumulativeDistanceViewModel? = null,
    onOpenAlbum: (() -> Unit)? = null,
    onOpenGrowth: (() -> Unit)? = null,
    onOpenWeight: (() -> Unit)? = null,
    onOpenWeeklyReport: (() -> Unit)? = null,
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
        summary,
        cumulative,
        { cumulativeDistanceViewModel?.rotate() },
        { cumulativeDistanceViewModel?.onEnter() },
        onOpenAlbum = onOpenAlbum,
        onOpenGrowth = onOpenGrowth,
        onOpenWeight = onOpenWeight,
        onOpenWeeklyReport = onOpenWeeklyReport,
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
    onOpenGrowth: (() -> Unit)? = null,
    onOpenWeight: (() -> Unit)? = null,
    onOpenWeeklyReport: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    RecordsListScreen(
        state,
        pages.collectAsLazyPagingItems(),
        {},
        summary,
        cumulativeDistance,
        onOpenAlbum = onOpenAlbum,
        onOpenGrowth = onOpenGrowth,
        onOpenWeight = onOpenWeight,
        onOpenWeeklyReport = onOpenWeeklyReport,
        modifier = modifier,
    )
}

/**
 * 기록 탭. 지형 하늘 바탕에 제목·보상 세 칸·누적 거리·최근 7일 요약·성장세와 칼로리·체중 바로가기·앨범·지난 러닝을 차례로 쌓는다.
 * 첫 유효 측정·시작 강도 선택 전에도 같은 구성으로 보여 주고, 미완료 절차 안내는 스테이지 탭(003 잠금 화면)에 맡긴다.
 * 실력 측정(003 재측정)은 스테이지 탭과 설정의 운동 목표에서 연다.
 * 지난 러닝은 [RECENT_RUNS]개만 먼저 보이고 "더보기"를 누를 때마다 [MORE_RUNS]개씩 펼친다.
 */
@Composable
fun RecordsListScreen(
    state: RecordsListState,
    records: LazyPagingItems<RecordListItem>,
    onOpenDetail: (Id) -> Unit,
    summary: SummaryState? = null,
    cumulativeDistance: CumulativeDistanceState? = null,
    onRotateComparison: () -> Unit = {},
    onRetryCumulativeDistance: () -> Unit = {},
    onOpenAlbum: (() -> Unit)? = null,
    onOpenGrowth: (() -> Unit)? = null,
    onOpenWeight: (() -> Unit)? = null,
    onOpenWeeklyReport: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    val entry = state.entry
    val zone = recordsZone(entry?.currentStageNumber)
    val header = state.header
    // 첫 측정 전처럼 보여 줄 값이 하나도 없으면 "정보 없음" 칸만 남으니 머리를 숨긴다.
    val showHeader =
        header.rewards != null || header.weeklyCompleted != null || header.weeklyTarget != null ||
            entry == null || entry.readiness == StageReadiness.READY
    var visibleRuns by rememberSaveable { mutableIntStateOf(RECENT_RUNS) }
    val shownRuns = minOf(records.itemCount, visibleRuns)
    // 다음 page는 펼친 끝 행을 그릴 때 Paging이 미리 불러오므로, 불러온 기록이 펼친 개수보다 많을 때만 "더보기"를 둔다.
    val hasMoreRuns = records.itemCount > visibleRuns
    LazyColumn(
        modifier = modifier.fillMaxSize().recordsSky(zone, fromTop = false).testTag("records_home"),
        contentPadding =
            PaddingValues(
                start = spacing.screenHorizontal,
                end = spacing.screenHorizontal,
                bottom = spacing.xxl + LocalNavIslandInset.current,
            ),
    ) {
        // 지난 달리기 조각은 붙여 그려야 해서 목록 간격 대신 항목마다 아래 여백을 둔다.
        spaced { RecordsTitle() }
        if (showHeader) spaced { RecordsHeader(header) }
        if (cumulativeDistance != null) {
            spaced { CumulativeDistanceCard(cumulativeDistance, onRotateComparison, onRetryCumulativeDistance) }
        }
        if (summary != null) spaced { WeeklySummarySection(summary) }
        if (onOpenGrowth != null || onOpenWeight != null || onOpenWeeklyReport != null) {
            spaced { RecordsShortcuts(onOpenGrowth, onOpenWeight, onOpenWeeklyReport) }
        }
        if (onOpenAlbum != null && records.itemCount > 0) {
            spaced { AlbumEntryCard(records, entry?.currentStageNumber, onOpenAlbum) }
        }
        when {
            state.failed -> spaced { RecordsMessage("기록 안내를 불러오지 못했어요. 화면을 다시 열어 주세요") }
            records.loadState.refresh is LoadState.Loading && records.itemCount == 0 -> spaced { RecordsMessage("기록을 불러오고 있어요") }
            records.loadState.refresh is LoadState.Error -> spaced { RecordsRetry { records.retry() } }
            records.itemCount == 0 && records.loadState.refresh is LoadState.NotLoading -> spaced { RecordsMessage("아직 러닝 기록이 없어요") }
        }
        if (records.itemCount > 0) {
            recordRows(records, shownRuns, hasMoreRuns, entry?.currentStageNumber, onOpenDetail) { visibleRuns += MORE_RUNS }
        }
        // 펼친 개수가 불러온 기록보다 많을 때만 다음 page 상태를 보인다. 미리 불러오는 동안에는 안내하지 않는다.
        if (visibleRuns > records.itemCount) {
            if (records.loadState.append is LoadState.Loading) spaced { RecordsMessage("기록을 더 불러오고 있어요") }
            if (records.loadState.append is LoadState.Error) spaced { RecordsRetry { records.retry() } }
        }
    }
}

private fun LazyListScope.spaced(content: @Composable () -> Unit) {
    item { Box(Modifier.fillMaxWidth().padding(bottom = LearnRunTheme.spacing.section)) { content() } }
}

@Composable
private fun RecordsTitle() {
    RecordsTitleText(
        Modifier.fillMaxWidth().statusBarsPadding().padding(top = LearnRunTheme.spacing.xxl, bottom = LearnRunTheme.spacing.xxs),
    )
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

/** 지난 러닝. 앞에서 [count]개를 위·가운데·아래 조각으로 이어 한 장의 카드처럼 그리고, 남은 기록이 있으면 아래 조각에 "더보기"를 둔다. */
private fun LazyListScope.recordRows(
    records: LazyPagingItems<RecordListItem>,
    count: Int,
    hasMore: Boolean,
    stage: Int?,
    onOpenDetail: (Id) -> Unit,
    onMore: () -> Unit,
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
    items(count = count, key = records.itemKey { it.runId.toString() }) { index ->
        val record = records[index]
        LearnRunCardSegment(LearnRunCardSegmentPosition.MIDDLE, Modifier.fillMaxWidth()) {
            HorizontalDivider(color = LearnRunTheme.colors.line)
            record?.let { RecordRow(it, stage) { onOpenDetail(it.runId) } }
        }
    }
    item(key = "records_rows_bottom") {
        LearnRunCardSegment(LearnRunCardSegmentPosition.BOTTOM, Modifier.fillMaxWidth()) {
            if (hasMore) {
                HorizontalDivider(color = LearnRunTheme.colors.line)
                Box(Modifier.fillMaxWidth().padding(vertical = LearnRunTheme.spacing.xs), contentAlignment = Alignment.Center) {
                    LearnRunTextLink("더보기", onMore, Modifier.testTag("records_more"))
                }
            } else {
                Box(Modifier.height(LearnRunTheme.spacing.sm))
            }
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

/** 지난 러닝을 처음 보이는 개수와 "더보기" 한 번에 더 펼치는 개수. */
internal const val RECENT_RUNS = 5
internal const val MORE_RUNS = 10

/**
 * 성장세·칼로리·체중·주간 리포트로 가는 바로가기. 성장세와 칼로리·체중은 한 줄에 나란히 두고(한쪽만 있으면 그 카드만 넓게),
 * 018 주간 리포트는 그 아래 가로로 긴 카드 한 장으로 둔다.
 */
@Composable
private fun RecordsShortcuts(
    onOpenGrowth: (() -> Unit)?,
    onOpenWeight: (() -> Unit)?,
    onOpenWeeklyReport: (() -> Unit)?,
) {
    val colors = LearnRunTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
        if (onOpenGrowth != null || onOpenWeight != null) RecordsShortcutRow(onOpenGrowth, onOpenWeight)
        if (onOpenWeeklyReport != null) {
            RecordsWideShortcutCard(
                icon = DesignR.drawable.ic_lucide_chart_column,
                tile = Triple(colors.selectedSurface, colors.focusLip, colors.accentText),
                title = stringResource(R.string.weekly_report_entry),
                body = "지난주 러닝을 한눈에",
                onClick = onOpenWeeklyReport,
                modifier = Modifier.fillMaxWidth().testTag("records_weekly_entry"),
            )
        }
    }
}

@Composable
private fun RecordsShortcutRow(
    onOpenGrowth: (() -> Unit)?,
    onOpenWeight: (() -> Unit)?,
) {
    val colors = LearnRunTheme.colors
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
        if (onOpenGrowth != null) {
            RecordsShortcutCard(
                icon = DesignR.drawable.ic_lucide_activity,
                tile = Triple(colors.surfaceTint, colors.cardLip, colors.primaryText),
                title = "성장세",
                body = "처음과 지금 비교하기",
                onClick = onOpenGrowth,
                modifier = Modifier.weight(1f).fillMaxHeight().testTag("records_open_growth"),
            )
        }
        if (onOpenWeight != null) {
            RecordsShortcutCard(
                icon = DesignR.drawable.ic_lucide_flame,
                tile = Triple(colors.successBackground, colors.successLip, colors.successText),
                title = stringResource(R.string.weight_title),
                body = "소모 칼로리와 체중",
                onClick = onOpenWeight,
                modifier = Modifier.weight(1f).fillMaxHeight().testTag("records_weight_entry"),
            )
        }
    }
}

@Composable
private fun RecordsShortcutCard(
    @DrawableRes icon: Int,
    tile: Triple<Color, Color, Color>,
    title: String,
    body: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        modifier.clip(LearnRunTheme.shapes.card).clickable(onClickLabel = "$title 열기", role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LearnRunSoftIconTile(icon, tile.first, tile.second, tile.third)
            Box(Modifier.weight(1f))
            Icon(
                painterResource(DesignR.drawable.ic_lucide_chevron_right),
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(LearnRunTheme.sizes.icon),
            )
        }
        Text(title, style = LearnRunTheme.typography.title, color = colors.textPrimary)
        Text(body, style = LearnRunTheme.typography.caption, color = colors.textSecondary)
    }
}

/** 가로로 긴 바로가기 카드. 아이콘 타일 옆에 제목·설명을 두고 오른쪽 끝에 화살표를 둔다. */
@Composable
private fun RecordsWideShortcutCard(
    @DrawableRes icon: Int,
    tile: Triple<Color, Color, Color>,
    title: String,
    body: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(modifier.clip(LearnRunTheme.shapes.card).clickable(onClickLabel = "$title 열기", role = Role.Button, onClick = onClick)) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
            LearnRunSoftIconTile(icon, tile.first, tile.second, tile.third)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                Text(title, style = LearnRunTheme.typography.title, color = colors.textPrimary)
                Text(body, style = LearnRunTheme.typography.caption, color = colors.textSecondary)
            }
            Icon(
                painterResource(DesignR.drawable.ic_lucide_chevron_right),
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(LearnRunTheme.sizes.icon),
            )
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
