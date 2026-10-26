package com.learnrun.feature.records

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.records.ViewOrigin
import com.learnrun.core.domain.report.PerceivedExertionRule
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.feature.records.detail.RecordDetailViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecordDetailViewModelTest {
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

    private fun model(
        repository: UiRecordsRepository,
        seen: UiResultSeen,
        writer: suspend (com.learnrun.core.domain.model.Id, Int) -> DomainResult<Unit>,
    ): RecordDetailViewModel {
        val owner =
            object : ViewModelStoreOwner {
                override val viewModelStore = store
            }
        return ViewModelProvider(
            owner,
            viewModelFactory {
                initializer { RecordDetailViewModel(requireNotNull(repository.detail.value).runId, repository, seen, writer) }
            },
        )[RecordDetailViewModel::class.java].also { it.reload() }
    }

    @Test
    fun `LATE_RPE writes only owner approved report change and persists detail seen`() =
        runTest(dispatcher) {
            val fixture = fixture(RecordsScenario.LATE_RPE)
            val run = fixture.foundation.runs.last { it.kind == RunKind.CHALLENGE }
            val repository = UiRecordsRepository(detailOf(fixture, run))
            val seen = UiResultSeen(repository)
            val writes = mutableListOf<Pair<com.learnrun.core.domain.model.Id, Int>>()
            val model =
                model(repository, seen) { id, level ->
                    writes += id to level
                    val report = (PerceivedExertionRule.apply(run, level) as DomainResult.Success).value
                    repository.detail.value = repository.detail.value!!.copy(report = report)
                    DomainResult.Success(Unit)
                }
            runCurrent()
            model.savePerceivedExertion(3)
            runCurrent()
            assertEquals(listOf(run.id to 3), writes)
            assertEquals(
                run.report!!.copy(perceivedExertion = 3),
                model.state.value.detail!!
                    .report,
            )
            assertEquals(
                run.judgement,
                model.state.value.detail!!
                    .judgement,
            )
            assertEquals(
                run.start,
                model.state.value.detail!!
                    .startConditions,
            )
            assertEquals(listOf(run.id to ViewOrigin.RECORD_DETAIL), seen.calls)
            assertEquals(setOf(run.id), seen.ids.value)
        }

    @Test
    fun `assessment and report not yet available never call ordinary RPE writer`() =
        runTest(dispatcher) {
            val original = detailOf(fixture())
            val repository = UiRecordsRepository(original.copy(kind = RunKind.ASSESSMENT))
            var calls = 0
            val model =
                model(repository, UiResultSeen(repository)) { _, _ ->
                    calls++
                    DomainResult.Success(Unit)
                }
            runCurrent()
            model.savePerceivedExertion(3)
            repository.detail.value = original.copy(report = null)
            runCurrent()
            model.savePerceivedExertion(3)
            runCurrent()
            assertEquals(0, calls)
        }

    @Test
    fun `removed record clears previous detail and disables subsequent writes`() =
        runTest(dispatcher) {
            val repository = UiRecordsRepository(detailOf(fixture()))
            var calls = 0
            val model =
                model(repository, UiResultSeen(repository)) { _, _ ->
                    calls++
                    DomainResult.Success(Unit)
                }
            runCurrent()
            repository.detail.value = null
            runCurrent()
            assertNull(model.state.value.detail)
            assertFalse(model.state.value.loading)
            model.savePerceivedExertion(3)
            runCurrent()
            assertEquals(0, calls)
        }
}
