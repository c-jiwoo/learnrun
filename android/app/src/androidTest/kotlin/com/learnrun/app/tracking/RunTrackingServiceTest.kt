package com.learnrun.app.tracking

import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.learnrun.app.MainActivity
import com.learnrun.core.data.auth.StoredTokens
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.feature.tracking.service.RunNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import com.learnrun.feature.tracking.R as TrackingR

/**
 * T049 위치 FGS 계측 테스트. 실제 앱 Hilt 그래프·RunTrackingService·Room·알림으로 돌린다.
 * 위치는 debug 015 입력 전환 지점에 GPX 대신 [ReplayStream.LONG_RUN_6H] 재생 점을 1초마다 넣는다. 위치 끔만 실제 FusedLocation을 쓴다.
 * 화면 끔 시간은 instrumentation 인자 `screenOffMinutes`(기본 10)로 바꾼다.
 *
 * 프로세스를 죽여야 하는 복구 시나리오는 두 단계로 나눈다. 같은 프로세스의 instrumentation도 같이 죽기 때문이다.
 * `recoveryScenario`가 없으면 건너뛰므로 `connectedFakeDebugAndroidTest` 전체 실행에는 끼지 않는다. 호스트에서 차례로 돌린다.
 * ```
 * T=com.learnrun.fake.test/androidx.test.runner.AndroidJUnitRunner
 * C=com.learnrun.app.tracking.RunTrackingServiceTest
 * for s in stage assessment15 assessment35 revoke; do
 *   adb shell am instrument -w -e class $C#killDuringRun -e recoveryScenario $s $T      # 마지막에 프로세스가 죽는다
 *   adb shell am instrument -w -e class $C#recoverAfterKill -e recoveryScenario $s $T
 * done
 * ```
 * - stage: `am force-stop` 뒤 이어 달리기 질문이 같은 runId로 나오고 잃은 기록이 10초 이내다. 이어 가면 APP_GAP 구간이 남는다.
 * - assessment15·assessment35: 측정 중 죽고 15초·35초 뒤 다시 연다. 상한(20초) 안이면 묻고, 넘으면 묻지 않고 APP_EXIT로 닫는다.
 * - revoke: 달리는 중 위치 권한을 회수하면(프로세스가 죽는다) 다시 열 때 PERMISSION_REVOKED로 닫는다.
 */
@RunWith(AndroidJUnit4::class)
class RunTrackingServiceTest {
    private val run = TrackingTestGraph(Id(UUID.fromString("00600000-0000-4000-8000-000000000049")))
    private val feeder = CoroutineScope(Dispatchers.IO)
    private var feeding: Job? = null

    @Volatile private var emitted = 0
    private val marker = File(run.context.filesDir, "t049-recovery.txt")
    private val notifications = run.context.getSystemService(NotificationManager::class.java)

    @After
    fun tearDown() =
        runBlocking<Unit> {
            feeding?.cancelAndJoin()
            run.shell("input keyevent KEYCODE_WAKEUP")
            run.shell("cmd location set-location-enabled true")
            // 1단계는 프로세스가 죽어 여기 오지 않는다. 2단계는 끝난 뒤 정리한다.
            run.close()
        }

    @Test
    fun screenOffKeepsNotificationAndContinuousRecord() =
        runBlocking<Unit> {
            run.open()
            val runId = run.startStageRun()
            replay()
            run.awaitSnapshot { it.runId == runId && it.distanceMeters > 0 }

            run.shell("input keyevent KEYCODE_SLEEP")
            val minutes = InstrumentationRegistry.getArguments().getString("screenOffMinutes")?.toLongOrNull() ?: 10L
            val from = System.currentTimeMillis()
            var missing = 0
            repeat((minutes * 6).toInt()) {
                delay(10_000)
                if (runNotification() == null) missing += 1
            }
            val to = System.currentTimeMillis()
            run.shell("input keyevent KEYCODE_WAKEUP")
            assertEquals(
                RunSessionState.RUNNING,
                run.graph
                    .runSessionReader()
                    .snapshot.value
                    ?.state,
            )

            val saved = finishAndLoad(runId)
            val points =
                saved.tracking.routePoints
                    .map { it.at.toEpochMilli() }
                    .filter { it in from..to }
            val maxGap = points.zipWithNext { a, b -> b - a }.maxOrNull() ?: Long.MAX_VALUE
            Log.i(TAG, "screenOff=${to - from}ms points=${points.size} maxGap=${maxGap}ms missingNotification=$missing")
            assertEquals("화면 끈 동안 알림이 사라진 횟수", 0, missing)
            assertTrue("점 ${points.size}개", points.size >= (to - from) / 1_000 * 9 / 10)
            assertTrue("최대 점 간격 ${maxGap}ms", maxGap <= 2_000)
            assertEquals(TrackingEndReason.USER, saved.tracking.trackingEndReason)
        }

