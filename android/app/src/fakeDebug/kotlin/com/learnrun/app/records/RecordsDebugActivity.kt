package com.learnrun.app.records

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.Room
import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.records.RecordsReadRepositoryImpl
import com.learnrun.core.data.records.WeeklySummaryReader
import com.learnrun.core.data.stage.StageDataModule
import com.learnrun.core.data.stage.WeeklyRunGuideRepositoryImpl
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.fixtures.records.FakeRecordsFeedbackRepository
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.records.list.RecordsEntry
import com.learnrun.feature.records.list.RecordsListRoute
import com.learnrun.feature.records.list.RecordsListViewModel
import com.learnrun.feature.records.summary.SummaryViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Optional

/** SC-005 관찰용 진입점. 매번 별도 메모리 DB를 만들고 기존 기록 화면을 연다. */
class RecordsDebugActivity : ComponentActivity() {
    private var databases: UserDatabaseProvider? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val fixture = RecordsScenarios.generate(RecordsScenario.WEEK_4_OF_3)
            val clock = RecordsScenarios.clock()
            val week = RecordsScenarios.WEEK_START
            val stage = checkNotNull(fixture.foundation.stageState)
            val provider =
                UserDatabaseProvider(applicationContext) { context, _ ->
                    Room.inMemoryDatabaseBuilder(context, LearnRunDatabase::class.java).build()
                }
            databases = provider
            val db = provider.open(fixture.foundation.owner)
            db.withTransaction {
                db.stageDao().upsertStage(stage.copy(belongingWeek = week).toEntity())
                fixture.foundation.runs.forEach { db.runDao().upsertAggregate(it.toAggregate()) }
            }
            val guides = WeeklyRunGuideRepositoryImpl(provider)
            guides.merge(fixture.foundation.weeklyRunGuides.single { it.weekStart == week })
            val repository =
                RecordsReadRepositoryImpl(
                    provider,
                    FakeRecordsFeedbackRepository(),
                    Optional.empty(),
                    WeeklySummaryReader(provider, guides, clock, StageDataModule.clockTicker(applicationContext, clock)),
                )
            setContent {
                LearnRunTheme {
                    val list: RecordsListViewModel =
                        viewModel {
                            RecordsListViewModel(
                                repository,
                                flowOf(RecordsEntry(StageReadiness.READY, currentStageNumber = stage.currentStageNumber)),
                                guides.observeWeeklyGuide(week),
                                accountId = fixture.foundation.owner,
                            )
                        }
                    val summary: SummaryViewModel = viewModel { SummaryViewModel(repository) }
                    RecordsListRoute(list, {}, summaryViewModel = summary, onOpenGrowth = {}, onOpenWeight = {})
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // 회전 때도 이전 조회를 먼저 끝내고 새 인스턴스에서 같은 fixture를 다시 연다.
        viewModelStore.clear()
        runBlocking(Dispatchers.IO) { databases?.lock() }
    }
}
