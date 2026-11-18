package com.learnrun.feature.records.album

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunInsetTile
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.LearnRunStepButton
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.component.LearnRunTopBarDefaults
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.component.diorama.Island
import com.learnrun.core.designsystem.component.diorama.IslandDetail
import com.learnrun.core.designsystem.component.diorama.MiniIslandTile
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumMonth
import com.learnrun.feature.records.R
import com.learnrun.feature.records.RecordStat
import com.learnrun.feature.records.recordsSky
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID
import com.learnrun.core.designsystem.R as DesignR

/** 앨범 하루 시트가 떠 있으면 앱이 하단 메뉴를 숨겨 시트가 화면 아래까지 덮게 한다. [com.learnrun.feature.stage.home.StageHomeChrome]과 같은 방식이다. */
object AlbumChrome {
    var coversBottomBar by mutableStateOf(false)
        internal set
}

@Composable
fun AlbumRoute(
    viewModel: AlbumViewModel,
    onBack: () -> Unit,
    onOpenDetail: (Id) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val day by viewModel.day.collectAsStateWithLifecycle()
    var originalId by remember(day.date) { mutableStateOf<Id?>(null) }
    // 하루 시트에서 보던 러닝. 기록 상세에 다녀오는 동안 시트가 다시 그려져도 그 카드로 돌아오게 여기 둔다.
    var currentRun by rememberSaveable(day.date) { mutableStateOf<String?>(null) }
    val original = day.runs?.flatMap { it.cards }?.firstOrNull { it.id == originalId }
    // 크게 보기를 닫으면 보던 카드로 돌아가게 하루 시트를 내리지 않고 그 위에 띄운다.
    // 하루 시트는 별도 창이 아니라 앨범 화면 안에 그린다. 기록 상세로 가고 올 때 앨범과 같이 전환되고,
    // 시스템 뒤로가기도 창이 가로채지 않는다(S15P31E104-665).
    val dayOpen = day.date != null
    // 이 날짜의 시트를 한 번 띄웠으면, 상세에서 돌아와 다시 그릴 때 아래에서 올라오지 않고 열린 채로 보인다.
    var daySheetShown by rememberSaveable(day.date) { mutableStateOf(false) }
    // LearnRunSheet는 이 값을 처음 그릴 때만 읽는다. 그 뒤 닫았다 다시 열거나 다른 날짜를 열면 늘 아래에서 올라오므로 키를 두지 않는다.
    val animateDaySheet = remember { !daySheetShown }
    LaunchedEffect(dayOpen) { if (dayOpen) daySheetShown = true }
    // 닫으면 뷰모델이 바로 날짜를 비운다. 시트가 내려가는 동안에는 마지막으로 열려 있던 날을 그대로 그려 "불러오는 중"으로 바뀌지 않게 한다.
    var lastOpenDay by remember { mutableStateOf(day) }
    SideEffect { if (dayOpen) lastOpenDay = day }
    val sheetDay = if (dayOpen) day else lastOpenDay
    BackHandler(enabled = dayOpen, onBack = viewModel::closeDay)
    // 시트가 떠 있는 동안 하단 메뉴를 숨겨 시트가 화면 아래까지 덮게 한다.
    DisposableEffect(dayOpen) {
        AlbumChrome.coversBottomBar = dayOpen
        onDispose { AlbumChrome.coversBottomBar = false }
    }
    Box(Modifier.fillMaxSize()) {
        AlbumScreen(state, onBack, viewModel::moveMonth, viewModel::openDay, viewModel::openLatest, onSelectMonth = viewModel::selectMonth)
        AlbumDaySheet(
            visible = dayOpen,
            state = sheetDay,
            onDismiss = viewModel::closeDay,
            onDetail = onOpenDetail,
            onOriginal = { originalId = it.id },
            currentRun = currentRun,
            onCurrentRunChange = { currentRun = it.toString() },
            animateInitially = animateDaySheet,
        )
    }
    original?.let { card ->
        val index = day.runs?.indexOfFirst { run -> run.cards.any { it.id == card.id } } ?: -1
        val runId = day.runs?.getOrNull(index)?.id
        val date = day.date
        OriginalCardViewer(
            card,
            onDismiss = { originalId = null },
            subtitle =
                date?.let {
                    val title = dayTitle(it)
                    if ((day.runs?.size ?: 0) > 1) stringResource(R.string.album_viewer_sub, title, index + 1) else title
                },
            onDetail = runId?.let { id -> { onOpenDetail(id) } },
        )
    }
}

