package com.learnrun.feature.prerun

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.WindForecast
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.FakeTodayRunPlanReader
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.feature.prerun.usecase.ObservePreRunState
import com.learnrun.feature.prerun.usecase.PreRunDraftSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

/**
 * 강풍 안내(FR-024, 2026-11-16). 들어올 때마다 창을 저절로 띄우지 않는다. 바람 칩이 경고색이 되고, 눌렀을 때만 안내 창을 연다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WindNoticeTest {
    private val ids = SeededIdGenerator(5050)
    private val owner = ids.newId()
    private val clock = FixedClock(Instant.parse("2026-10-23T05:10:00Z"), ZoneId.of("Asia/Seoul"))
    private val reader =
        FakeTodayRunPlanReader(PreRunPlans.ready(SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, owner)))
    private val drafts = Drafts()
    private val weather = MutableStateFlow<WindForecast>(WindForecast.Loading)

    private fun strong(speed: Double = 5.0) =
        WindForecast.Loaded(
            listOf(WeatherHour(Instant.parse("2026-10-23T05:00:00Z"), speed, 270.0)),
            strongWind = true,
            fetchedAt = Instant.parse("2026-10-23T05:00:00Z"),
        )

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.open(): PreRunViewModel {
        val viewModel =
            PreRunViewModel(
                PreRunRoute.stage(),
                ObservePreRunState(reader),
                PreRunDraftSession(owner, PreRunRoute.stage(), drafts, clock, ids),
                weather = weather,
            )
        // 화면이 상태를 구독하는 동안에만 날씨를 받으므로 바로 구독을 시작한다.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        return viewModel
    }

    @Test
    fun `강풍 예보를 받아도 안내 창을 저절로 띄우지 않는다`() =
        runTest {
            val viewModel = open()

            weather.value = strong()

            assertFalse(viewModel.windNotice.value)
            assertEquals(strong(), viewModel.state.value?.weather)
            assertEquals(null, drafts.value?.windNoticeShownAt)
        }

    @Test
    fun `강풍일 때 바람 칩을 누르면 안내 창을 열고 닫을 수 있으며 다시 누르면 또 연다`() =
        runTest {
            val viewModel = open()
            weather.value = strong()

            viewModel.showWindNotice()
            assertTrue(viewModel.windNotice.value)
            viewModel.dismissWindNotice()
            assertFalse(viewModel.windNotice.value)

            viewModel.showWindNotice()
            assertTrue(viewModel.windNotice.value)
        }

    @Test
    fun `강풍이 아니거나 날씨를 못 받으면 눌러도 열지 않는다`() =
        runTest {
            val viewModel = open()

            weather.value =
                WindForecast.Loaded(
                    listOf(WeatherHour(Instant.parse("2026-10-23T05:00:00Z"), 4.9, 270.0)),
                    strongWind = false,
                    fetchedAt = Instant.parse("2026-10-23T05:00:00Z"),
                )
            viewModel.showWindNotice()
            assertFalse(viewModel.windNotice.value)

            weather.value = WindForecast.Unavailable
            viewModel.showWindNotice()
            assertFalse(viewModel.windNotice.value)
        }

    @Test
    fun `화면을 떠나면 열려 있던 안내 창을 닫는다`() =
        runTest {
            val viewModel = open()
            weather.value = strong()
            viewModel.showWindNotice()

            viewModel.stop()

            assertFalse(viewModel.windNotice.value)
        }

    private class Drafts : PreRunDraftRepository {
        var value: PreRunDraft? = null

        override suspend fun get(): DomainResult<PreRunDraft?> = DomainResult.Success(value)

        override suspend fun save(draft: PreRunDraft): DomainResult<Unit> {
            value = draft
            return DomainResult.Success(Unit)
        }

        override suspend fun discardOnExit(): DomainResult<Unit> = DomainResult.Success(Unit)

        override suspend fun complete(): DomainResult<Unit> {
            value = null
            return DomainResult.Success(Unit)
        }
    }
}
