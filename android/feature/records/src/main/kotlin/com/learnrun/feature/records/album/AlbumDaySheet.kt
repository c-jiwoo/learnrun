package com.learnrun.feature.records.album

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunInsetTile
import com.learnrun.core.designsystem.component.LearnRunModalSheet
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.diorama.Island
import com.learnrun.core.designsystem.component.diorama.IslandDetail
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.feature.records.R
import com.learnrun.feature.records.RecordStat
import com.learnrun.feature.records.detail.titleStageNumber
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.journeyStageText
import com.learnrun.feature.records.kindText
import com.learnrun.feature.records.verdictTextRes
import com.learnrun.feature.records.verdictTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToLong
import com.learnrun.core.designsystem.R as DesignR

// 하루 시트 가운데 카드 폭 비율(시트 폭 대비). 여러 번 달린 날은 양옆에 이웃 카드가 조금 보인다.
private const val CARD_WIDTH_FRACTION = 0.68f
private const val SIDE_CARD_ALPHA = 0.45f
private const val CARD_RATIO = 4f / 5f
private const val ISLAND_WIDTH_FRACTION = 0.9f
private const val ISLAND_RATIO = 1.34f
private const val ISLAND_BIAS_Y = 0.25f
private const val METERS_PER_KM = 1000.0

/** 사진 카드가 있으면 사진 카드, 없으면 자동 카드. 카드가 없으면 null이다. */
internal fun AlbumRun.card(): RecordCard? = cards.firstOrNull { it.kind == CardKind.PHOTO } ?: cards.firstOrNull()

/**
 * 러닝 줄 제목. 실력 측정은 "실력 측정", 그 밖에는 "늘리기 여정 스테이지 5 · 기록 유지"처럼 최근 러닝 목록과 같은 스테이지 표기를 쓴다.
 * 번호는 기록 상세 제목과 같다(기록 도전은 도전 대상, S15P31E104-595). 여정이 없는 예전 run은 "스테이지 N"만 쓴다.
 */
@Composable
internal fun runTitle(detail: RecordDetail?): String {
    if (detail == null) return ""
    val stage = titleStageNumber(detail)
    if (detail.kind == RunKind.ASSESSMENT || stage == null) return kindText(detail.kind)
    return "${journeyStageText(detail.startConditions.journeyKind, stage)} · ${kindText(detail.kind)}"
}

/** "11월 9일 일요일" */
@Composable
internal fun dayTitle(date: LocalDate): String =
    stringResource(R.string.album_day_title, date.monthValue, date.dayOfMonth, date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.KOREAN))

/**
 * 하루 시트(A안, DEC-011-16). 제목에 날짜와 횟수·합계 거리, 가운데에 러닝마다 저장된 카드를 한 장씩 두고 좌우로 넘긴다.
 * 카드를 누르면 [onOriginal]로 크게 보기를 연다. 카드 아래에는 지금 카드의 러닝 줄과 기록 상세 이동이 있다.
 */
@Composable
fun AlbumDaySheet(
    state: AlbumDayState,
    onDismiss: () -> Unit,
    onDetail: (Id) -> Unit,
    onOriginal: (RecordCard) -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    // 끌어내리거나 뒤로 가기를 누르면 반쯤 펼친 상태에서 멈추지 않고 바로 닫는다.
    LearnRunModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        val runs = state.runs
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                state.date?.let { Text(dayTitle(it), style = LearnRunTheme.typography.headline, color = LearnRunTheme.colors.textPrimary) }
                if (!runs.isNullOrEmpty()) {
                    val total = runs.sumOf { it.detail?.distanceMeters ?: 0.0 } / METERS_PER_KM
                    val km = String.format(Locale.KOREA, "%.2f", total)
                    Text(
                        if (runs.size >
                            1
                        ) {
                            stringResource(R.string.album_day_sub_multi, runs.size, km)
                        } else {
                            stringResource(R.string.album_day_sub, km)
                        },
                        style = LearnRunTheme.typography.caption,
                        color = LearnRunTheme.colors.textSecondary,
                    )
                }
            }
            LearnRunRoundIconButton(DesignR.drawable.ic_lucide_x, stringResource(R.string.album_close), onDismiss)
        }
        when {
            state.failed -> AlbumMessage(stringResource(R.string.album_error))

            runs == null -> AlbumMessage(stringResource(R.string.album_loading))

            // 러닝이 없으면 coerceIn(0, -1)이 터지므로 페이저를 그리지 않는다.
            runs.isNotEmpty() -> DayPager(runs, onDetail, onOriginal)
        }
    }
}