// 바탕 하늘 지형. 칸 그림과 겹치지 않게 앨범 화면 전체는 강변 하늘로 둔다.
private const val SKY_ZONE = 1

// 4열 격자(DEC-011-16). 그 달 날짜를 모두 이어 세로로 스크롤한다.
private const val COLUMNS = 4

// 칸 그림 비율(가로:세로). 009 카드(1080×1350)와 같은 4:5라 사진이 잘리지 않는다.
private const val CELL_RATIO = 4f / 5f

// 칸 안 섬 자리·크기는 고정한다. 기록 판이 없으니 칸 가운데보다 조금 아래(세로 편향 0.25 ≈ 위에서 56%)에 둔다.
private const val ISLAND_WIDTH_FRACTION = 0.9f
private const val ISLAND_RATIO = 1.34f
private const val ISLAND_BIAS_Y = 0.25f

// 칸 썸네일은 원본(1080×1350)을 이만큼 줄여 읽는다. 칸 폭(약 80dp)보다 넉넉하다.
private const val THUMB_SAMPLE = 4

private const val METERS_PER_KM = 1000.0

// 썸네일 캐시 크기(약 한 달 31칸 + 여유). 칸 하나는 270×337 ARGB라 약 360KB다.
private const val THUMB_CACHE_BYTES = 16 * 1024 * 1024
private const val BYTES_PER_PIXEL = 4

/**
 * 러닝 앨범(US5, DEC-011-16). 위에 공용 뒤로 키와 제목, 스크롤해도 위에 붙는 달 카드(달 이동·달린 날·총 거리·사진 카드)를 두고,
 * 그 달 날짜를 최신순 4열로 이어 붙인다. 칸에는 사진 카드의 사진만 담은 이미지나 그날 스테이지 섬과 날짜만 그린다.
 * 기록 값은 칸을 눌러 여는 하루 시트([AlbumDaySheet])에서 본다. 기록 없는 달에는 기록이 있는 가장 최근 달로 가는 키([onLatest])를 둔다.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumScreen(
    state: AlbumState,
    onBack: () -> Unit,
    onMonth: (Long) -> Unit,
    onDay: (AlbumDayCell) -> Unit,
    onLatest: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectMonth: (YearMonth) -> Unit = {},
) {
    val spacing = LearnRunTheme.spacing
    val album = state.album
    var picking by remember { mutableStateOf(false) }
    if (picking) {
        MonthPickerDialog(state, onSelect = {
            onSelectMonth(it)
            picking = false
        }, onDismiss = { picking = false })
    }
    LazyColumn(
        modifier =
            modifier
                .fillMaxSize()
                .recordsSky(LearnRunTheme.zones.all[SKY_ZONE])
                // 위에 붙는 달 카드가 상태바 밑으로 들어가지 않게 목록 전체를 상태바 아래에서 시작한다.
                .statusBarsPadding()
                .testTag("album_list"),
        // 하단 메뉴 아일랜드가 본문 위에 떠 있으므로 마지막 내용이 아일랜드에 가리지 않게 그 높이만큼 더 띄운다.
        contentPadding =
            PaddingValues(
                start = spacing.screenHorizontal,
                end = spacing.screenHorizontal,
                bottom = spacing.xxl + LocalNavIslandInset.current,
            ),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        item {
            LearnRunTopBar(
                title = stringResource(R.string.album_title),
                onBack = onBack,
                // 다른 하위 화면과 같은 뒤로 키(기본 설명 "뒤로"). 목록 여백(screenHorizontal)에 xxs를 더해 다른 화면의 xl 자리와 맞춘다.
                backButtonModifier = Modifier.testTag("album_back"),
                horizontalPadding = spacing.xxs,
                // 목록이 상태 표시줄 아래에서 시작하므로 그 아래 여백만 둔다. 다른 하위 화면 뒤로 키와 같은 높이다(S15P31E104-676).
                modifier = Modifier.padding(top = LearnRunTopBarDefaults.pageTopPadding),
            )
        }
        stickyHeader {
            MonthCard(state, album, onMonth, Modifier.padding(vertical = spacing.xs), onPick = { picking = true })
        }
        when {
            state.failed -> {
                item { AlbumMessage(stringResource(R.string.album_error)) }
            }

            album == null -> {
                item { AlbumMessage(stringResource(R.string.album_loading)) }
            }

            album.cells.isEmpty() -> {
                item { EmptyMonth(state.latestMonth != null, onLatest) }
            }

            else -> {
                items(album.cells.chunked(COLUMNS), key = { row -> row.first().localDate.toString() }) { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        repeat(COLUMNS) { column ->
                            val cell = row.getOrNull(column)
                            Box(Modifier.weight(1f)) {
                                // 빈 자리는 그리지 않는다(DEC-011-16).
                                if (cell != null) AlbumCell(cell) { onDay(cell) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 달 이동과 그 달 통계(달린 날·총 거리·사진 카드)를 한 카드에 모은다. 스크롤해도 위에 붙어 있다. */
