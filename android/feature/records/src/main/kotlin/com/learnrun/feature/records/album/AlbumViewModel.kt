package com.learnrun.feature.records.album

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumMonth
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.core.domain.report.card.RecordCardRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.YearMonth

data class AlbumSelection(
    val month: YearMonth,
)

/** 앨범에서 고를 수 있는 가장 이른 달(T263). 서비스를 연 2026년 1월보다 앞은 열지 않는다. */
val ALBUM_MIN_MONTH: YearMonth = YearMonth.of(2026, 1)

/**
 * [canGoNext]는 고른 달이 이번 달보다 앞일 때만, [canGoPrevious]는 [ALBUM_MIN_MONTH]보다 뒤일 때만 참이다.
 * [latestMonth]는 기록이 있는 가장 최근 달이고, 기록이 하나도 없으면 null이다. 월 선택 캘린더는 [minMonth]~[maxMonth](이번 달)만 고르게 한다.
 */
data class AlbumState(
    val selection: AlbumSelection,
    val album: AlbumMonth? = null,
    val failed: Boolean = false,
    val canGoNext: Boolean = true,
    val latestMonth: YearMonth? = null,
    val canGoPrevious: Boolean = true,
    val minMonth: YearMonth = ALBUM_MIN_MONTH,
    val maxMonth: YearMonth = selection.month,
    val runMonths: Set<YearMonth> = emptySet(),
)

data class AlbumRun(
    val id: Id,
    val detail: RecordDetail?,
    val cards: List<RecordCard>,
)

data class AlbumDayState(
    val date: LocalDate? = null,
    val runs: List<AlbumRun>? = null,
    val failed: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumViewModel(
    private val records: RecordsReadRepository,
    private val cards: RecordCardRepository,
    clock: Clock,
    private val owner: Id,
    initialMonth: YearMonth = YearMonth.from(clock.now().atZone(clock.zoneId())),
) : ViewModel() {
    private val currentMonth = YearMonth.from(clock.now().atZone(clock.zoneId()))
    private val selection = MutableStateFlow(AlbumSelection(initialMonth))
    private val selectedDate = MutableStateFlow<LocalDate?>(null)

    // 기록 있는 달 목록(최신순). 첫 달이 가장 최근 달이고, 캘린더는 이 달들에 표시를 붙인다. 못 읽으면 빈 목록이다.
    private val runMonths =
        flow { emitAll(records.observeAlbumMonths()) }
            .onStart { emit(emptyList()) }
            .catch { emit(emptyList()) }

    val state =
        combine(
            selection.flatMapLatest { selected ->
                records
                    .observeAlbumMonth(selected.month)
                    .map { album -> AlbumState(selected, album) }
                    .onStart { emit(AlbumState(selected)) }
                    .catch { emit(AlbumState(selected, failed = true)) }
            },
            runMonths,
        ) { current, months ->
            current.ranged().copy(latestMonth = months.firstOrNull(), runMonths = months.toSet())
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            AlbumState(selection.value).ranged(),
        )

    private fun AlbumState.ranged(): AlbumState =
        copy(
            canGoNext = selection.month < currentMonth,
            canGoPrevious = selection.month > ALBUM_MIN_MONTH,
            minMonth = ALBUM_MIN_MONTH,
            maxMonth = currentMonth,
        )

    val day =
        combine(state, selectedDate) { current, date ->
            current.album?.cells?.firstOrNull { it.localDate == date }
        }.flatMapLatest { cell ->
            if (cell == null) {
                flowOf(AlbumDayState())
            } else {
                val runs =
                    cell.runIds.map { id ->
                        combine(records.observeDetail(id), cards.observe(id)) { detail, saved ->
                            AlbumRun(id, detail?.takeIf { it.runId == id }, saved.filter { it.userId == owner && it.runId == id })
                        }
                    }
                combine(runs) { AlbumDayState(cell.localDate, it.toList()) }
                    .onStart { emit(AlbumDayState(cell.localDate)) }
                    .catch { emit(AlbumDayState(cell.localDate, failed = true)) }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AlbumDayState())

    /** 이번 달 뒤로, 2026년 1월 앞으로는 넘어가지 않는다. */
    fun moveMonth(delta: Long) {
        selectMonth(selection.value.month.plusMonths(delta))
    }

    /** 월 선택 캘린더에서 고른 달을 연다. 범위([ALBUM_MIN_MONTH]~이번 달) 밖이면 그대로 둔다. */
    fun selectMonth(month: YearMonth) {
        if (month < ALBUM_MIN_MONTH || month > currentMonth) return
        openMonth(month)
    }

    /** 기록이 있는 가장 최근 달을 연다. 그런 달이 없으면 그대로 둔다. */
    fun openLatest() {
        state.value.latestMonth?.let(::openMonth)
    }

    private fun openMonth(month: YearMonth) {
        selectedDate.value = null
        selection.value = AlbumSelection(month)
    }

    fun openDay(cell: AlbumDayCell) {
        selectedDate.value = cell.localDate
    }

    fun closeDay() {
        selectedDate.value = null
    }
}
