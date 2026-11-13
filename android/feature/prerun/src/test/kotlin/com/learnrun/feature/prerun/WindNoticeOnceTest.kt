package com.learnrun.feature.prerun

import com.learnrun.core.domain.common.DomainError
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
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** 강풍 안내는 초안당 한 번이다(SC-005, FR-024). 재요청·이동 재요청·화면 재진입으로 다시 뜨지 않고 새 초안에서만 다시 뜬다. */
@OptIn(ExperimentalCoroutinesApi::class)
class WindNoticeOnceTest {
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
    fun `강풍 예보를 처음 받으면 안내를 띄우고 보인 시각을 초안에 남긴다`() =
        runTest {
            val viewModel = open()
            assertFalse(viewModel.windNotice.value)

            weather.value = strong()

            assertTrue(viewModel.windNotice.value)
            assertEquals(clock.now(), drafts.value?.windNoticeShownAt)
            assertEquals(strong(), viewModel.state.value?.weather)
            viewModel.dismissWindNotice()
            assertFalse(viewModel.windNotice.value)
        }

    @Test
    fun `같은 초안에서는 재요청·10km 이동 재요청·화면 재진입 뒤에도 다시 띄우지 않는다`() =
        runTest {
            val first = open()
            weather.value = strong()
            first.dismissWindNotice()
            val shownAt = drafts.value?.windNoticeShownAt
            clock.advance(Duration.ofMinutes(5))

            weather.value = strong(speed = 6.0) // 1시간이 지나 다시 받은 값
            weather.value = WindForecast.Loading
            weather.value = strong(speed = 7.0) // 10km 이동 뒤 다시 받은 값
            assertFalse(first.windNotice.value)

            first.stop()
            first.resume()
            assertFalse(first.windNotice.value)

            val reopened = open()
            assertFalse(reopened.windNotice.value)
            assertEquals(shownAt, drafts.value?.windNoticeShownAt)
        }

    @Test
    fun `체크인 전에 화면을 떠났다 다시 들어와도 다시 띄우지 않는다`() =
        runTest {
            drafts.keepNoticesOnlyOnExit = true
            val first = open()
            weather.value = strong()
            first.dismissWindNotice()
            first.onPain(false)

            first.stop()
            assertEquals(null, drafts.value?.pain)
            first.resume()
            assertFalse(first.windNotice.value)

            val reopened = open()
            assertFalse(reopened.windNotice.value)
            assertEquals(1, drafts.noticeSaves)
        }

    @Test
    fun `새 초안에서는 다시 띄운다`() =
        runTest {
            open()
            weather.value = strong()
            val firstDraft = drafts.value?.draftId

            drafts.complete()
            val next = open()

            assertTrue(next.windNotice.value)
            assertNotEquals(firstDraft, drafts.value?.draftId)
        }

    @Test
    fun `강풍이 아니거나 날씨를 못 받으면 띄우지 않는다`() =
        runTest {
            val viewModel = open()

            weather.value =
                WindForecast.Loaded(
                    listOf(WeatherHour(Instant.parse("2026-10-23T05:00:00Z"), 4.9, 270.0)),
                    strongWind = false,
                    fetchedAt = Instant.parse("2026-10-23T05:00:00Z"),
                )
            weather.value = WindForecast.Unavailable

            assertFalse(viewModel.windNotice.value)
            assertEquals(null, drafts.value?.windNoticeShownAt)
        }

    @Test
    fun `안내 저장이 실패해도 시작 화면 오류로 올리지 않고 저장 요청을 겹치지 않는다`() =
        runTest {
            val viewModel = open()
            drafts.failNoticeSave = true

            weather.value = strong()
            weather.value = strong(speed = 6.0)

            assertFalse(viewModel.windNotice.value)
            assertEquals(null, viewModel.state.value?.error)
            assertEquals(2, drafts.noticeSaves)

            // 다음 예보 때 다시 시도해 성공하면 띄운다.
            drafts.failNoticeSave = false
            weather.value = strong(speed = 7.0)
            assertTrue(viewModel.windNotice.value)
        }

    // 체크인을 마친 초안처럼 화면을 떠나도 남는다. 출발(complete)하면 지운다.
    private class Drafts : PreRunDraftRepository {
        var value: PreRunDraft? = null
        var failNoticeSave = false
        var noticeSaves = 0

        override suspend fun get(): DomainResult<PreRunDraft?> = DomainResult.Success(value)

        override suspend fun save(draft: PreRunDraft): DomainResult<Unit> {
            if (draft.windNoticeShownAt != null && value?.windNoticeShownAt == null) {
                noticeSaves += 1
                if (failNoticeSave) return DomainResult.Failure(DomainError.Unavailable())
            }
            value = draft
            return DomainResult.Success(Unit)
        }

        // true면 실제 저장소처럼 체크인 전 초안의 답·선택을 비우고 안내 기록만 남긴다.
        var keepNoticesOnlyOnExit = false

        override suspend fun discardOnExit(): DomainResult<Unit> {
            val current = value
            if (keepNoticesOnlyOnExit && current != null && current.checkInCompletedAt == null) {
                value =
                    if (current.windNoticeShownAt == null && current.gpsJumpNoticeShownAt == null) {
                        null
                    } else {
                        current.copy(pain = null, painAreas = emptySet(), fatigue = null, selectionKind = null, selectionLowerStage = null)
                    }
            }
            return DomainResult.Success(Unit)
        }

        override suspend fun complete(): DomainResult<Unit> {
            value = null
            return DomainResult.Success(Unit)
        }
    }
}