@Composable
private fun MonthCard(
    state: AlbumState,
    album: AlbumMonth?,
    onMonth: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onPick: () -> Unit = {},
) {
    val spacing = LearnRunTheme.spacing
    val month = state.selection.month
    LearnRunCard(
        modifier.fillMaxWidth().testTag("album_month"),
        contentPadding = PaddingValues(spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        // 달 이동은 뒤로 키(흰 원형 키)와 헷갈리지 않게 면 없는 옅은 넘김 키를 달 이름 바로 양옆에 붙인다(S15P31E104-651).
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LearnRunStepButton(
                DesignR.drawable.ic_lucide_chevron_left,
                stringResource(R.string.album_previous_month),
                { onMonth(-1) },
                Modifier.testTag("album_previous_month"),
                enabled = state.canGoPrevious,
            )
            // 달 이름을 누르면 월 선택 캘린더가 열린다(T263). 아래 화살표로 눌러서 고를 수 있음을 보인다.
            val pickLabel = stringResource(R.string.album_pick_month)
            Row(
                Modifier
                    .clip(LearnRunTheme.shapes.pill)
                    .clickable(onClickLabel = pickLabel, role = Role.Button, onClick = onPick)
                    .padding(horizontal = spacing.sm, vertical = spacing.sm)
                    .testTag("album_month_title"),
                horizontalArrangement = Arrangement.spacedBy(spacing.xxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.album_month, month.year, month.monthValue),
                    // 화면 제목·달 고르기 모달과 같은 둥근 글꼴
                    style = LearnRunTheme.typography.headlineSmall,
                    color = LearnRunTheme.colors.textPrimary,
                )
                Icon(
                    painterResource(DesignR.drawable.ic_lucide_chevron_down),
                    contentDescription = null,
                    tint = LearnRunTheme.colors.textSecondary,
                    modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
                )
            }
            LearnRunStepButton(
                DesignR.drawable.ic_lucide_chevron_right,
                stringResource(R.string.album_next_month),
                { onMonth(1) },
                Modifier.testTag("album_next_month"),
                enabled = state.canGoNext,
            )
        }
        if (album != null && album.cells.isNotEmpty()) {
            val stats =
                listOf(
                    stringResource(R.string.album_stat_days_value, album.runDays) to stringResource(R.string.album_stat_days),
                    stringResource(
                        R.string.album_stat_distance_value,
                        String.format(
                            Locale.KOREA,
                            "%.1f",
                            album.totalDistanceMeters / METERS_PER_KM,
                        ),
                    ) to
                        stringResource(R.string.album_stat_distance),
                    stringResource(R.string.album_stat_photos_value, album.photoCards) to stringResource(R.string.album_photo),
                )
            // 세 칸은 같은 폭으로 나누고, 칸마다 숫자와 설명을 가운데 맞춘다(S15P31E104-672).
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                stats.forEach { (value, label) ->
                    LearnRunInsetTile(
                        Modifier.weight(1f).testTag("album_stat"),
                        contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.sm),
                    ) {
                        RecordStat(
                            value,
                            label,
                            Modifier.fillMaxWidth(),
                            valueStyle = LearnRunTheme.typography.numberMedium,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 앨범 칸. 사진 카드 날은 사진만 담은 이미지, 나머지(또는 그 파일이 없는 사진 카드)는 그날 스테이지 섬을 고정 자리·크기로 그리고
 * 왼쪽 위에 날짜만 둔다. 오늘 칸은 주요색 테두리와 날짜 표시, 여러 번 달린 날은 칸 뒤에 카드를 한 장 겹쳐 그린다.
 */
@Composable
private fun AlbumCell(
    cell: AlbumDayCell,
    onClick: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.iconTile
    val label =
        stringResource(
            R.string.album_cell_label,
            cell.localDate.monthValue,
            cell.localDate.dayOfMonth,
            cell.localDate.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.KOREAN),
        ) +
            (if (cell.cardKind == AlbumCardKind.PHOTO) stringResource(R.string.album_cell_photo) else "") +
            (if (cell.runIds.size > 1) stringResource(R.string.album_cell_runs, cell.runIds.size) else "") +
            (if (cell.isToday) stringResource(R.string.album_cell_today) else "")
    // 칸 하나를 한 번에 읽는다. 안쪽 날짜 알약은 라벨에 이미 있어 다시 읽지 않는다.
    // 눌림 물결은 칸 네모가 아니라 앞 카드 모양 안에만 그린다(S15P31E104-670).
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxWidth()
            .testTag("album_day_${cell.localDate}")
            .clickable(interaction, indication = null, onClick = onClick)
            .clearAndSetSemantics { contentDescription = label },
    ) {
        if (cell.runIds.size > 1) {
            // 하루 여러 번: 뒤에 한 장 더 겹친 카드.
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(CELL_RATIO)
                    .offset(x = spacing.xxs, y = -spacing.xxs)
                    .keycap(shape, colors.cardLip, LearnRunTheme.elevation.option)
                    .clip(shape)
                    .background(colors.surface)
                    .testTag("album_stack_${cell.localDate}"),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(CELL_RATIO)
                .keycap(shape, colors.cardLip, LearnRunTheme.elevation.option)
                .then(if (cell.isToday) Modifier.border(LearnRunTheme.sizes.selectionBorder, colors.primary.mid, shape) else Modifier)
                .clip(shape)
                .indication(interaction, LocalIndication.current),
        ) {
            AlbumThumbnail(cell, Modifier.fillMaxSize())
            LearnRunStatusPill(
                stringResource(R.string.album_cell_date, cell.localDate.monthValue, cell.localDate.dayOfMonth),
                Modifier.align(Alignment.TopStart).padding(spacing.xs),
                tone = if (cell.isToday) LearnRunStatusPillTone.PRIMARY else LearnRunStatusPillTone.WHITE,
                small = true,
            )
        }
    }
}

// 읽은 칸 썸네일. 경로가 카드 id라 같은 경로는 같은 사진이다. 스크롤로 칸이 다시 들어와도 섬부터 깜빡이지 않게 둔다.
private val thumbnails =
    object : LruCache<String, ImageBitmap>(THUMB_CACHE_BYTES) {
        override fun sizeOf(
            key: String,
            value: ImageBitmap,
        ): Int = value.width * value.height * BYTES_PER_PIXEL
    }

/**
 * 앨범 칸 그림. 그날 스테이지 하늘 위에 사진 카드의 사진만 담은 이미지를, 없으면 스테이지 섬을 고정 자리·크기로 그린다.
 * 러닝 앨범 칸과 기록 탭 앨범 카드가 같이 쓴다.
 */
@Composable
internal fun AlbumThumbnail(
    cell: AlbumDayCell,
    modifier: Modifier = Modifier,
) {
    val photo = rememberCellPhoto(cell.photoPath)
    Box(modifier.background(LearnRunTheme.zones.forStage(cell.stageNumber).skyBrush())) {
        if (photo != null) {
            Image(
                bitmap = photo,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().testTag("album_photo_${cell.localDate}"),
            )
        } else {
            Island(
                stage = cell.stageNumber,
                detail = IslandDetail.FULL,
                modifier =
                    Modifier
                        .fillMaxWidth(ISLAND_WIDTH_FRACTION)
                        .aspectRatio(ISLAND_RATIO)
                        .align(BiasAlignment(0f, ISLAND_BIAS_Y))
                        .testTag("album_island_${cell.localDate}"),
            )
        }
    }
}

/** 칸 사진. 파일이 없거나 읽지 못하면 null이라 섬을 그린다. 원본보다 줄여 읽는다. */
@Composable
private fun rememberCellPhoto(path: String?): ImageBitmap? {
    val context = LocalContext.current
    val photo by produceState(path?.let { thumbnails.get(it) }, path) {
        // 상태는 path가 바뀌어도 이어지므로, 먼저 지금 path의 캐시(없으면 null = 섬)로 덮어써 이전 칸 사진이 남지 않게 한다.
        value = path?.let { thumbnails.get(it) }
        if (path == null || value != null) return@produceState
        value =
            withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(context.filesDir, path)
                    if (file.isFile) {
                        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = THUMB_SAMPLE })?.asImageBitmap()
                    } else {
                        null
                    }
                }.getOrNull()
            }?.also { thumbnails.put(path, it) }
    }
    return photo
}