@Composable
private fun DayPager(
    runs: List<AlbumRun>,
    onDetail: (Id) -> Unit,
    onOriginal: (RecordCard) -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    val pager = rememberPagerState { runs.size }
    val scope = rememberCoroutineScope()
    val multi = runs.size > 1
    Column(verticalArrangement = Arrangement.spacedBy(spacing.md), modifier = Modifier.padding(vertical = spacing.sm)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cardWidth = maxWidth * CARD_WIDTH_FRACTION
            val side = (maxWidth - cardWidth) / 2
            HorizontalPager(
                state = pager,
                contentPadding = PaddingValues(horizontal = side),
                pageSpacing = spacing.md,
                modifier = Modifier.fillMaxWidth().testTag("album_day_pager"),
            ) { page ->
                val run = runs[page]
                DayCard(
                    run,
                    Modifier.alpha(if (page == pager.currentPage) 1f else SIDE_CARD_ALPHA),
                    onOpen = run.card()?.let { card -> { onOriginal(card) } },
                    position = page,
                )
            }
            if (multi) {
                if (pager.currentPage > 0) {
                    LearnRunRoundIconButton(
                        DesignR.drawable.ic_lucide_chevron_left,
                        stringResource(R.string.album_day_previous),
                        { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                        Modifier.align(Alignment.CenterStart),
                    )
                }
                if (pager.currentPage < runs.size - 1) {
                    LearnRunRoundIconButton(
                        DesignR.drawable.ic_lucide_chevron_right,
                        stringResource(R.string.album_day_next),
                        { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                        Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }
        if (multi) {
            Text(
                stringResource(R.string.album_day_position, pager.currentPage + 1, runs.size),
                style = LearnRunTheme.typography.caption,
                color = LearnRunTheme.colors.textSecondary,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
        val current = runs[pager.currentPage.coerceIn(0, runs.size - 1)]
        RunRow(current) { onDetail(current.id) }
    }
}

/** 가운데 카드. 저장된 카드 이미지를 그리고, 카드가 없으면 그날 스테이지 섬을 그린다. */
@Composable
private fun DayCard(
    run: AlbumRun,
    modifier: Modifier,
    onOpen: (() -> Unit)?,
    position: Int,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.choice
    val card = run.card()
    // 하늘·섬은 기록 상세 지형과 같은 스테이지다. 기록 도전은 도전 대상 스테이지다(S15P31E104-595).
    val stage = run.detail?.let(::titleStageNumber) ?: 1
    val context = LocalContext.current
    val image by produceState<Bitmap?>(null, card?.id) {
        value = card?.let { withContext(Dispatchers.IO) { readOriginalCard(context.filesDir, it) } }
    }
    val label =
        stringResource(
            when (card?.kind) {
                CardKind.PHOTO -> R.string.album_photo_open
                CardKind.AUTO -> R.string.album_auto_open
                null -> R.string.album_no_card
            },
        )
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(CARD_RATIO)
            .keycap(shape, colors.cardLip, LearnRunTheme.elevation.option)
            .clip(shape)
            .background(LearnRunTheme.zones.forStage(stage).skyBrush())
            .then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
            .semantics { contentDescription = label }
            .testTag("album_day_card_$position"),
    ) {
        val bitmap = image
        if (bitmap != null) {
            Image(bitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Island(
                stage = stage,
                detail = IslandDetail.FULL,
                modifier = Modifier.fillMaxWidth(ISLAND_WIDTH_FRACTION).aspectRatio(ISLAND_RATIO).align(BiasAlignment(0f, ISLAND_BIAS_Y)),
            )
        }
    }
}

/** 지금 카드의 러닝 줄: 위에 제목·판정·상세 이동, 아래에 거리·시간·페이스. 줄 전체가 기록 상세로 간다. */
@Composable
private fun RunRow(
    run: AlbumRun,
    onDetail: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    val detail = run.detail
    LearnRunCard(Modifier.fillMaxWidth().testTag("album_run_row"), onClick = onDetail, contentPadding = PaddingValues(spacing.lg)) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                // 제목·판정은 왼쪽에 붙이고 "상세"는 오른쪽 끝에 둔다.
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Text(
                        runTitle(detail),
                        style = LearnRunTheme.typography.title,
                        color = LearnRunTheme.colors.textPrimary,
                        // "늘리기 여정 스테이지 5 · 기록 유지"처럼 길어지면 잘리지 않게 두 줄까지 쓴다.
                        maxLines = 2,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    detail?.verdict?.let { LearnRunStatusPill(stringResource(verdictTextRes(it)), tone = verdictTone(it), small = true) }
                }
                Text(
                    stringResource(R.string.album_detail_go),
                    style = LearnRunTheme.typography.label,
                    color = LearnRunTheme.colors.primaryText,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                val stats =
                    listOf(
                        (detail?.distanceMeters?.let { String.format(Locale.KOREA, "%.2fkm", it / METERS_PER_KM) } ?: "-") to
                            stringResource(R.string.album_stat_run_distance),
                        durationText(detail?.movingMs) to stringResource(R.string.album_stat_run_time),
                        (detail?.averagePaceSecPerKm?.let { "${durationText(it.roundToLong() * 1_000)}/km" } ?: "-") to
                            stringResource(R.string.album_stat_run_pace),
                    )
                stats.forEach { (value, label) ->
                    LearnRunInsetTile(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = spacing.sm, vertical = spacing.sm)) {
                        RecordStat(value, label, valueStyle = LearnRunTheme.typography.numberMedium)
                    }
                }
            }
        }
    }
}
