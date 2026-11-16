package com.learnrun.feature.records.list

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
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
import com.learnrun.core.designsystem.component.ScrollToTopOnTabReselect
import com.learnrun.core.designsystem.component.diorama.MiniIslandTile
import com.learnrun.core.designsystem.component.diorama.SettingsKey
import com.learnrun.core.designsystem.component.rememberStaggeredEntrance
import com.learnrun.core.designsystem.component.staggeredEnter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.feature.records.R
import com.learnrun.feature.records.album.AlbumThumbnail
import com.learnrun.feature.records.assessmentText
import com.learnrun.feature.records.distance.CumulativeDistanceCard
import com.learnrun.feature.records.distance.CumulativeDistanceLifecycle
import com.learnrun.feature.records.distance.CumulativeDistanceState
import com.learnrun.feature.records.distance.CumulativeDistanceViewModel
import com.learnrun.feature.records.distanceText
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.journeyStageText
import com.learnrun.feature.records.kindText
import com.learnrun.feature.records.recordIcon
import com.learnrun.feature.records.recordStartedAtText
import com.learnrun.feature.records.recordsSky
import com.learnrun.feature.records.recordsZone
import com.learnrun.feature.records.summary.SummaryState
import com.learnrun.feature.records.summary.SummaryViewModel
import com.learnrun.feature.records.summary.WeeklySummarySection
import com.learnrun.feature.records.verdictTextRes
import com.learnrun.feature.records.verdictTone
import kotlinx.coroutines.flow.Flow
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
 * 기록 탭. 지형 하늘 바탕에 제목·보상 세 칸·누적 거리·최근 7일 요약·성장세와 칼로리·체중 바로가기·앨범·최근 러닝을 차례로 쌓는다.
 * 첫 유효 측정·시작 강도 선택 전에도 같은 구성으로 보여 주고, 미완료 절차 안내는 스테이지 탭(003 잠금 화면)에 맡긴다.
 * 실력 측정(003 재측정)은 스테이지 탭과 설정의 운동 목표에서 연다.
 * 최근 러닝은 [RECENT_RUNS]개만 먼저 보이고 "더보기"를 누를 때마다 [MORE_RUNS]개씩 펼친다.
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
        header.weeklyCompleted != null || header.weeklyTarget != null ||
            entry == null || entry.readiness == StageReadiness.READY
    var visibleRuns by rememberSaveable { mutableIntStateOf(RECENT_RUNS) }
    val shownRuns = minOf(records.itemCount, visibleRuns)
    // 다음 page는 펼친 끝 행을 그릴 때 Paging이 미리 불러오므로, 불러온 기록이 펼친 개수보다 많을 때만 "더보기"를 둔다.
    val hasMoreRuns = records.itemCount > visibleRuns
    // 지연 목록(LazyColumn)이 아니라 한 번에 그려 두는 스크롤 칸이다. 누적 거리 카드는 처음 그릴 때 수십 ms가 걸려, 지연 목록에서는
    // 화면 밖으로 나갔다 돌아올 때마다(스크롤로 되돌아오기, 탭 다시 눌러 맨 위로 올리기) 그 카드에서 화면이 걸렸다(S15P31E104-619).
    // 최근 러닝은 펼친 개수만큼만 그리므로 목록이 길어지지 않는다.
    val scroll = rememberScrollState()
    ScrollToTopOnTabReselect(scroll)
    // 설정 탭처럼 제목 아래 카드가 차례로 올라온다. 화면을 열 때 한 번만 재생하고 스크롤로 다시 보인 카드는 다시 올라오지 않는다.
    val entrance = rememberStaggeredEntrance()
    Column(
        modifier
            .fillMaxSize()
            .recordsSky(zone, fromTop = false)
            .testTag("records_home")
            .verticalScroll(scroll)
            .padding(
                start = spacing.screenHorizontal,
                end = spacing.screenHorizontal,
                bottom = spacing.xxl + LocalNavIslandInset.current,
            ),
    ) {
        // 지난 달리기 조각은 붙여 그려야 해서 목록 간격 대신 항목마다 아래 여백을 둔다.
        Spaced { RecordsTitle() }
        // 카드는 위에서부터 순서대로 올라온다. 제목은 설정 탭 제목처럼 그대로 둔다.
        var order = 0
        val enter = { Modifier.staggeredEnter(entrance, order++) }
        if (showHeader) Spaced(enter()) { RecordsHeader(header) }
        if (cumulativeDistance != null) {
            Spaced(enter()) { CumulativeDistanceCard(cumulativeDistance, onRotateComparison, onRetryCumulativeDistance) }
        }
        if (summary != null) Spaced(enter()) { WeeklySummarySection(summary) }
        if (onOpenGrowth != null || onOpenWeight != null || onOpenWeeklyReport != null) {
            Spaced(enter()) { RecordsShortcuts(onOpenGrowth, onOpenWeight, onOpenWeeklyReport) }
        }
        if (onOpenAlbum != null && records.itemCount > 0) {
            Spaced(enter()) { AlbumEntryCard(records, entry?.currentStageNumber, onOpenAlbum, state.album) }
        }
        when {
            state.failed -> {
                Spaced(enter()) { RecordsMessage("기록 안내를 불러오지 못했어요. 화면을 다시 열어 주세요") }
            }

            records.loadState.refresh is LoadState.Loading && records.itemCount == 0 -> {
                Spaced(enter()) { RecordsMessage("기록을 불러오고 있어요") }
            }

            records.loadState.refresh is LoadState.Error -> {
                Spaced(enter()) { RecordsRetry { records.retry() } }
            }

            records.itemCount == 0 && records.loadState.refresh is LoadState.NotLoading -> {
                Spaced(enter()) { RecordsMessage("아직 러닝 기록이 없어요") }
            }
        }
        if (records.itemCount > 0) {
            // 최근 러닝 조각들은 한 장의 카드라 같은 순서로 함께 올라온다.
            RecordRows(records, shownRuns, hasMoreRuns, enter(), onOpenDetail) { visibleRuns += MORE_RUNS }
        }
        // 펼친 개수가 불러온 기록보다 많을 때만 다음 page 상태를 보인다. 미리 불러오는 동안에는 안내하지 않는다.
        if (visibleRuns > records.itemCount) {
            if (records.loadState.append is LoadState.Loading) Spaced(enter()) { RecordsMessage("기록을 더 불러오고 있어요") }
            if (records.loadState.append is LoadState.Error) Spaced(enter()) { RecordsRetry { records.retry() } }
        }
    }
}