/**
 * 달 고르기(T263). 화면 가운데 모달에 연도 휠과 월 휠을 나란히 둔다. 고를 수 있는 범위는 [AlbumState.minMonth](2026년 1월)~
 * [AlbumState.maxMonth](이번 달)이고, 월 휠은 고른 연도 안의 범위만 보인다. 굴리면 한 칸씩 멈추고 가운데 줄(위아래 선 사이)이
 * 크고 진하게 보인다. 지금 보고 있는 달은 보라 점을 붙인다. "확인"을 누르면 고른 달로 간다.
 */
@Composable
private fun MonthPickerDialog(
    state: AlbumState,
    onSelect: (YearMonth) -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    val row = LearnRunTheme.sizes.touchTarget
    val years = (state.minMonth.year..state.maxMonth.year).toList()
    var year by remember { mutableStateOf(state.selection.month.year) }
    var month by remember { mutableStateOf(state.selection.month.monthValue) }
    val first = if (year == state.minMonth.year) state.minMonth.monthValue else 1
    val last = if (year == state.maxMonth.year) state.maxMonth.monthValue else MONTHS_IN_YEAR
    val months = (first..last).toList()
    // 연도를 바꿔 그 해 범위 밖이 된 달은 범위 끝으로 붙인다.
    val pickedMonth = month.coerceIn(first, last)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth(DIALOG_WIDTH)
                .clip(LearnRunTheme.shapes.card)
                .background(colors.surface)
                .padding(spacing.xl)
                .testTag("album_month_picker"),
            verticalArrangement = Arrangement.spacedBy(spacing.lg),
        ) {
            Text(stringResource(R.string.album_pick_title), style = LearnRunTheme.typography.headlineSmall, color = colors.textPrimary)
            Box(Modifier.fillMaxWidth().height(row * WHEEL_ROWS)) {
                // 가운데 줄 표시: 두 휠을 가로지르는 위아래 얇은 선
                Column(Modifier.align(Alignment.Center).fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth().height(LearnRunTheme.sizes.selectionBorder).background(colors.line))
                    Box(Modifier.fillMaxWidth().height(row - LearnRunTheme.sizes.selectionBorder * 2))
                    Box(Modifier.fillMaxWidth().height(LearnRunTheme.sizes.selectionBorder).background(colors.line))
                }
                Row(Modifier.fillMaxSize()) {
                    PickerWheel(
                        items = years,
                        selected = year,
                        onCenter = { year = it },
                        label = { stringResource(R.string.album_year, it) },
                        tag = { "album_pick_year_$it" },
                        modifier = Modifier.weight(1f).testTag("album_year_wheel"),
                    )
                    // 연도가 바뀌면 월 목록이 바뀌므로 휠을 새로 만든다.
                    key(year) {
                        PickerWheel(
                            items = months,
                            selected = pickedMonth,
                            onCenter = { month = it },
                            label = { stringResource(R.string.album_month_short, it) },
                            tag = { "album_pick_${YearMonth.of(year, it)}" },
                            marked = { YearMonth.of(year, it) == state.selection.month },
                            modifier = Modifier.weight(1f).testTag("album_month_wheel"),
                        )
                    }
                }
            }
            // 취소·확인은 같은 폭으로 모달 가로를 나눠 쓴다.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                LearnRunKeycapButton(
                    stringResource(R.string.album_pick_cancel),
                    onDismiss,
                    Modifier.weight(1f),
                    style = LearnRunKeycapStyle.SECONDARY,
                    compact = true,
                )
                LearnRunKeycapButton(
                    stringResource(R.string.album_pick_confirm),
                    { onSelect(YearMonth.of(year, pickedMonth)) },
                    Modifier.weight(1f).testTag("album_pick_confirm"),
                    compact = true,
                )
            }
        }
    }
}