    @Test
    fun notificationPauseAndResumeActions() =
        runBlocking<Unit> {
            run.open()
            val runId = run.startStageRun()
            replay()
            run.awaitSnapshot { it.runId == runId && it.distanceMeters > 0 }

            action(TrackingR.string.tracking_action_pause).send()
            run.awaitSnapshot { it.state == RunSessionState.PAUSED }
            // 알림이 일시정지 상태로 바뀌어 재개 action을 보여 준다.
            withTimeout(10_000) { while (actionOrNull(TrackingR.string.tracking_action_resume) == null) delay(200) }

            action(TrackingR.string.tracking_action_resume).send()
            run.awaitSnapshot { it.state == RunSessionState.RUNNING }

            val saved = finishAndLoad(runId)
            assertEquals(1, saved.tracking.pauses.size)
        }

    @Test
    fun notificationFinishActionOpensRunScreenWithoutFinishing() =
        runBlocking<Unit> {
            run.open()
            // 로그인 세션이 없으면 MainActivity가 계정 DB를 잠근다. 같은 계정 토큰을 넣어 둔다.
            run.graph.tokenStore().save(StoredTokens("t049-access", "t049-refresh", run.profile.userId, null))
            // 화면 없는 테스트 프로세스가 알림 PendingIntent로 Activity를 열 수 있게 한다(백그라운드 Activity 시작 예외).
            run.shell("appops set ${run.context.packageName} SYSTEM_ALERT_WINDOW allow")
            val runId = run.startStageRun()
            replay()
            run.awaitSnapshot { it.runId == runId && it.distanceMeters > 0 }

            action(TrackingR.string.tracking_action_finish).send()
            val opened =
                withTimeout(15_000) {
                    var activity: Activity? = null
                    while (activity == null) {
                        delay(200)
                        InstrumentationRegistry.getInstrumentation().runOnMainSync {
                            activity =
                                ActivityLifecycleMonitorRegistry
                                    .getInstance()
                                    .getActivitiesInStage(Stage.RESUMED)
                                    .firstOrNull()
                        }
                    }
                    activity!!
                }
            assertTrue("달리기 화면을 여는 Activity가 아니다: $opened", opened is MainActivity)
            delay(5_000)

            // 종료 action은 화면만 연다. 종료 확인은 달리기 화면에서 받는다.
            val snapshot =
                run.graph
                    .runSessionReader()
                    .snapshot.value
            assertNotNull(snapshot)
            assertEquals(RunSessionState.RUNNING, snapshot!!.state)
            assertTrue(run.saved(runId)!!.inProgress)
            run.shell("appops set ${run.context.packageName} SYSTEM_ALERT_WINDOW default")
        }

    @Test
    fun locationOffFinishesWithLocationOffReason() =
        runBlocking<Unit> {
            run.open(simulated = false)
            run.startMockGps()
            feeding =
                feeder.launch {
                    var index = 0
                    while (isActive) {
                        runCatching { run.pushMockGps(run.movingFix(index++)) }
                        delay(1_000)
                    }
                }
            val runId = run.startStageRun()
            run.awaitSnapshot { it.runId == runId && it.distanceMeters > 0 }

            run.shell("cmd location set-location-enabled false")
            val saved = awaitClosed(runId, 60_000)
            assertEquals(TrackingEndReason.LOCATION_OFF, saved.tracking.trackingEndReason)
        }

    @Test
    fun killDuringRun() =
        runBlocking<Unit> {
            val scenario = scenario()
            run.open()
            val runId =
                if (scenario.startsWith("assessment")) {
                    run.start(run.assessmentStartRequest(safetyLimitMs = 30 * 60_000L))
                } else {
                    run.startStageRun()
                }
            replay()
            run.awaitSnapshot { it.runId == runId && it.distanceMeters > 0 }
            delay(25_000)
            // 중간 저장(10초 주기)이 막 끝난 직후에 죽여 공백을 마지막 저장부터 잰다.
            val saved =
                run
                    .saved(runId)!!
                    .tracking.routePoints.size
            withTimeout(15_000) {
                while (run
                        .saved(runId)!!
                        .tracking.routePoints.size == saved
                ) {
                    delay(100)
                }
            }
            val snapshot =
                run.graph
                    .runSessionReader()
                    .snapshot.value!!
            marker.writeText("$runId ${snapshot.elapsedMs} ${SystemClock.elapsedRealtime()} $emitted")
            Log.i(TAG, "kill $scenario runId=$runId elapsed=${snapshot.elapsedMs}")
            val pkg = run.context.packageName
            if (scenario == "revoke") {
                // 권한을 하나 회수할 때마다 프로세스가 죽으므로 정밀·대략 위치를 한 명령으로 함께 회수한다.
                run.shell("pm reset-permissions -p $pkg")
            } else {
                run.shell("am force-stop $pkg")
            }
            delay(30_000)
            error("프로세스가 죽지 않았다")
        }