@Composable
private fun Spaced(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier.fillMaxWidth().padding(bottom = LearnRunTheme.spacing.section)) { content() }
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

/** 최근 러닝(2026-11-06까지 "지난 러닝"). 앞에서 [count]개를 위·가운데·아래 조각으로 이어 한 장의 카드처럼 그리고, 남은 기록이 있으면 아래 조각에 "더보기"를 둔다. */
@Composable
private fun RecordRows(
    records: LazyPagingItems<RecordListItem>,
    count: Int,
    hasMore: Boolean,
    enter: Modifier,
    onOpenDetail: (Id) -> Unit,
    onMore: () -> Unit,
) {
    LearnRunCardSegment(LearnRunCardSegmentPosition.TOP, enter.fillMaxWidth()) {
        Text(
            "최근 러닝",
            style = LearnRunTheme.typography.title,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.padding(top = LearnRunTheme.spacing.cardPadding, bottom = LearnRunTheme.spacing.sm),
        )
    }
    val keyOf = records.itemKey { it.runId.toString() }
    for (index in 0 until count) {
        key(keyOf(index)) {
            val record = records[index]
            // "더보기"가 없으면 마지막 줄을 아래 조각에 넣는다. 빈 아래 조각은 낮아 모서리가 덜 둥글게 그려지기 때문이다.
            val last = !hasMore && index == count - 1
            LearnRunCardSegment(
                if (last) LearnRunCardSegmentPosition.BOTTOM else LearnRunCardSegmentPosition.MIDDLE,
                enter.fillMaxWidth(),
            ) {
                HorizontalDivider(color = LearnRunTheme.colors.line)
                record?.let { RecordRow(it) { onOpenDetail(it.runId) } }
                if (last) Box(Modifier.height(LearnRunTheme.spacing.sm))
            }
        }
    }
    if (hasMore) {
        LearnRunCardSegment(LearnRunCardSegmentPosition.BOTTOM, enter.fillMaxWidth()) {
            HorizontalDivider(color = LearnRunTheme.colors.line)
            Box(Modifier.fillMaxWidth().padding(vertical = LearnRunTheme.spacing.xs), contentAlignment = Alignment.Center) {
                LearnRunTextLink("더보기", onMore, Modifier.testTag("records_more"))
            }
        }
    }
}

