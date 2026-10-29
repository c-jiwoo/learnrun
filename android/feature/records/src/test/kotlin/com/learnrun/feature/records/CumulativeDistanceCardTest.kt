package com.learnrun.feature.records

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.records.distance.CumulativeDistanceCard
import com.learnrun.feature.records.distance.CumulativeDistanceLifecycle
import com.learnrun.feature.records.distance.CumulativeDistanceState
import com.learnrun.feature.records.distance.CumulativeDistanceViewModel
import com.learnrun.feature.records.list.RecordsListScreen
import com.learnrun.feature.records.list.RecordsListState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.learnrun.core.domain.records.CumulativeDistanceCard as DistanceCard

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class CumulativeDistanceCardTest {
    @get:Rule val compose = createComposeRule()
    private val store = ViewModelStore()

    @After
    fun tearDown() {
        compose.runOnIdle { store.clear() }
    }

    @Test
    fun zeroLoadingAndFailureDoNotInventTotalsAndRetryIsReachable() {
        var state by mutableStateOf(CumulativeDistanceState())
        var retries = 0
        compose.setContent { LearnRunTheme { CumulativeDistanceCard(state, {}, { retries++ }) } }
        compose.onNodeWithText("누적 거리를 불러오고 있어요").assertIsDisplayed()
        compose.onNodeWithText("첫 달리기를 하면 비교가 시작돼요").assertDoesNotExist()
        compose.runOnIdle { state = CumulativeDistanceState(failed = true) }
        compose.onNodeWithText("누적 거리를 불러오지 못했어요").assertIsDisplayed()
        compose.onNodeWithText("다시 시도").performClick()
        assertEquals(1, retries)
        compose.runOnIdle { state = CumulativeDistanceState(DistanceCard(0.0, emptyList(), true)) }
        compose.onNodeWithText("첫 달리기를 하면 비교가 시작돼요").assertIsDisplayed()
        compose.onNodeWithText("0.00 km").assertDoesNotExist()
    }

    @Test
    fun actualListShowsCompletePhrasesAndKeepsRecordNavigation() {
        val detail = detailOf(fixture())
        val records = UiRecordsRepository(detail)
        val repository = CumulativeRepositoryStub()
        var opened = false
        compose.setContent {
            LearnRunTheme {
                RecordsListScreen(
                    RecordsListState(),
                    records.pages.collectAsLazyPagingItems(),
                    { opened = true },
                    {},
                    {},
                    cumulativeDistance =
                        CumulativeDistanceState(
                            DistanceCard(4_000.0, listOf(repository.first, repository.second), false),
                        ),
                )
            }
        }
        compose.onNodeWithText("4.00 km").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(repository.first.displayValue).assertIsDisplayed()
        compose.onNodeWithText(repository.second.displayValue).assertIsDisplayed()
        compose.onNodeWithTag("records_home").performScrollToNode(hasTestTag("record_${detail.runId}"))
        compose.onNodeWithTag("record_${detail.runId}").performClick()
        assertEquals(true, opened)
    }

    @Test
    fun tapReopenLifecycleRestartAndAccountSwitchUseLatestRepositoryValue() {
        val firstRepository = CumulativeRepositoryStub().apply { emit(4_000.0) }
        val secondRepository = CumulativeRepositoryStub()
        val firstModel = CumulativeDistanceViewModel(firstRepository)
        val secondModel = CumulativeDistanceViewModel(secondRepository)
        store.put("first", firstModel)
        store.put("second", secondModel)
        var model by mutableStateOf(firstModel)
        var visible by mutableStateOf(true)
        val owner =
            object : LifecycleOwner {
                override val lifecycle = LifecycleRegistry(this)
            }
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                LearnRunTheme {
                    if (visible) {
                        key(model) {
                            CumulativeDistanceLifecycle(model)
                            val state by model.state.collectAsStateWithLifecycle()
                            CumulativeDistanceCard(state, model::rotate, model::onEnter)
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("4.00 km").assertIsDisplayed()
        compose.onNodeWithTag("records_cumulative_distance").performClick()
        compose.runOnIdle { assertEquals(4_000.0 to "FIRST", firstRepository.selections.last()) }
        compose.runOnIdle { visible = false }
        compose.runOnIdle {
            firstRepository.emit(5_000.0)
            visible = true
        }
        compose.onNodeWithText("5.00 km").assertIsDisplayed()
        compose.runOnIdle { assertEquals(5_000.0 to "SECOND", firstRepository.selections.last()) }
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        compose.runOnIdle { firstRepository.emit(6_000.0) }
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        compose.onNodeWithText("6.00 km").assertIsDisplayed()
        compose.runOnIdle {
            model = secondModel
            store.put("first", CumulativeDistanceViewModel(firstRepository))
        }
        compose.onNodeWithText("6.00 km").assertDoesNotExist()
        compose.onNodeWithText("누적 거리를 불러오고 있어요").assertIsDisplayed()
        compose.runOnIdle { secondRepository.emit(300.0) }
        compose.onNodeWithText("0.30 km").assertIsDisplayed()
        compose.runOnIdle { assertEquals(300.0 to null, secondRepository.selections.single()) }
    }
}