    @Test
    fun recoverAfterKill() =
        runBlocking<Unit> {
            val scenario = scenario()
            val (id, killedElapsed, killedAt, fed) = marker.readText().trim().split(" ")
            val runId = Id(UUID.fromString(id))
            val gapMs =
                when (scenario) {
                    "assessment15" -> 15_000L
                    "assessment35" -> 35_000L
                    else -> 0L
                }
            delay((killedAt.toLong() + gapMs - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            run.reopen()
            val controller = run.graph.runSessionControllerImpl()
            controller.checkRecovery()
            val prompt = controller.observeRecovery().first()
            Log.i(TAG, "recover $scenario prompt=$prompt")

            when (scenario) {
                "assessment35" -> {
                    assertNull(prompt)
                    assertEquals(TrackingEndReason.APP_EXIT, awaitClosed(runId, 10_000).tracking.trackingEndReason)
                }

                "revoke" -> {
                    assertNull(prompt)
                    assertEquals(TrackingEndReason.PERMISSION_REVOKED, awaitClosed(runId, 10_000).tracking.trackingEndReason)
                    // 회수한 권한은 tearDown 뒤 다음 테스트가 open에서 다시 준다.
                }

                else -> {
                    assertNotNull("이어 달리기 질문이 없다", prompt)
                    assertEquals(runId, prompt!!.runId)
                    // 잃은 기록은 마지막 중간 저장 뒤 프로세스가 죽기 전까지다.
                    assertTrue("잃은 기록 ${killedElapsed.toLong() - prompt.elapsedMs}ms", killedElapsed.toLong() - prompt.elapsedMs <= 10_000)
                    assertTrue(controller.recover(RecoveryDecision.RESUME) is DomainResult.Success)
                    replay(from = fed.toInt())
                    val resumed = run.awaitSnapshot { it.runId == runId && it.state == RunSessionState.RUNNING }
                    assertTrue(resumed.elapsedMs >= prompt.elapsedMs)
                    val saved = finishAndLoad(runId)
                    assertTrue(saved.tracking.segments.any { it.kind == TrackSegmentKind.APP_GAP })
                }
            }
            marker.delete()
            Unit
        }

    // 재생 점의 시각을 지금 elapsedRealtime으로 바꿔 1초마다 넣는다. 다시 연 뒤에는 [from]번째 점부터 이어 간다.
    private suspend fun replay(from: Int = 0) {
        run.awaitLocationSubscriber()
        feeding?.cancelAndJoin()
        emitted = from
        feeding =
            feeder.launch {
                TrackReplaySource.load(ReplayStream.LONG_RUN_6H).fixes.drop(from).forEach { fix ->
                    if (!isActive) return@launch
                    run.location.emit(fix.copy(elapsedRealtimeNanos = run.monotonic.elapsedRealtimeNanos()))
                    emitted += 1
                    delay(1_000)
                }
            }
    }

    private fun runNotification(): Notification? =
        notifications.activeNotifications
            .firstOrNull {
                it.id == RunNotification.NOTIFICATION_ID
            }?.notification

    private fun actionOrNull(title: Int) =
        runNotification()?.actions?.firstOrNull { it.title.toString() == run.context.getString(title) }?.actionIntent

    private fun action(title: Int) = checkNotNull(actionOrNull(title)) { "알림에 '${run.context.getString(title)}' action이 없다" }

    private suspend fun finishAndLoad(runId: RunId): RunRecord {
        feeding?.cancelAndJoin()
        run.graph.runSessionController().finish(FinishReason.USER)
        return awaitClosed(runId, 30_000)
    }

    private suspend fun awaitClosed(
        runId: RunId,
        timeoutMs: Long,
    ): RunRecord =
        withTimeout(timeoutMs) {
            run.graph
                .runs()
                .observe(runId)
                .filterNotNull()
                .first { !it.inProgress }
        }

    private fun scenario(): String {
        val scenario = InstrumentationRegistry.getArguments().getString("recoveryScenario")
        assumeTrue("호스트가 recoveryScenario를 줄 때만 돈다", scenario != null)
        return scenario!!
    }

    private companion object {
        const val TAG = "RunTrackingServiceTest"
    }
}
