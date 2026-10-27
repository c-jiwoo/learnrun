package com.learnrun.feature.records.album

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunModalSheet
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.feature.records.R
import com.learnrun.feature.records.distanceText
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.kindText

@Composable
fun AlbumDaySheet(
    state: AlbumDayState,
    onDismiss: () -> Unit,
    onDetail: (Id) -> Unit,
    onOriginal: (RecordCard) -> Unit,
) {
    LearnRunModalSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
            Text(state.date.toString(), style = LearnRunTheme.typography.title)
            when {
                state.failed -> {
                    AlbumMessage(stringResource(R.string.album_error))
                }

                state.runs == null -> {
                    AlbumMessage(stringResource(R.string.album_loading))
                }

                else -> {
                    state.runs.forEachIndexed { index, run ->
                        LearnRunCard {
                            Text(stringResource(R.string.album_run_number, index + 1), style = LearnRunTheme.typography.title)
                            run.detail?.let {
                                Text(
                                    "${kindText(it.kind)} · ${distanceText(it.distanceMeters)} · ${durationText(it.movingMs)}",
                                    style = LearnRunTheme.typography.body,
                                )
                            }
                            LearnRunTextButton(stringResource(R.string.album_detail), { onDetail(run.id) })
                            if (run.cards.isEmpty()) {
                                Text(
                                    stringResource(R.string.album_no_card),
                                    style = LearnRunTheme.typography.bodySmall,
                                )
                            }
                            run.cards.forEach { card ->
                                LearnRunTextButton(
                                    stringResource(
                                        if (card.kind ==
                                            CardKind.PHOTO
                                        ) {
                                            R.string.album_original_photo
                                        } else {
                                            R.string.album_original_auto
                                        },
                                    ),
                                    { onOriginal(card) },
                                )
                            }
                        }
                    }
                }
            }
            LearnRunTextButton(stringResource(R.string.album_close), onDismiss)
        }
    }
}
