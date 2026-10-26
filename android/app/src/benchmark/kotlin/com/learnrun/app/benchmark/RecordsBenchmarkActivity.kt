package com.learnrun.app.benchmark

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.lifecycle.lifecycleScope
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.room.Room
import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.records.RecordsReadRepositoryImpl
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.fixtures.records.FakeRecordsFeedbackRepository
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.records.list.RecordsListScreen
import com.learnrun.feature.records.list.RecordsListState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Optional

/** T023 전용 진입점. 실제 Room/Paging/화면을 쓰며 서버·사용자 DB에는 접근하지 않는다. */
class RecordsBenchmarkActivity : ComponentActivity() {
    private var databases: UserDatabaseProvider? = null

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val fixture = RecordsScenarios.generate(RecordsScenario.LIST_500)
            check(fixture.foundation.runs.size == 500)
            val provider =
                UserDatabaseProvider(applicationContext) { ctx, _ ->
                    Room.inMemoryDatabaseBuilder(ctx, LearnRunDatabase::class.java).build()
                }
            databases = provider
            val db = provider.open(fixture.foundation.owner)
            db.withTransaction {
                fixture.foundation.runs.forEach { db.runDao().upsertAggregate(it.toAggregate()) }
            }
            val pages = RecordsReadRepositoryImpl(provider, FakeRecordsFeedbackRepository(), Optional.empty()).pagedList()
            var entered by mutableStateOf(false)
            var elapsedMs by mutableStateOf<Long?>(null)
            var startedAt = 0L
            var drawn = false
            setContent {
                LearnRunTheme {
                    Column(Modifier.semantics { testTagsAsResourceId = true }) {
                        if (!entered) {
                            LearnRunPrimaryButton("기록 열기", {
                                startedAt = SystemClock.elapsedRealtimeNanos()
                                entered = true
                            }, Modifier.testTag("records_benchmark_open"))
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
