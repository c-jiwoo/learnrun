package com.learnrun.app.tracking

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.app.watch.WatchEntryPoint
import com.learnrun.core.data.watch.WatchLiveDataSource
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.RunPolicyKey
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.simulator.inputs.SwitchingWatchLiveData
import com.learnrun.feature.tracking.engine.RunSessionControllerImpl
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * T080: 006 주입 자리에 005·008·013 실구현이 들어갔는지 실제 앱 Hilt 그래프로 확인한다.
 * 005 시작 요청이 실제 controller로 들어와 run이 생기는 경로는 이 그래프에서 끝까지 돌리고,
 * 준비 화면 ViewModel·StartRun을 거치는 경로는 JVM `StartRunIntegrationTest`가 본다.
 */
@RunWith(AndroidJUnit4::class)
class TrackingWiringTest {
    private val run = TrackingTestGraph(Id(UUID.fromString("00600000-0000-4000-8000-000000000080")))
    private val graph = run.graph
    private var opened = false

    @After
    fun tearDown() =
        runBlocking {
            if (opened) run.close()
        }

    @Test
    fun startButtonAndActivityShareTheRealController() {
        // MainActivity가 005 준비 화면에 넘기는 controller와 RunSessionController 바인딩이 같은 싱글턴이다.
        assertTrue(graph.runSessionController() is RunSessionControllerImpl)
        assertSame(graph.runSessionControllerImpl(), graph.runSessionController())
        // 003 측정·007 인터벌·스테이지 정책이 모두 등록돼 어떤 시작도 NOT_ALLOWED(policy)로 막히지 않는다.
        RunPolicyKey.entries.forEach { assertNotNull("$it 정책", graph.runPolicies()[it.name]) }
    }

    @Test
    fun fatigueSignalsComeFrom008Feed() {
        val feed = graph.fatigueSignalFeed()
        val bound = graph.fatigueSignals()
        assertTrue("008 @FatigueSignals 바인딩이 없다", bound.isPresent)
        assertSame(feed.events, bound.get())
        // 엔진은 Optional을 푼 Flow를 받는다. 비어 있으면 emptyFlow로 바뀌므로 같은 인스턴스여야 한다.
        assertSame(feed.events, graph.engineFatigueSignals())
    }

    @Test
    fun watchLiveDataComesFrom013Source() {
        val bound = graph.engineWatchLiveData()
        assertTrue("013 WatchLiveData 바인딩이 없다", bound.isPresent)
        val source =
            EntryPointAccessors
                .fromApplication(run.context, WatchEntryPoint::class.java)
                .watchLiveDataSource()
        // debug는 015 시뮬레이터 전환형이 013 구현을 감싼다. release 바인딩은 013 구현 그대로다.
        val live = bound.get()
        val real = if (live is SwitchingWatchLiveData) live.realForTest() else live
        assertTrue("013 구현이 아니다: $real", real is WatchLiveDataSource)
        assertSame(source, real)
        assertTrue("013 워치 시작 확인 바인딩이 없다", graph.engineWatchStarter().isPresent)
    }

    @Test(timeout = 90_000)
    fun prerunStartRequestCreatesRunThroughRealController() =
        runBlocking {
            run.open()
            opened = true
            val request = run.stageStartRequest()
            assertEquals(RunPolicyKey.STAGE, request.policy)

            val runId = run.startStageRun()

            val snapshot = run.awaitSnapshot { it.runId == runId && it.state == RunSessionState.RUNNING }
            assertEquals(RunKind.MAINTENANCE, snapshot.kind)
            val saved = run.saved(runId)
            assertNotNull("run이 Room에 없다", saved)
            assertTrue(saved!!.inProgress)
            assertEquals(RunKind.MAINTENANCE, saved.kind)
            assertEquals(PhonePosition.HAND, saved.phonePosition)
            assertEquals(request.start.checkIn?.fatigue, saved.checkIn?.fatigue)
        }

    private fun SwitchingWatchLiveData.realForTest(): Any? =
        SwitchingWatchLiveData::class.java
            .getDeclaredField("real")
            .apply { isAccessible = true }
            .get(this)
}
