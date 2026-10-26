package com.learnrun.feature.records.album

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.feature.records.R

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

@Composable
fun AlbumScreen(
    state: AlbumState,
    onBack: () -> Unit,
    onMonth: (Long) -> Unit,
    onPage: (Int) -> Unit,
    onDay: (AlbumDayCell) -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(LearnRunTheme.colors.screen)
            .verticalScroll(rememberScrollState())
            .padding(LearnRunTheme.spacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
    ) {
        LearnRunTextButton(stringResource(R.string.album_back), onBack)
        Text(stringResource(R.string.album_title), style = LearnRunTheme.typography.headline, color = LearnRunTheme.colors.textPrimary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            LearnRunTextButton(stringResource(R.string.album_previous_month), { onMonth(-1) })
            Text(state.selection.month.toString(), style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
            LearnRunTextButton(stringResource(R.string.album_next_month), { onMonth(1) })
        }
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
                repeat(4) { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
                        repeat(4) { column ->
                            val index = row * 4 + column
                            val cell = album.cells.getOrNull(index)
                            Box(Modifier.weight(1f).aspectRatio(1f).testTag("album_slot_$index")) {
                                if (cell != null) AlbumCell(cell) { onDay(cell) }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    LearnRunTextButton(stringResource(R.string.album_previous_page), { onPage(-1) }, enabled = album.page > 0)
                    Text(
                        "${album.page + 1}/${album.totalPages}",
                        style = LearnRunTheme.typography.body,
                        color = LearnRunTheme.colors.textPrimary,
                    )
                    LearnRunTextButton(stringResource(R.string.album_next_page), { onPage(1) }, enabled = album.page + 1 < album.totalPages)
                }
            }
        }
    }
}

@Composable
private fun AlbumCell(
    cell: AlbumDayCell,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(LearnRunTheme.colors.surface, LearnRunTheme.shapes.badge)
            .clickable(onClick = onClick)
            .padding(LearnRunTheme.spacing.xxs)
            .testTag("album_day_${cell.localDate}"),
    ) {
        Text(cell.localDate.dayOfMonth.toString(), style = LearnRunTheme.typography.numberSmall, color = LearnRunTheme.colors.textPrimary)
        Text(
            stringResource(
                when (cell.cardKind) {
                    AlbumCardKind.PHOTO -> R.string.album_photo
                    AlbumCardKind.AUTO -> R.string.album_auto
                    AlbumCardKind.NONE -> R.string.album_no_card
                },
            ),
            style = LearnRunTheme.typography.micro,
            color = LearnRunTheme.colors.textSecondary,
        )
        if (cell.isToday) {
            Text(
                stringResource(R.string.album_today),
                style = LearnRunTheme.typography.micro,
                color = LearnRunTheme.colors.primaryText,
            )
        }
        if (cell.runIds.size >
            1
        ) {
            Text(
                stringResource(R.string.album_run_count, cell.runIds.size),
                style = LearnRunTheme.typography.micro,
                color = LearnRunTheme.colors.textPrimary,
            )
        }
    }
}

@Composable
internal fun AlbumMessage(message: String) {
    LearnRunCard { Text(message, style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textSecondary) }
}
