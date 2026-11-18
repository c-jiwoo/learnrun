package com.learnrun.feature.records

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumMonth
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.records.list.RecordsEntry
import com.learnrun.feature.records.list.RecordsListViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class RecordsListViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterEach
    fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun `REWARD_HEADER uses four of three owner guide and drops other account replay`() =
        runTest(dispatcher) {
            val fixture = fixture(RecordsScenario.REWARD_HEADER)
            val guide = fixture.foundation.weeklyRunGuides.first { it.weekStart == RecordsScenarios.WEEK_START }
            val weekly = MutableStateFlow<WeeklyRunGuide?>(guide)
            val owner =
                object : ViewModelStoreOwner {
                    override val viewModelStore = store
                }
            val model =
                ViewModelProvider(
                    owner,
                    viewModelFactory {
                        initializer {
                            RecordsListViewModel(
                                UiRecordsRepository(null),
                                flowOf(RecordsEntry(StageReadiness.READY)),
                                weekly,
                                RecordsScenarios.OWNER,
                            )
                        }
                    },
                )[RecordsListViewModel::class.java]
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect() }
            runCurrent()
            assertEquals(4, model.state.value.header.weeklyCompleted)
            assertEquals(3, model.state.value.header.weeklyTarget)
            weekly.value = guide.copy(userId = RecordsScenarios.OTHER_OWNER)
            runCurrent()
            assertNull(model.state.value.header.weeklyCompleted)
            weekly.value = null
            runCurrent()
            assertNull(model.state.value.header.weeklyTarget)
        }

    // S15P31E104-566: 기록 탭 앨범 카드는 기록이 있는 가장 최근 달의 최신 칸 4개만 쓰고, 앨범을 못 읽으면 빈 목록으로 둔다.
    @Test
    fun `album card reads the newest month and keeps four cells, empty on failure`() =
        runTest(dispatcher) {
            val nov = YearMonth.of(2026, 11)
            val cells = (12 downTo 6).map { AlbumDayCell(nov, nov.atDay(it), emptyList(), AlbumCardKind.AUTO, false) }
            val asked = mutableListOf<YearMonth>()
            val ok =
                object : RecordsReadRepository by UiRecordsRepository(null) {
                    override fun observeAlbumMonths(): Flow<List<YearMonth>> = flowOf(listOf(nov, nov.minusMonths(1)))

                    override fun observeAlbumMonth(month: YearMonth): Flow<AlbumMonth> {
                        asked += month
                        return flowOf(AlbumMonth(month, cells))
                    }
                }
            val model = listModel(ok, "ok")
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect() }
            runCurrent()
            assertEquals(listOf(nov), asked)
            assertEquals(
                (12 downTo 9).map { nov.atDay(it) },
                model.state.value.album
                    .map { it.localDate },
            )

            val failing =
                object : RecordsReadRepository by UiRecordsRepository(null) {
                    override fun observeAlbumMonths(): Flow<List<YearMonth>> = flow { throw IllegalStateException("db") }
                }
            val broken = listModel(failing, "failing")
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { broken.state.collect() }
            runCurrent()
            assertEquals(emptyList<AlbumDayCell>(), broken.state.value.album)
            assertEquals(false, broken.state.value.failed)
        }

    private fun listModel(
        repository: RecordsReadRepository,
        key: String,
    ): RecordsListViewModel {
        val owner =
            object : ViewModelStoreOwner {
                override val viewModelStore = store
            }
        return ViewModelProvider(
            owner,
            viewModelFactory {
                initializer {
                    RecordsListViewModel(
                        repository,
                        flowOf(RecordsEntry(StageReadiness.READY)),
                        flowOf(null),
                        RecordsScenarios.OWNER,
                    )
                }
            },
        )[key, RecordsListViewModel::class.java]
    }
}