/**
 * 세로 휠 하나. [items]를 한 줄씩 놓고 굴리면 한 칸씩 멈춘다. 가운데 줄 값이 바뀔 때마다 [onCenter]로 알린다.
 * 줄을 누르면 그 줄이 가운데로 온다. [marked]인 값은 글자 옆에 보라 점을 붙인다.
 */
@Composable
private fun PickerWheel(
    items: List<Int>,
    selected: Int,
    onCenter: (Int) -> Unit,
    label: @Composable (Int) -> String,
    tag: (Int) -> String,
    modifier: Modifier = Modifier,
    marked: (Int) -> Boolean = { false },
) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    val row = LearnRunTheme.sizes.touchTarget
    val list = rememberLazyListState(initialFirstVisibleItemIndex = items.indexOf(selected).coerceAtLeast(0))
    val scope = rememberCoroutineScope()
    val rowPx = with(LocalDensity.current) { row.toPx() }
    // 가운데 줄: 첫 줄이 반 넘게 올라갔으면 다음 줄이 가운데다.
    val center by remember(items) {
        derivedStateOf {
            (list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > rowPx / 2) 1 else 0).coerceIn(0, items.lastIndex)
        }
    }
    LaunchedEffect(items) { snapshotFlow { center }.collect { onCenter(items[it]) } }
    LazyColumn(
        state = list,
        flingBehavior = rememberSnapFlingBehavior(list),
        contentPadding = PaddingValues(vertical = row * (WHEEL_ROWS / 2)),
        modifier = modifier.fillMaxHeight(),
    ) {
        itemsIndexed(items, key = { _, v -> v }) { index, value ->
            val picked = index == center
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(row)
                    // 휠 줄은 공용 휠(LearnRunWheelPicker)처럼 눌림 물결 없이 가운데로 굴린다(S15P31E104-670).
                    .clickable(interactionSource = null, indication = null) { scope.launch { list.animateScrollToItem(index) } }
                    .testTag(tag(value)),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    label(value),
                    style = if (picked) LearnRunTheme.typography.headlineSmall else LearnRunTheme.typography.title,
                    color = if (picked) colors.textPrimary else colors.textSecondary,
                )
                if (marked(value)) {
                    Box(
                        Modifier
                            .size(
                                spacing.xs,
                            ).clip(LearnRunTheme.shapes.circle)
                            .background(colors.primary.mid)
                            .testTag("album_pick_mark"),
                    )
                }
            }
        }
    }
}

