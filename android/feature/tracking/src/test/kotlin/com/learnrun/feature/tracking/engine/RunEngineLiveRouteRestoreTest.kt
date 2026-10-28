package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.tracking.LiveRoute
import com.learnrun.core.domain.tracking.LiveRouteGapKind
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.StageRunPolicy
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.tracking.ReplayClock
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackReplaySource.Leg
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

// 017 T010: 앱이 꺼졌다 이어 달리면 중간 저장한 기록으로 지도 경로를 다시 만든다(data-model 5절). 새 저장 형식은 없다.
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineLiveRouteRestoreTest {
    private val track = TrackReplaySource.legs(ReplayStream.TRACK_400M_5LAPS, listOf(Leg(600, 2.5, 0.0)))
    private val request = TrackingStarts.maintenance25Min()
    private val clock = ReplayClock()
    private val runs = InMemoryRunRepository(Id(UUID.fromString("11111111-1111-4111-8111-000000000017")), clock, SeededIdGenerator(17))
    private val store = FakeRunSessionStore(runs)
    private val policies: Map<String, RunPolicy> = mapOf("STAGE" to StageRunPolicy, "ASSESSMENT" to RecordingPolicy())

    /** 460초(약 1.15km) 달리다 프로세스가 죽고 5초 뒤 다시 열어 이어 간다. */
    private suspend fun crashAndResume(scope: CoroutineScope): Triple<LiveRoute, RunRecovery.Plan.Ask, EngineHarness> {
        runs.start(request)
        val first = EngineHarness(request, scope, clock = clock, store = store)
        first.engine.begin()
        first.replay(track, toSecond = 460)
        val before = first.holder.liveRoute.value!!
        clock.advanceMs(5_000)
        val permissions =
            FakePermissionStateProvider(
                clock,
                FakePermissionStateProvider.deniedState(clock).copy(location = LocationPermission.WHILE_IN_USE),
            )
        val plan =
            RunRecovery(store, runs, permissions, policies, clock, clock, TrackingRuleConfig.DEFAULT).assess() as RunRecovery.Plan.Ask
        val resumed = EngineHarness(request, scope, session = plan.session, restored = plan.record.tracking, clock = clock, store = store)
        resumed.engine.resumeAfterGap(plan.gapMs)
        return Triple(before, plan, resumed)
    }

    @Test
    fun `저장한 점·1km 표시·APP_GAP을 복원하고 복원 전 점은 기본 색이며 새 점은 이어 붙는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val (before, plan, resumed) = crashAndResume(backgroundScope)

            val restored = resumed.holder.liveRoute.value!!
            val saved = plan.record.tracking.routePoints
            assertEquals(saved.size, restored.points.size)
            assertEquals(saved.map { it.latitude }, restored.points.map { it.latitude })
            assertTrue(restored.points.all { it.paceState == null && it.policyTag == null })
            assertEquals(LiveRouteGapKind.APP_GAP, restored.gaps.last().kind)
            val km = restored.kilometers.single()
            assertEquals(1, km.kilometer)
            assertEquals(before.kilometers.single().paceSecPerKm!!, km.paceSecPerKm!!, 1e-9)
            assertEquals(
                before.kilometers
                    .single()
                    .point.atEpochMs,
                km.point.atEpochMs,
            )

            val next = track.fixes.toList()[470]
            resumed.engine.onLocation(next.copy(elapsedRealtimeNanos = clock.elapsedRealtimeNanos()))
            assertEquals(
                saved.size + 1,
                resumed.holder.liveRoute.value!!
                    .points.size,
            )
        }

    @Test
    fun `다시 돌린 거리가 모자라 지점을 못 찾으면 그 km 표시는 만들지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val (_, plan, _) = crashAndResume(backgroundScope)
            val tracking = plan.record.tracking
            // 저장 구간이 실제 거리보다 하나 많은 기록. 두 번째 km 지점은 경로에서 찾을 수 없다.
            val extra = tracking.copy(splits = tracking.splits + tracking.splits.last().copy(index = tracking.splits.size))
            val points = LiveRouteRestore.points(extra.routePoints, TrackingRuleConfig.DEFAULT)

            val kilometers = LiveRouteRestore.kilometers(extra, points, TrackingRuleConfig.DEFAULT)

            assertEquals(listOf(1), kilometers.map { it.kilometer })
        }
}