/** 최근 러닝 한 줄. 앞에 종류·판정에 맞는 색 아이콘 키, 가운데에 날짜·종류와 판정 배지, 오른쪽에 거리·이동 시간을 둔다(DEC-011-14). */
@Composable
private fun RecordRow(
    item: RecordListItem,
    onClick: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    val icon = recordIcon(item.kind, item.verdict, item.promoted)
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("record_${item.runId}")
            .clickable(onClick = onClick)
            .padding(vertical = spacing.md),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 설정 그룹 머리와 같은 색 아이콘 키. 장식이라 접근성 문구는 없고 테스트용 tag만 둔다.
        Box(Modifier.testTag("record_icon_${icon.name}")) { SettingsKey(icon.icon, icon.tone) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
            Text(
                recordStartedAtText(item.startedAt, item.zoneId),
                style = LearnRunTheme.typography.caption,
                color = colors.textSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                Text(kindText(item.kind), style = LearnRunTheme.typography.title, color = colors.textPrimary)
                // 판정 배지는 종류 제목 옆에 붙인다. 서버 미반영 배지는 상세 머리에만 둔다(DEC-011-14).
                item.verdict?.let { RecordBadge(stringResource(verdictTextRes(it)), verdictTone(it)) }
                if (item.isNewResult) RecordBadge("새 결과", LearnRunStatusPillTone.VIOLET)
            }
            // 측정은 스테이지 기록이 아니라 번호를 붙이지 않는다. 기록 유지·도전은 여정 종류와 함께 보인다(FR-014).
            if (item.kind != RunKind.ASSESSMENT) {
                item.stageNumber?.let {
                    Text(journeyStageText(item.journeyKind, it), style = LearnRunTheme.typography.caption, color = colors.textSecondary)
                }
            }
            item.assessment?.let {
                Text(assessmentText(it), style = LearnRunTheme.typography.caption, color = colors.textSecondary)
            }
        }
        Text(
            "${distanceText(item.distanceMeters)} · ${durationText(item.movingMs)}",
            style = LearnRunTheme.typography.numberSmall,
            color = colors.textPrimary,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
fun RecordBadge(
    text: String,
    tone: LearnRunStatusPillTone = LearnRunStatusPillTone.BLUE,
) {
    LearnRunStatusPill(text, tone = tone, small = true)
}

/**
 * 앨범으로 가는 카드. [album](가장 최근 달의 최신 칸)이 있으면 러닝 앨범 칸과 같은 그림(사진 카드의 사진, 없으면 스테이지 섬)으로
 * 미리 보이고, 아직 못 읽었으면 최근 기록 날짜를 지형 섬 타일로 보인다.
 */
@Composable
private fun AlbumEntryCard(
    records: LazyPagingItems<RecordListItem>,
    stage: Int?,
    onOpenAlbum: () -> Unit,
    album: List<AlbumDayCell> = emptyList(),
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
                (album.firstOrNull()?.localDate ?: recent.firstOrNull())?.let { "앨범 · ${it.monthValue}월" } ?: "앨범",
                style = LearnRunTheme.typography.title,
                color = LearnRunTheme.colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            // "전체"의 최소 터치 영역(48dp)이 머리 줄을 키워 제목이 다른 카드보다 내려가지 않게, 줄 높이에는 넣지 않고
            // 터치 영역은 카드 여백으로 넘쳐 들어가게 둔다.
            LearnRunTextLink(
                "전체",
                onOpenAlbum,
                Modifier.layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, 0) { placeable.place(0, -placeable.height / 2) }
                },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            repeat(ALBUM_PREVIEW) { index ->
                val cell = album.getOrNull(index)
                val date = if (album.isEmpty()) recent.getOrNull(index) else cell?.localDate
                Box(Modifier.weight(1f).aspectRatio(1f)) {
                    if (cell != null) {
                        AlbumThumbnail(cell, Modifier.fillMaxSize().clip(LearnRunTheme.shapes.inset).clickable(onClick = onOpenAlbum))
                        // 날짜 표시는 원래 섬 타일과 같은 모양(숫자만)을 그대로 쓴다.
                        Text(
                            cell.localDate.dayOfMonth.toString(),
                            style = LearnRunTheme.typography.numberSmall,
                            color = LearnRunTheme.colors.textPrimary,
                            modifier = Modifier.padding(spacing.xs),
                        )
                    } else if (date != null) {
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

/** 최근 러닝을 처음 보이는 개수와 "더보기" 한 번에 더 펼치는 개수. */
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