// 휠에 한 번에 보이는 줄 수(가운데 줄 위아래로 한 줄씩).
private const val WHEEL_ROWS = 3
private const val MONTHS_IN_YEAR = 12

// 달 고르기 모달 폭(화면 대비).
private const val DIALOG_WIDTH = 0.8f

/**
 * 기록 없는 달. 카드 하나에 섬 그림, 안내 문구, "최근 달린 달로 가기" 키를 가운데 정렬로 둔다.
 * 기록이 있는 달이 하나도 없으면 키는 빼고 그림과 문구만 둔다.
 */
@Composable
private fun EmptyMonth(
    hasLatest: Boolean,
    onLatest: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        Modifier.fillMaxWidth().testTag("album_empty"),
        contentPadding = PaddingValues(horizontal = spacing.cardPadding, vertical = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        MiniIslandTile(
            AUTO_ISLAND_ZONE,
            Modifier
                .align(Alignment.CenterHorizontally)
                .fillMaxWidth(EMPTY_ART_WIDTH)
                .aspectRatio(EMPTY_ART_RATIO)
                .clip(LearnRunTheme.shapes.iconTile),
        )
        Text(
            stringResource(R.string.album_empty),
            style = LearnRunTheme.typography.body,
            color = LearnRunTheme.colors.textStrong,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (hasLatest) {
            LearnRunKeycapButton(
                stringResource(R.string.album_latest_month),
                onLatest,
                Modifier.align(Alignment.CenterHorizontally),
                style = LearnRunKeycapStyle.SECONDARY,
                compact = true,
            )
        }
    }
}

// 빈 달 그림: 도시 섬, 카드 폭의 절반쯤, 가로로 조금 긴 타일.
private const val AUTO_ISLAND_ZONE = 0
private const val EMPTY_ART_WIDTH = 0.5f
private const val EMPTY_ART_RATIO = 16f / 11f

@Composable
internal fun AlbumMessage(message: String) {
    LearnRunCard(Modifier.fillMaxWidth()) {
        Text(message, style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textSecondary)
    }
}

private val PREVIEW_MONTH: YearMonth = YearMonth.of(2026, 11)

private fun previewCells(): List<AlbumDayCell> =
    (16 downTo 9).map { day ->
        AlbumDayCell(
            month = PREVIEW_MONTH,
            localDate = PREVIEW_MONTH.atDay(day),
            runIds = List(if (day == 12) 2 else 1) { Id(UUID.nameUUIDFromBytes(byteArrayOf(day.toByte(), it.toByte()))) },
            cardKind = AlbumCardKind.AUTO,
            isToday = day == 16,
            stageNumber = day % 5 + 1,
            distanceMeters = 3_200.0,
        )
    }

@Preview(name = "이번 달 · 다음 달 막힘", heightDp = 720)
@Composable
private fun AlbumScreenCurrentMonthPreview() {
    LearnRunTheme {
        AlbumScreen(
            AlbumState(AlbumSelection(PREVIEW_MONTH), AlbumMonth(PREVIEW_MONTH, previewCells(), photoCards = 0), canGoNext = false),
            onBack = {},
            onMonth = {},
            onDay = {},
            onLatest = {},
        )
    }
}

@Preview(name = "첫 달 · 이전 달 막힘 · 기록 없음", heightDp = 720)
@Composable
private fun AlbumScreenFirstMonthPreview() {
    LearnRunTheme {
        AlbumScreen(
            AlbumState(
                AlbumSelection(ALBUM_MIN_MONTH),
                AlbumMonth(ALBUM_MIN_MONTH, emptyList()),
                canGoPrevious = false,
                latestMonth = PREVIEW_MONTH,
                maxMonth = PREVIEW_MONTH,
            ),
            onBack = {},
            onMonth = {},
            onDay = {},
            onLatest = {},
        )
    }
}
