package com.learnrun.feature.records.album

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.component.diorama.MiniIslandTile
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumPage
import com.learnrun.feature.records.R
import com.learnrun.feature.records.RecordStat
import com.learnrun.feature.records.recordsSky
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
    AlbumScreen(state, onBack, viewModel::moveMonth, viewModel::movePage, viewModel::openDay)
    if (day.date != null && original == null) {
        AlbumDaySheet(day, viewModel::closeDay, onOpenDetail) { originalId = it.id }
    }
    original?.let { OriginalCardViewer(it) { originalId = null } }
}

// 카드 종류별 섬 타일 지형. 사진 카드는 강변, 자동 카드·카드 없음은 도시 섬으로 그려 한눈에 구분한다.
private const val PHOTO_ZONE = 1
private const val AUTO_ZONE = 0

// 4×4 격자. 한 페이지에 16일.
private const val COLUMNS = 4
private const val ROWS = 4

// 섬 타일 칸의 가로:세로 비율.
private const val TILE_RATIO = 1.1f

/**
 * 러닝 앨범. 위에 뒤로 키와 제목, 달 이동 막대, 카드 종류 범례를 두고 4×4 날짜 칸을 최신순으로 채운다.
 * 칸은 섬 타일과 날짜·요일·카드 종류이고, 하루 여러 번 달린 날은 "N회" 표시, 오늘은 "오늘" 표시를 붙인다.
 */
@Composable
fun AlbumScreen(
    state: AlbumState,
    onBack: () -> Unit,
    onMonth: (Long) -> Unit,
    onPage: (Int) -> Unit,
    onDay: (AlbumDayCell) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    Column(
        modifier
            .fillMaxSize()
            .recordsSky(LearnRunTheme.zones.all[PHOTO_ZONE])
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = spacing.screenHorizontal)
            .padding(top = spacing.xxl * 2, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.section),
    ) {
        LearnRunTopBar(
            title = stringResource(R.string.album_title),
            onBack = onBack,
            backContentDescription = stringResource(R.string.album_back),
            horizontalPadding = spacing.xxs,
        )
        MonthBar(state, onMonth)
        when {
            state.failed -> {
                AlbumMessage(stringResource(R.string.album_error))
            }

            state.album == null -> {
                AlbumMessage(stringResource(R.string.album_loading))
            }

            state.album.totalDays == 0 -> {
                AlbumMessage(stringResource(R.string.album_empty))
            }

            else -> {
                val album = state.album
                AlbumStats(album)
                Legend()
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    repeat(ROWS) { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                            repeat(COLUMNS) { column ->
                                val index = row * COLUMNS + column
                                val cell = album.cells.getOrNull(index)
                                Box(Modifier.weight(1f).testTag("album_slot_$index")) {
                                    if (cell != null) AlbumCell(cell) { onDay(cell) }
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    LearnRunTextButton(stringResource(R.string.album_previous_page), { onPage(-1) }, enabled = album.page > 0)
                    LearnRunStatusPill("${album.page + 1}/${album.totalPages}", tone = LearnRunStatusPillTone.WHITE)
                    LearnRunTextButton(stringResource(R.string.album_next_page), { onPage(1) }, enabled = album.page + 1 < album.totalPages)
                }
            }
        }
    }
}

@Composable
private fun MonthBar(
    state: AlbumState,
    onMonth: (Long) -> Unit,
) {
    val month = state.selection.month
    LearnRunCard(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(LearnRunTheme.spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LearnRunRoundIconButton(
                DesignR.drawable.ic_lucide_chevron_left,
                stringResource(R.string.album_previous_month),
                { onMonth(-1) },
            )
            Text(
                "${month.year}년 ${month.monthValue}월",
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
    }
}

/** 이번 달 달린 날 수와, 이 쪽 칸 중 사진 카드·하루 여러 번 달린 날 수. */
@Composable
private fun AlbumStats(album: AlbumPage) {
    val spacing = LearnRunTheme.spacing
    val stats =
        listOf(
            "${album.totalDays}일" to "이번 달 달린 날",
            "${album.cells.count { it.cardKind == AlbumCardKind.PHOTO }}장" to stringResource(R.string.album_photo),
            "${album.cells.count { it.runIds.size > 1 }}일" to "하루 여러 번",
        )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
        stats.forEach { (value, label) ->
            LearnRunCard(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.sm)) {
                RecordStat(value, label, valueStyle = LearnRunTheme.typography.numberMedium)
            }
        }
    }
}

@Composable
private fun Legend() {
    val spacing = LearnRunTheme.spacing
    Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
        LegendItem(PHOTO_ZONE, stringResource(R.string.album_photo))
        LegendItem(AUTO_ZONE, stringResource(R.string.album_auto))
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.xxs), verticalAlignment = Alignment.CenterVertically) {
            LearnRunStatusPill(stringResource(R.string.album_run_count, 2), tone = LearnRunStatusPillTone.DARK, small = true)
            Text("하루 여러 번", style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
        }
    }
}

@Composable
private fun LegendItem(
    zone: Int,
    label: String,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs), verticalAlignment = Alignment.CenterVertically) {
        MiniIslandTile(zone, Modifier.size(LearnRunTheme.sizes.swatch).clip(LearnRunTheme.shapes.swatch))
        Text(label, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
    }
}

@Composable
private fun AlbumCell(
    cell: AlbumDayCell,
    onClick: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        Modifier.fillMaxWidth().clickable(onClick = onClick).testTag("album_day_${cell.localDate}"),
        contentPadding = PaddingValues(),
    ) {
        Box {
            MiniIslandTile(
                if (cell.cardKind == AlbumCardKind.PHOTO) PHOTO_ZONE else AUTO_ZONE,
                Modifier.fillMaxWidth().aspectRatio(TILE_RATIO),
                fullSky = cell.cardKind == AlbumCardKind.PHOTO,
            )
            if (cell.runIds.size > 1) {
                LearnRunStatusPill(
                    stringResource(R.string.album_run_count, cell.runIds.size),
                    Modifier.align(Alignment.TopEnd).padding(spacing.xs),
                    tone = LearnRunStatusPillTone.DARK,
                    small = true,
                )
            }
        }
        Column(Modifier.padding(horizontal = spacing.sm, vertical = spacing.xxs)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                Text(
                    cell.localDate.dayOfMonth.toString(),
                    style = LearnRunTheme.typography.numberMedium,
                    color = if (cell.isToday) colors.primaryText else colors.textPrimary,
                )
                Text(
                    if (cell.isToday) {
                        stringResource(R.string.album_today)
                    } else {
                        cell.localDate.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.KOREAN)
                    },
                    style = LearnRunTheme.typography.labelSmall,
                    color = if (cell.isToday) colors.primaryText else colors.textStrong,
                )
            }
            Text(
                stringResource(
                    when (cell.cardKind) {
                        AlbumCardKind.PHOTO -> R.string.album_photo
                        AlbumCardKind.AUTO -> R.string.album_auto
                        AlbumCardKind.NONE -> R.string.album_no_card
                    },
                ),
                style = LearnRunTheme.typography.caption,
                color = colors.textSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun AlbumMessage(message: String) {
    LearnRunCard(Modifier.fillMaxWidth()) {
        Text(message, style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textSecondary)
    }
}
