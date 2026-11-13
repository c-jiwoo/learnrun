package com.learnrun.feature.records.album

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunInsetTile
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.component.diorama.Island
import com.learnrun.core.designsystem.component.diorama.IslandDetail
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumMonth
import com.learnrun.feature.records.R
import com.learnrun.feature.records.RecordStat
import com.learnrun.feature.records.recordsSky
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.format.TextStyle
import java.util.Locale
import com.learnrun.core.designsystem.R as DesignR

@Composable
fun AlbumRoute(
    viewModel: AlbumViewModel,
    onBack: () -> Unit,
    onOpenDetail: (Id) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val day by viewModel.day.collectAsStateWithLifecycle()
    var originalId by remember(day.date) { mutableStateOf<Id?>(null) }
    val original = day.runs?.flatMap { it.cards }?.firstOrNull { it.id == originalId }
    AlbumScreen(state, onBack, viewModel::moveMonth, viewModel::openDay)
    if (day.date != null && original == null) {
        AlbumDaySheet(day, viewModel::closeDay, onOpenDetail) { originalId = it.id }
    }
    original?.let { OriginalCardViewer(it) { originalId = null } }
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

/**
 * 러닝 앨범(US5, DEC-011-16). 위에 뒤로 키와 제목, 스크롤해도 위에 붙는 달 카드(달 이동·달린 날·총 거리·사진 카드)를 두고,
 * 그 달 날짜를 최신순 4열로 이어 붙인다. 칸에는 사진 카드의 사진만 담은 이미지나 그날 스테이지 섬과 날짜만 그린다.
 * 기록 값은 칸을 눌러 여는 하루 시트([AlbumDaySheet])에서 본다.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumScreen(
    state: AlbumState,
    onBack: () -> Unit,
    onMonth: (Long) -> Unit,
    onDay: (AlbumDayCell) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    val album = state.album
    LazyColumn(
        modifier =
            modifier
                .fillMaxSize()
                .recordsSky(LearnRunTheme.zones.all[SKY_ZONE])
                .testTag("album_list"),
        contentPadding = PaddingValues(start = spacing.screenHorizontal, end = spacing.screenHorizontal, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        item {
            LearnRunTopBar(
                title = stringResource(R.string.album_title),
                onBack = onBack,
                backContentDescription = stringResource(R.string.album_back),
                horizontalPadding = spacing.xxs,
                modifier = Modifier.statusBarsPadding().padding(top = spacing.xxl * 2),
            )
        }
        stickyHeader {
            MonthCard(state, album, onMonth, Modifier.padding(vertical = spacing.xs))
        }
        when {
            state.failed -> {
                item { AlbumMessage(stringResource(R.string.album_error)) }
            }

            album == null -> {
                item { AlbumMessage(stringResource(R.string.album_loading)) }
            }

            album.cells.isEmpty() -> {
                item { AlbumMessage(stringResource(R.string.album_empty)) }
            }

            else -> {
                items(album.cells.chunked(COLUMNS)) { row ->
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
) {
    val spacing = LearnRunTheme.spacing
    val month = state.selection.month
    LearnRunCard(
        modifier.fillMaxWidth().testTag("album_month"),
        contentPadding = PaddingValues(spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LearnRunRoundIconButton(
                DesignR.drawable.ic_lucide_chevron_left,
                stringResource(R.string.album_previous_month),
                { onMonth(-1) },
            )
            Text(
                stringResource(R.string.album_month, month.year, month.monthValue),
                style = LearnRunTheme.typography.title,
                color = LearnRunTheme.colors.textPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            LearnRunRoundIconButton(
                DesignR.drawable.ic_lucide_chevron_right,
                stringResource(R.string.album_next_month),
                { onMonth(1) },
            )
        }
        if (album != null && album.cells.isNotEmpty()) {
            val stats =
                listOf(
                    stringResource(R.string.album_stat_days_value, album.runDays) to stringResource(R.string.album_stat_days),
                    stringResource(R.string.album_stat_distance_value, album.totalDistanceMeters / METERS_PER_KM) to
                        stringResource(R.string.album_stat_distance),
                    stringResource(R.string.album_stat_photos_value, album.photoCards) to stringResource(R.string.album_photo),
                )
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                stats.forEach { (value, label) ->
                    LearnRunInsetTile(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.sm)) {
                        RecordStat(value, label, valueStyle = LearnRunTheme.typography.numberMedium)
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
    val photo = rememberCellPhoto(cell.photoPath)
    val label =
        stringResource(
            R.string.album_cell_label,
            cell.localDate.monthValue,
            cell.localDate.dayOfMonth,
            cell.localDate.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.KOREAN),
        ) +
            (if (cell.runIds.size > 1) stringResource(R.string.album_cell_runs, cell.runIds.size) else "") +
            (if (cell.isToday) stringResource(R.string.album_cell_today) else "")
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .semantics { contentDescription = label }
            .clickable(onClick = onClick)
            .testTag("album_day_${cell.localDate}"),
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
                .background(LearnRunTheme.zones.forStage(cell.stageNumber).skyBrush()),
        ) {
            if (photo != null) {
                Image(
                    bitmap = photo.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().testTag("album_photo_${cell.localDate}"),
                )
            } else {
                Island(
                    stage = cell.stageNumber,
                    detail = IslandDetail.MINI,
                    modifier =
                        Modifier
                            .fillMaxWidth(ISLAND_WIDTH_FRACTION)
                            .aspectRatio(ISLAND_RATIO)
                            .align(BiasAlignment(0f, ISLAND_BIAS_Y))
                            .testTag("album_island_${cell.localDate}"),
                )
            }
            LearnRunStatusPill(
                stringResource(R.string.album_cell_date, cell.localDate.monthValue, cell.localDate.dayOfMonth),
                Modifier.align(Alignment.TopStart).padding(spacing.xs),
                tone = if (cell.isToday) LearnRunStatusPillTone.PRIMARY else LearnRunStatusPillTone.WHITE,
                small = true,
            )
        }
    }
}

/** 칸 사진. 파일이 없거나 읽지 못하면 null이라 섬을 그린다. 원본보다 줄여 읽는다. */
@Composable
private fun rememberCellPhoto(path: String?): Bitmap? {
    val context = LocalContext.current
    val photo by produceState<Bitmap?>(null, path) {
        value =
            path?.let {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val file = File(context.filesDir, it)
                        if (file.isFile) {
                            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = THUMB_SAMPLE })
                        } else {
                            null
                        }
                    }.getOrNull()
                }
            }
    }
    return photo
}

@Composable
internal fun AlbumMessage(message: String) {
    LearnRunCard(Modifier.fillMaxWidth()) {
        Text(message, style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textSecondary)
    }
}
