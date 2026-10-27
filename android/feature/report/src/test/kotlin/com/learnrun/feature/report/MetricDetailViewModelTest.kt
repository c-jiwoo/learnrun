package com.learnrun.feature.report

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.report.chart.Metric
import com.learnrun.feature.report.ResultFixtures.STARTED_AT
import com.learnrun.feature.report.ResultFixtures.record
import com.learnrun.feature.report.ResultFixtures.tracking
import com.learnrun.feature.report.charts.MetricDetailUiState
import com.learnrun.feature.report.charts.MetricDetailViewModel
import com.learnrun.feature.report.navigation.ReportRoutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

// T067: 지표 그래프는 기록을 지켜보다가 바뀌면(013이 나중에 채운 심박) 그래프 데이터를 다시 만든다.
@OptIn(ExperimentalCoroutinesApi::class)
class MetricDetailViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun heart(seconds: IntRange): List<HeartRateSample> =
        seconds.mapIndexed { index, second ->
            HeartRateSample(index, STARTED_AT.plusSeconds(second.toLong()), 140, trusted = true, source = HeartRateSource.WATCH_LIVE)
        }

    private fun watchRun(heart: List<HeartRateSample>): RunRecord =
        record(mode = RunMode.WATCH, tracking = tracking().copy(heartRateSamples = heart))

    private fun viewModel(
        runs: MutableStateFlow<RunRecord?>,
        runId: String? = ResultFixtures.RUN_ID.toString(),
    ) = MetricDetailViewModel(
        SavedStateHandle(listOfNotNull(runId?.let { ReportRoutes.RUN_ID to it }).toMap()),
        { runs },
        dispatcher,
    )

    @Test
    fun `기록이 바뀌면 다시 만들고 나중에 채운 심박도 그래프에 들어간다`() =
        runTest(dispatcher) {
            val runs = MutableStateFlow<RunRecord?>(watchRun(heart(0..4)))
            viewModel(runs).uiState.test {
                assertEquals(MetricDetailUiState.Loading, awaitItem())
                val first = awaitItem() as MetricDetailUiState.Ready
                assertTrue(first.heartRateRecorded)
                assertEquals(
                    5,
                    first.data.series
                        .getValue(Metric.HEART_RATE)
                        .raw.size,
                )

                runs.value = watchRun(heart(0..19))
                val filled = awaitItem() as MetricDetailUiState.Ready
                assertEquals(
                    20,
                    filled.data.series
                        .getValue(Metric.HEART_RATE)
                        .raw.size,
                )
                assertEquals(first.data.series[Metric.PACE], filled.data.series[Metric.PACE])
            }
        }

    @Test
    fun `휴대폰 기록은 심박 칸을 만들지 않고 없는 기록은 찾지 못함이다`() =
        runTest(dispatcher) {
            val runs = MutableStateFlow<RunRecord?>(record())
            viewModel(runs).uiState.test {
                skipItems(1)
                val ready = awaitItem() as MetricDetailUiState.Ready
                assertFalse(ready.heartRateRecorded)
                assertFalse(ready.data.series.containsKey(Metric.HEART_RATE))
                runs.value = null
                assertEquals(MetricDetailUiState.NotFound, awaitItem())
            }
            viewModel(runs, runId = null).uiState.test {
                skipItems(1)
                assertEquals(MetricDetailUiState.NotFound, awaitItem())
            }
        }
}
