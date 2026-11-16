package com.learnrun.feature.records

import androidx.lifecycle.ViewModelStore
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.records.DailyWeight
import com.learnrun.core.domain.records.DailyWeightSelector
import com.learnrun.core.domain.records.HcImportResult
import com.learnrun.core.domain.records.HealthConnectWeight
import com.learnrun.core.domain.records.LocalDateRange
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.WeeklyWeightComparisonRule
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightRecord
import com.learnrun.core.domain.records.WeightRecordRepository
import com.learnrun.core.domain.records.WeightTrend
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.records.weight.WeightViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WeightViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val fixture = RecordsScenarios.generate(RecordsScenario.WEIGHT_TWO_WEEKS)
    private val points = DailyWeightSelector.select(fixture.weights)
    private val trend =
        MutableStateFlow(WeightTrend(points, WeeklyWeightComparisonRule().compare(points, RecordsScenarios.WEEK_START), false))
    private val records =
        object : RecordsReadRepository by UiRecordsRepository(null) {
            override fun observeWeightTrend() = trend
        }
    private var writes = 0
    private val writer =
        object : WeightRecordRepository {
            override fun observeAll() = flowOf(emptyList<WeightRecord>())

            override fun observeDaily(range: LocalDateRange) = flowOf(emptyList<DailyWeight>())

            override fun observeLatest() = flowOf<WeightRecord?>(null)

            override suspend fun upsertFromHealthConnect(items: List<HealthConnectWeight>) = DomainResult.Success(HcImportResult(0, 0, 0))

            override suspend fun addManual(
                input: ManualWeightInput,
                entryPoint: WeightEntryPoint,
            ): DomainResult<WeightRecord> {
                assertEquals(WeightEntryPoint.RECORDS, entryPoint)
                writes++
                return DomainResult.Failure(DomainError.Validation("OUT_OF_RANGE", "weightKg"))
            }
        }

    @BeforeEach fun setup() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterEach fun cleanup() {
        store.clear()
        Dispatchers.resetMain()
    }

    @Test fun `WEIGHT_INPUT_RANGE invalid form never writes and domain failure keeps input`() =
        runTest(dispatcher) {
            val model = WeightViewModel(records, writer, RecordsScenarios.clock())
            store.put("weight", model)
            model.openInput()
            for (kg in listOf("29.9", "200.1", "70.25")) {
                model.editKg(kg)
                model.save()
                runCurrent()
                assertEquals(0, writes)
                assertNotNull(
                    model.state.value.input
                        ?.kgError,
                )
            }
            model.editKg("70.2")
            model.save()
            model.save()
            runCurrent()
            assertEquals(1, writes)
            assertEquals(
                "70.2",
                model.state.value.input
                    ?.kg,
            )
            assertNotNull(
                model.state.value.input
                    ?.kgError,
            )
        }

    @Test fun `actual calendar and future time errors keep the form and never call writer`() =
        runTest(dispatcher) {
            val model = WeightViewModel(records, writer, RecordsScenarios.clock())
            store.put("weight", model)
            model.openInput()
            model.editKg("70.2")
            model.editDate("2026-02-30")
            model.save()
            assertNotNull(
                model.state.value.input
                    ?.dateError,
            )
            model.editDate("2026-10-23")
            model.editTime("25:00")
            model.save()
            assertNotNull(
                model.state.value.input
                    ?.timeError,
            )
            model.editTime("21:06")
            model.save()
            assertEquals(
                com.learnrun.feature.records.weight.WeightInputError.FUTURE,
                model.state.value.input
                    ?.timeError,
            )
            runCurrent()
            assertEquals(0, writes)
            model.editTime("21:05")
            model.save()
            runCurrent()
            assertEquals(1, writes)
        }
}
