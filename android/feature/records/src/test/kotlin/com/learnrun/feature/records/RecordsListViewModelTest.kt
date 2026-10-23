package com.learnrun.feature.records

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.records.list.RecordsEntry
import com.learnrun.feature.records.list.RecordsListViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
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
            val rewards = MutableStateFlow<RecordsRewards?>(RecordsRewards(RecordsScenarios.OWNER, 1240, 3, 5))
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
                                rewards,
                                RecordsScenarios.OWNER,
                            )
                        }
                    },
                )[RecordsListViewModel::class.java]
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect() }
            runCurrent()
            assertEquals(4, model.state.value.header.weeklyCompleted)
            assertEquals(3, model.state.value.header.weeklyTarget)
            assertEquals(
                1240,
                model.state.value.header.rewards
                    ?.totalXp,
            )
            weekly.value = guide.copy(userId = RecordsScenarios.OTHER_OWNER)
            rewards.value = RecordsRewards(RecordsScenarios.OTHER_OWNER, 5000, 10, 12)
            runCurrent()
            assertNull(model.state.value.header.weeklyCompleted)
            assertNull(model.state.value.header.rewards)
            weekly.value = null
            rewards.value = null
            runCurrent()
            assertNull(model.state.value.header.weeklyTarget)
        }
}
