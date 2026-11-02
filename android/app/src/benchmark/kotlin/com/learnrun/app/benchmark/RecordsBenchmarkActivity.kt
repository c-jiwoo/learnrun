package com.learnrun.app.benchmark

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.paging.compose.collectAsLazyPagingItems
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
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.fixtures.records.FakeRecordsFeedbackRepository
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.records.list.RecordsEntry
import com.learnrun.feature.records.list.RecordsHeaderState
import com.learnrun.feature.records.list.RecordsListScreen
import com.learnrun.feature.records.list.RecordsListState
import com.learnrun.feature.records.summary.SummaryState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Optional

/** T023·T037: 실제 Room 조회부터 카드/목록 그리기까지 측정한다. 서버·사용자 DB에는 접근하지 않는다. */
class RecordsBenchmarkActivity : ComponentActivity() {
    private var databases: UserDatabaseProvider? = null

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val summaryMode = intent.getBooleanExtra("summary", false)
            val fixture = RecordsScenarios.generate(if (summaryMode) RecordsScenario.SUMMARY_500 else RecordsScenario.LIST_500)
            check(fixture.foundation.runs.size == 500)
            val clock = RecordsScenarios.clock()
            val week = RecordsScenarios.WEEK_START
            val readyStage = RecordsScenarios.generate(RecordsScenario.WEEK_4_OF_3).foundation.stageState
            val provider =
                UserDatabaseProvider(applicationContext) { ctx, _ ->
                    Room.inMemoryDatabaseBuilder(ctx, LearnRunDatabase::class.java).build()
                }
            databases = provider
            val db = provider.open(fixture.foundation.owner)
            db.withTransaction {
                if (summaryMode) {
                    db.stageDao().upsertStage(checkNotNull(readyStage).copy(belongingWeek = week).toEntity())
                }
                fixture.foundation.runs.forEach { run ->
                    db.runDao().upsertAggregate(run.toAggregate())
                }
            }
            val guides = WeeklyRunGuideRepositoryImpl(provider)
            if (summaryMode) {
                guides.merge(fixture.foundation.weeklyRunGuides.single { it.weekStart == week })
            }
            val repository =
                RecordsReadRepositoryImpl(
                    provider,
                    FakeRecordsFeedbackRepository(),
                    Optional.empty(),
                    WeeklySummaryReader(provider, guides, clock, StageDataModule.clockTicker(applicationContext, clock)),
                )
            val pages = repository.pagedList()
            val summaries = repository.observeWeeklySummary()
            var entered by mutableStateOf(false)
            var elapsedMs by mutableStateOf<Long?>(null)
            var startedAt = 0L
            var drawn = false
            setContent {
                LearnRunTheme {
                    // 실기기는 앱이 시스템 바 아래까지 그려서, 위 끝 버튼을 누르면 상태 표시줄이 터치를 가져간다. 시스템 바를 피해 둔다.
                    Column(Modifier.safeDrawingPadding().semantics { testTagsAsResourceId = true }) {
                        if (!entered) {
                            LearnRunPrimaryButton("기록 열기", {
                                startedAt = SystemClock.elapsedRealtimeNanos()
                                entered = true
                            }, Modifier.testTag("records_benchmark_open"))
                        } else if (summaryMode) {
                            // 수집과 cadence projection도 버튼을 누른 뒤 시작한다.
                            val summary by summaries.collectAsStateWithLifecycle(initialValue = null)
                            val items = pages.collectAsLazyPagingItems()
                            Box(
                                Modifier.weight(1f).drawWithContent {
                                    drawContent()
                                    if (!drawn && summary?.runCount?.let { it > 0 } == true &&
                                        summary?.avgDistanceMeters != null && summary?.avgMovingMs != null &&
                                        summary?.weeklyCompleted != null && summary?.weeklyTarget != null
                                    ) {
                                        drawn = true
                                        val measured = (SystemClock.elapsedRealtimeNanos() - startedAt) / 1_000_000
                                        window.decorView.post { elapsedMs = measured }
                                    }
                                },
                            ) {
                                RecordsListScreen(
                                    RecordsListState(
                                        entry =
                                            RecordsEntry(
                                                StageReadiness.READY,
                                                currentStageNumber = readyStage?.currentStageNumber,
                                            ),
                                        header = RecordsHeaderState(summary?.weeklyCompleted, summary?.weeklyTarget),
                                    ),
                                    items,
                                    {},
                                    {},
                                    {},
                                    SummaryState(summary),
                                )
                            }
                            elapsedMs?.let { Text(it.toString(), Modifier.testTag("records_summary_benchmark_ms")) }
                        } else {
                            // 수집은 진입 뒤 시작한다. 준비 과정에서 목록을 미리 읽거나 그리지 않는다.
                            val items = pages.collectAsLazyPagingItems()
                            Box(
                                Modifier.weight(1f).drawWithContent {
                                    drawContent()
                                    if (!drawn && items.itemCount >= 30) {
                                        drawn = true
                                        val measured = (SystemClock.elapsedRealtimeNanos() - startedAt) / 1_000_000
                                        window.decorView.post { elapsedMs = measured }
                                    }
                                },
                            ) {
                                RecordsListScreen(RecordsListState(), items, {}, {}, {})
                            }
                            elapsedMs?.let { Text(it.toString(), Modifier.testTag("records_benchmark_ms")) }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        runBlocking(Dispatchers.IO) { databases?.lock() }
    }
}
