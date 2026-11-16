package com.learnrun.feature.records

import androidx.lifecycle.ViewModelStore
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.ComparisonForm
import com.learnrun.core.domain.records.ComparisonPhrase
import com.learnrun.core.domain.records.CumulativeDistanceCard
import com.learnrun.core.domain.records.DistanceMilestoneRepository
import com.learnrun.core.domain.records.MilestoneForRun
import com.learnrun.feature.records.distance.CumulativeDistanceViewModel
import com.learnrun.feature.records.distance.LastShownDistanceStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CumulativeDistanceViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    private fun model(repository: CumulativeRepositoryStub) = CumulativeDistanceViewModel(repository).also { store.put("distance", it) }

    @Test
    fun `ROTATE uses latest total and previous key but ignores unrelated emissions`() =
        runTest(dispatcher) {
            val repository = CumulativeRepositoryStub()
            val model = model(repository)
            model.onEnter()
            runCurrent()
            assertNull(model.state.value.card)
            repository.emit(4_000.0)
            runCurrent()
            assertEquals(
                "FIRST",
                model.state.value.card
                    ?.phrases
                    ?.first()
                    ?.targetKey,
            )
            model.rotate()
            assertEquals(4_000.0 to "FIRST", repository.selections.last())
            assertEquals(
                "SECOND",
                model.state.value.card
                    ?.phrases
                    ?.first()
                    ?.targetKey,
            )
            repository.emit(4_000.0, listOf(repository.first))
            runCurrent()
            assertEquals(2, repository.selections.size)
            repository.emit(5_000.0)
            runCurrent()
            assertEquals(
                5_000.0,
                model.state.value.card
                    ?.totalMeters,
            )
            assertEquals(5_000.0 to "SECOND", repository.selections.last())
            model.onExit()
            repository.emit(6_000.0)
            runCurrent()
            assertEquals(
                5_000.0,
                model.state.value.card
                    ?.totalMeters,
            )
            model.onEnter()
            // 다시 조회하는 동안에도 직전 카드를 둔다("불러오는 중"으로 줄었다 커지지 않게).
            assertEquals(
                5_000.0,
                model.state.value.card
                    ?.totalMeters,
            )
            runCurrent()
            assertEquals(
                6_000.0,
                model.state.value.card
                    ?.totalMeters,
            )
            assertEquals(6_000.0 to "FIRST", repository.selections.last())
        }

    @Test
    fun `등장 연출은 방문마다 한 번이고 거리가 늘면 다시 재생한다`() =
        runTest(dispatcher) {
            val repository = CumulativeRepositoryStub()
            val model = model(repository)
            model.onEnter()
            repository.emit(4_000.0)
            runCurrent()
            assertFalse(model.state.value.entryPlayed)
            model.state.value.onEntryStart()
            assertTrue(model.state.value.entryPlayed)
            // 문구를 돌려도 이번 방문에는 끝난 모습을 유지한다.
            model.rotate()
            assertTrue(model.state.value.entryPlayed)
            model.state.value.onEntryStart()
            assertTrue(model.state.value.entryPlayed)
            // 보는 동안 거리가 늘면 새 거리의 연출을 다시 보여 준다.
            repository.emit(5_000.0)
            runCurrent()
            assertFalse(model.state.value.entryPlayed)
            model.state.value.onEntryStart()
            assertTrue(model.state.value.entryPlayed)
            // 탭을 떠났다 오면 새 방문이라 다시 재생한다.
            model.onExit()
            model.onEnter()
            runCurrent()
            assertFalse(model.state.value.entryPlayed)
        }

    @Test
    fun `ZERO delayed first result failure and retry remain distinct`() =
        runTest(dispatcher) {
            val repository = CumulativeRepositoryStub()
            val model = model(repository)
            model.onEnter()
            runCurrent()
            assertNull(model.state.value.card)
            assertFalse(model.state.value.failed)
            repository.events.value = Result.failure(IllegalStateException("read failed"))
            runCurrent()
            assertTrue(model.state.value.failed)
            assertNull(model.state.value.card)
            repository.emit(0.0)
            model.onEnter()
            runCurrent()
            assertFalse(model.state.value.failed)
            assertTrue(
                model.state.value.card!!
                    .emptyGuide,
            )
            assertTrue(
                model.state.value.card!!
                    .phrases
                    .isEmpty(),
            )
        }

    @Test
    fun `ROTATE sole candidate stays and cleared account never supplies next account state`() =
        runTest(dispatcher) {
            val first =
                CumulativeRepositoryStub().apply {
                    soleCandidate = true
                    emit(500.0)
                }
            val oldModel = model(first)
            oldModel.onEnter()
            runCurrent()
            oldModel.rotate()
            oldModel.onExit()
            oldModel.onEnter()
            runCurrent()
            assertEquals(
                "FIRST",
                oldModel.state.value.card
                    ?.phrases
                    ?.first()
                    ?.targetKey,
            )
            store.clear()
            val second = CumulativeRepositoryStub()
            val nextModel = model(second)
            assertNull(nextModel.state.value.card)
            nextModel.onEnter()
            first.emit(999_000.0)
            runCurrent()
            assertNull(nextModel.state.value.card)
            second.emit(300.0)
            runCurrent()
            assertEquals(300.0 to null, second.selections.single())
        }

    @Test
    fun `RUN FROM uses last shown distance once and follows growth while visible`() =
        runTest(dispatcher) {
            val repository = CumulativeRepositoryStub().apply { emit(84_000.0) }
            val lastShown = MemoryLastShownStore(37_420.0)
            val model = CumulativeDistanceViewModel(repository).also { store.put("distance", it) }
            model.attachLastShownStore(lastShown)
            model.onEnter()
            runCurrent()
            assertEquals(37_420.0, model.state.value.runFromMeters)
            assertEquals(37_420.0, lastShown.meters)
            model.state.value.onShown()
            runCurrent()
            assertEquals(84_000.0, lastShown.meters)
            repository.emit(90_000.0)
            runCurrent()
            assertEquals(84_000.0, model.state.value.runFromMeters)
            val interrupted = model.state.value.onShown
            model.onExit()
            interrupted()
            runCurrent()
            assertEquals(84_000.0, lastShown.meters)
            model.onEnter()
            runCurrent()
            assertEquals(84_000.0, model.state.value.runFromMeters)
            model.state.value.onShown()
            runCurrent()
            assertEquals(90_000.0, lastShown.meters)
        }

    @Test
    fun `slow read preserves the previous distance until it is actually loaded`() =
        runTest(dispatcher) {
            val loaded = CompletableDeferred<Double?>()
            val writes = mutableListOf<Double>()
            val delayed =
                object : LastShownDistanceStore {
                    override suspend fun read(): Double? = loaded.await()

                    override suspend fun write(meters: Double) {
                        writes += meters
                    }
                }
            val model = CumulativeDistanceViewModel(CumulativeRepositoryStub().apply { emit(84_000.0) }, delayed)
            store.put("distance", model)
            model.onEnter()
            advanceTimeBy(2_000)
            runCurrent()
            assertNull(model.state.value.card)
            model.state.value.onShown()
            assertTrue(writes.isEmpty())
            loaded.complete(76_000.0)
            runCurrent()
            assertEquals(76_000.0, model.state.value.runFromMeters)
            assertTrue(writes.isEmpty())
            model.state.value.onShown()
            runCurrent()
            assertEquals(listOf(84_000.0), writes)
        }

    @Test
    fun `read failure allows retry without overwriting the last shown distance`() =
        runTest(dispatcher) {
            var fails = true
            val writes = mutableListOf<Double>()
            val saved =
                object : LastShownDistanceStore {
                    override suspend fun read(): Double? {
                        if (fails) error("prefs unavailable")
                        return 76_000.0
                    }

                    override suspend fun write(meters: Double) {
                        writes += meters
                    }
                }
            val model = CumulativeDistanceViewModel(CumulativeRepositoryStub().apply { emit(84_000.0) }, saved)
            store.put("distance", model)
            model.onEnter()
            runCurrent()
            assertTrue(model.state.value.failed)
            model.state.value.onShown()
            runCurrent()
            assertTrue(writes.isEmpty())
            fails = false
            model.onEnter()
            runCurrent()
            assertEquals(76_000.0, model.state.value.runFromMeters)
        }

    @Test
    fun `leaving during a pending read cancels it without saving`() =
        runTest(dispatcher) {
            val loaded = CompletableDeferred<Double?>()
            val writes = mutableListOf<Double>()
            val saved =
                object : LastShownDistanceStore {
                    override suspend fun read(): Double? = loaded.await()

                    override suspend fun write(meters: Double) {
                        writes += meters
                    }
                }
            val model = CumulativeDistanceViewModel(CumulativeRepositoryStub().apply { emit(84_000.0) }, saved)
            store.put("distance", model)
            model.onEnter()
            runCurrent()
            model.onExit()
            loaded.complete(76_000.0)
            runCurrent()
            assertNull(model.state.value.card)
            assertFalse(model.state.value.failed)
            assertTrue(writes.isEmpty())
        }

    @Test
    fun `RUN FROM is empty for a new account and never goes backwards`() =
        runTest(dispatcher) {
            val repository = CumulativeRepositoryStub().apply { emit(5_000.0) }
            val fresh = MemoryLastShownStore(null)
            val model = CumulativeDistanceViewModel(repository, fresh).also { store.put("distance", it) }
            model.onEnter()
            runCurrent()
            assertNull(model.state.value.runFromMeters)
            assertNull(fresh.meters)
            model.state.value.onShown()
            runCurrent()
            assertEquals(5_000.0, fresh.meters)
            store.clear()
            val shrunk = CumulativeDistanceViewModel(CumulativeRepositoryStub().apply { emit(3_000.0) }, MemoryLastShownStore(5_000.0))
            store.put("distance", shrunk)
            shrunk.onEnter()
            runCurrent()
            assertNull(shrunk.state.value.runFromMeters)
        }

    @Test
    fun `탭에 다시 들어오면 직전 카드를 둔 채 등장 연출만 새로 한다`() =
        runTest(dispatcher) {
            val repository = CumulativeRepositoryStub().apply { emit(4_000.0) }
            val saved = MemoryLastShownStore(null)
            val model = CumulativeDistanceViewModel(repository, saved).also { store.put("distance", it) }
            model.onEnter()
            runCurrent()
            model.state.value.onEntryStart()
            model.state.value.onShown()
            runCurrent()
            model.onExit()
            // 떠나 있는 동안에도 카드는 남고, 다음 방문 첫 프레임이 지난 방문의 '등장 끝남'을 쓰지 않는다.
            assertEquals(
                4_000.0,
                model.state.value.card
                    ?.totalMeters,
            )
            assertFalse(model.state.value.entryPlayed)
            model.onEnter()
            assertEquals(
                4_000.0,
                model.state.value.card
                    ?.totalMeters,
            )
            assertFalse(model.state.value.failed)
            assertNull(model.state.value.runFromMeters)
            // 조회가 끝나기 전에 카드가 연출을 시작해도 이번 방문 것으로 기록된다.
            model.state.value.onEntryStart()
            assertTrue(model.state.value.entryPlayed)
            runCurrent()
            assertTrue(model.state.value.entryPlayed)
            assertEquals(2, repository.selections.size)
        }

    @Test
    fun `떠나 있는 동안 거리가 늘면 남긴 카드로는 연출하지 않고 새 거리에서 지난번 위치부터 달려온다`() =
        runTest(dispatcher) {
            val repository = CumulativeRepositoryStub().apply { emit(4_000.0) }
            val saved = MemoryLastShownStore(null)
            val model = CumulativeDistanceViewModel(repository, saved).also { store.put("distance", it) }
            model.onEnter()
            runCurrent()
            assertFalse(model.state.value.stale)
            model.state.value.onEntryStart()
            model.state.value.onShown()
            runCurrent()
            model.onExit()
            assertTrue(model.state.value.stale)
            // 다른 탭에서 동기화가 끝나 거리가 늘었다.
            repository.emit(6_000.0)
            model.onEnter()
            // 첫 프레임은 남긴 카드라 장면 자리는 그대로 두되(불러오는 중으로 줄지 않음) 연출은 아직 시작하지 않는다.
            assertEquals(
                4_000.0,
                model.state.value.card
                    ?.totalMeters,
            )
            assertTrue(model.state.value.stale)
            assertNull(model.state.value.runFromMeters)
            runCurrent()
            assertFalse(model.state.value.stale)
            assertEquals(
                6_000.0,
                model.state.value.card
                    ?.totalMeters,
            )
            assertEquals(4_000.0, model.state.value.runFromMeters)
            assertFalse(model.state.value.entryPlayed)
            // 새 장면의 등장이 끝나면 새 거리를 지난번 위치로 남긴다.
            model.state.value.onEntryStart()
            model.state.value.onShown()
            runCurrent()
            assertEquals(6_000.0, saved.meters)
        }

    @Test
    fun `미리 받아 둔 카드로 처음 들어갈 때도 불러오는 중 없이 시작한다`() =
        runTest(dispatcher) {
            val repository = CumulativeRepositoryStub().apply { emit(4_000.0) }
            val model = model(repository)
            model.prefetch()
            runCurrent()
            assertEquals(
                4_000.0,
                model.state.value.card
                    ?.totalMeters,
            )
            // 문구 고르기는 탭에 들어갈 때 한다.
            assertTrue(repository.selections.isEmpty())
            assertTrue(model.state.value.stale)
            model.onEnter()
            assertEquals(
                4_000.0,
                model.state.value.card
                    ?.totalMeters,
            )
            assertFalse(model.state.value.entryPlayed)
            assertTrue(model.state.value.stale)
            runCurrent()
            assertFalse(model.state.value.stale)
            assertEquals(4_000.0 to null, repository.selections.single())
            // 탭을 보는 중이거나 카드가 있으면 다시 받지 않는다.
            model.prefetch()
            runCurrent()
            assertEquals(1, repository.selections.size)
        }

    @Test
    fun `미리 받기가 실패하면 실패로 남기고 탭에 들어가면 다시 조회한다`() =
        runTest(dispatcher) {
            val repository = CumulativeRepositoryStub()
            repository.events.value = Result.failure(IllegalStateException("read failed"))
            val model = model(repository)
            model.prefetch()
            runCurrent()
            assertTrue(model.state.value.failed)
            assertNull(model.state.value.card)
            repository.emit(4_000.0)
            model.onEnter()
            runCurrent()
            assertFalse(model.state.value.failed)
            assertEquals(
                4_000.0,
                model.state.value.card
                    ?.totalMeters,
            )
        }
}

