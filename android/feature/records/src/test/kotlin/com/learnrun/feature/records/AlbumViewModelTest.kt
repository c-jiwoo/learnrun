package com.learnrun.feature.records

import androidx.lifecycle.ViewModelStore
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumMonth
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.core.domain.report.card.RecordCardRepository
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.records.album.AlbumViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val month = YearMonth.of(2026, 10)
    private val months = mutableMapOf<YearMonth, MutableStateFlow<AlbumMonth>>()
    private val records =
        object : RecordsReadRepository by UiRecordsRepository(null) {
            override fun observeAlbumMonth(month: YearMonth): Flow<AlbumMonth> =
                months.getOrPut(month) { MutableStateFlow(AlbumMonth(month, emptyList())) }
        }

    @BeforeEach fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterEach fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    @Test fun `current month stays selected when empty and month change cancels old results`() =
        runTest(dispatcher) {
            val model = AlbumViewModel(records, NoAlbumCards, RecordsScenarios.clock(), RecordsScenarios.OWNER)
            store.put("album", model)
            backgroundScope.launch(dispatcher) { model.state.collect() }
            runCurrent()
            assertEquals(month, model.state.value.selection.month)
            assertEquals(
                0,
                model.state.value.album!!
                    .runDays,
            )
            model.moveMonth(-1)
            runCurrent()
            assertEquals(month.minusMonths(1), model.state.value.selection.month)
            // 떠난 달의 늦은 결과는 반영하지 않는다.
            months.getValue(month).value =
                AlbumMonth(month, listOf(AlbumDayCell(month, month.atDay(1), emptyList(), AlbumCardKind.NONE, false)))
            runCurrent()
            assertEquals(
                month.minusMonths(1),
                model.state.value.album!!
                    .month,
            )
        }

    @Test fun `T263 month range is 2026-01 to this month for keys and the month picker`() =
        runTest(dispatcher) {
            val model = AlbumViewModel(records, NoAlbumCards, RecordsScenarios.clock(), RecordsScenarios.OWNER, YearMonth.of(2026, 1))
            store.put("album", model)
            backgroundScope.launch(dispatcher) { model.state.collect() }
            runCurrent()
            assertEquals(YearMonth.of(2026, 1), model.state.value.minMonth)
            assertEquals(month, model.state.value.maxMonth)
            assertEquals(false, model.state.value.canGoPrevious)
            // 2026년 1월 앞으로는 이전 달 키도, 캘린더도 가지 않는다.
            model.moveMonth(-1)
            model.selectMonth(YearMonth.of(2025, 12))
            runCurrent()
            assertEquals(YearMonth.of(2026, 1), model.state.value.selection.month)
            // 이번 달 뒤도 고를 수 없다.
            model.selectMonth(month.plusMonths(1))
            runCurrent()
            assertEquals(YearMonth.of(2026, 1), model.state.value.selection.month)
            // 범위 안 달은 캘린더로 바로 연다.
            model.selectMonth(YearMonth.of(2026, 3))
            runCurrent()
            assertEquals(YearMonth.of(2026, 3), model.state.value.selection.month)
            assertEquals(true, model.state.value.canGoPrevious)
        }

    @Test fun `leaving selected day clears sheet`() =
        runTest(dispatcher) {
            val id = RecordsScenarios.OWNER
            val cell = AlbumDayCell(month, month.atDay(23), listOf(id), AlbumCardKind.NONE, true)
            months[month] = MutableStateFlow(AlbumMonth(month, listOf(cell)))
            val model = AlbumViewModel(records, NoAlbumCards, RecordsScenarios.clock(), id)
            store.put("album", model)
            backgroundScope.launch(dispatcher) { model.state.collect() }
            backgroundScope.launch(dispatcher) { model.day.collect() }
            runCurrent()
            model.openDay(cell)
            runCurrent()
            assertEquals(cell.localDate, model.day.value.date)
            model.moveMonth(-1)
            runCurrent()
            assertNull(model.day.value.date)
        }
}

internal object NoAlbumCards : RecordCardRepository {
    override fun observe(runId: Id): Flow<List<RecordCard>> = flowOf(emptyList())

    override suspend fun get(
        runId: Id,
        kind: CardKind,
    ): DomainResult<RecordCard?> = error("read-only album")

    override suspend fun save(card: RecordCard): DomainResult<RecordCard?> = error("read-only album")

    override suspend fun markShared(
        id: Id,
        sharedAt: Instant,
    ): DomainResult<Unit> = error("read-only album")
}
