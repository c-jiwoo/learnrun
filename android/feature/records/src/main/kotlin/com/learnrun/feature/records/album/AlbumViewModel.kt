package com.learnrun.feature.records.album

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumPage
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.core.domain.report.card.RecordCardRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import java.time.LocalDate
import java.time.YearMonth

data class AlbumSelection(
    val month: YearMonth,
    val page: Int = 0,
)

data class AlbumState(
    val selection: AlbumSelection,
    val album: AlbumPage? = null,
    val failed: Boolean = false,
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
    private val selection = MutableStateFlow(AlbumSelection(initialMonth))
    private val selectedDate = MutableStateFlow<LocalDate?>(null)
    val state =
        selection
            .flatMapLatest { selected ->
                records
                    .observeAlbumPage(selected.month, selected.page)
                    .transform { album ->
                        val lastPage = (album.totalPages - 1).coerceAtLeast(0)
                        if (selected.page > lastPage && album.totalDays > 0) {
                            selection.value = selected.copy(page = lastPage)
                        } else {
                            emit(AlbumState(selected, album))
                        }
                    }.onStart { emit(AlbumState(selected)) }
                    .catch { emit(AlbumState(selected, failed = true)) }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AlbumState(selection.value))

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

    fun moveMonth(delta: Long) {
        selectedDate.value = null
        selection.value = AlbumSelection(selection.value.month.plusMonths(delta))
    }

    fun movePage(delta: Int) {
        val current = state.value
        val target = current.selection.page + delta
        if (current.selection == selection.value && target >= 0 && target < (current.album?.totalPages ?: 0)) {
            selectedDate.value = null
            selection.value = current.selection.copy(page = target)
        }
    }

    fun openDay(cell: AlbumDayCell) {
        selectedDate.value = cell.localDate
    }

    fun closeDay() {
        selectedDate.value = null
    }
}