private class MemoryLastShownStore(
    var meters: Double?,
) : LastShownDistanceStore {
    override suspend fun read() = meters

    override suspend fun write(meters: Double) {
        this.meters = meters
    }
}

internal class CumulativeRepositoryStub : DistanceMilestoneRepository {
    val first = ComparisonPhrase("FIRST", 1.0, ComparisonForm.MULTIPLE_ONE_DECIMAL, "첫 번째 실제 비교 문구")
    val second = ComparisonPhrase("SECOND", 1.0, ComparisonForm.MULTIPLE_ONE_DECIMAL, "두 번째 실제 비교 문구")
    val events = MutableStateFlow<Result<CumulativeDistanceCard>?>(null)
    val selections = mutableListOf<Pair<Double, String?>>()
    var soleCandidate = false

    fun emit(
        total: Double,
        phrases: List<ComparisonPhrase> = emptyList(),
    ) {
        events.value = Result.success(CumulativeDistanceCard(total, phrases, total == 0.0))
    }

    override fun observeCumulative() = events.filterNotNull().map { it.getOrThrow() }

    override fun phrasesFor(
        totalMeters: Double,
        previousFirstKey: String?,
    ): List<ComparisonPhrase> {
        selections += totalMeters to previousFirstKey
        return when {
            totalMeters == 0.0 -> emptyList()
            soleCandidate -> listOf(first)
            previousFirstKey == first.targetKey -> listOf(second, first)
            else -> listOf(first, second)
        }
    }

    override fun observeForRun(runId: Id) = flowOf(emptyList<MilestoneForRun>())

    override suspend fun markCelebrated(
        runId: Id,
        targetKey: String,
    ): DomainResult<Unit> = error("UI must not award milestones")
}
