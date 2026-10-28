package com.learnrun.app.tracking

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.learnrun.core.domain.assessment.AssessmentPhrases
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.TrackingPhrases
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * T081 에뮬레이터 보강 검증. 실제 앱 그래프·FGS·Room으로 돌린다.
 * - Doze: 실제 FusedLocation에 GPS test provider로 1초마다 위치를 넣고 `deviceidle force-idle` 동안 점 간격을 잰다.
 *   시간은 instrumentation 인자 `dozeMinutes`(기본 10)로 바꿀 수 있다. 결과는 logcat `RunTrackingEdgeCase`에 남긴다.
 * - 배터리: `dumpsys battery set level`로 실제 배터리 브로드캐스트를 내려 안내가 한 번만 나오는지 본다.
 * - 케이던스: 이 에뮬레이터에는 걸음 센서가 없어 동작 권한과 관계없이 케이던스를 못 잰다. 시작 안내가 한 번이고
 *   일시정지·재개 뒤 다시 나오지 않는지 본다. 권한만 없는 경우는 JVM `RunEngineCadenceTest`가 본다.
 * - 측정 안전 상한: 측정 계획의 안전 상한을 1분으로 줄여 확인 없이 SAFETY_LIMIT로 끝나는지 본다.
 */
@RunWith(AndroidJUnit4::class)
class RunTrackingEdgeCaseTest {
    private val run = TrackingTestGraph(Id(UUID.fromString("00600000-0000-4000-8000-000000000081")))
    private val feeder = CoroutineScope(Dispatchers.IO)
    private var feeding: Job? = null

    @After
    fun tearDown() =
        runBlocking<Unit> {
            feeding?.cancelAndJoin()
            run.shell("dumpsys deviceidle unforce")
            run.shell("dumpsys battery reset")
            run.shell("input keyevent KEYCODE_WAKEUP")
            run.close()
        }

    @Test
    fun deepIdleKeepsOneSecondLocationPoints() =
        runBlocking<Unit> {
            run.open(simulated = false)
            run.startMockGps()
            feedMockGps()
            val runId = run.startStageRun()
            withTimeout(60_000) { run.awaitSnapshot { it.runId == runId && it.distanceMeters > 10 } }

            run.shell("dumpsys battery unplug")
            run.shell("input keyevent KEYCODE_SLEEP")
            val forced = run.shell("dumpsys deviceidle force-idle")
            Log.i(TAG, "force-idle: ${forced.trim()}")
            val idleFrom = System.currentTimeMillis()
            delay(dozeMs())
            val idleTo = System.currentTimeMillis()
            val state = run.shell("dumpsys deviceidle get deep").trim()
            run.shell("dumpsys deviceidle unforce")

            val saved = finishAndLoad(runId)
            val points =
                saved.tracking.routePoints
                    .map { it.at.toEpochMilli() }
                    .filter { it in idleFrom..idleTo }
            val gaps = points.zipWithNext { a, b -> b - a }
            val maxGap = gaps.maxOrNull() ?: Long.MAX_VALUE
            points.zipWithNext().filter { (a, b) -> b - a > MAX_POINT_GAP_MS }.forEach { (a, b) ->
                Log.i(TAG, "gap ${b - a}ms at +${(a - idleFrom) / 1_000}s")
            }
            Log.i(TAG, "deep=$state idle=${idleTo - idleFrom}ms points=${points.size} maxGap=${maxGap}ms")
            assertEquals("force-idle 동안 deep idle이어야 한다", "IDLE", state)
            assertTrue("idle 중 점 ${points.size}개", points.size >= (idleTo - idleFrom) / 1_000 * 9 / 10)
            assertTrue("idle 중 최대 점 간격 ${maxGap}ms", maxGap <= MAX_POINT_GAP_MS)
        }

    @Test
    fun batteryBelow15PercentIsAnnouncedOnce() =
        runBlocking<Unit> {
            run.open(simulated = false)
            run.startMockGps()
            feedMockGps()
            val runId = run.startStageRun()
            run.awaitSnapshot { it.runId == runId && it.distanceMeters > 0 }

            run.shell("dumpsys battery unplug")
            listOf(14, 13, 9).forEach { level ->
                run.shell("dumpsys battery set level $level")
                delay(6_000)
            }

            val saved = finishAndLoad(runId)
            assertEquals(1, saved.spoken(TrackingPhrases.BATTERY_LOW))
        }

    @Test
    fun missingCadenceIsAnnouncedOnceAtStart() =
        runBlocking<Unit> {
            run.open(motionPermission = false)
            run.showApp()
            val runId = run.startStageRun()
            feedSimulated()
            val snapshot = run.awaitSnapshot { it.runId == runId && it.distanceMeters > 0 }
            assertTrue(snapshot.cadenceUnavailable)
            delay(5_000)
            run.graph.runSessionController().pause()
            delay(2_000)
            run.graph.runSessionController().resume()
            delay(5_000)

            val saved = finishAndLoad(runId)
            assertEquals(1, saved.spoken(TrackingPhrases.CADENCE_UNAVAILABLE))
            assertFalse(saved.tracking.cadenceValid ?: false)
        }

    @Test(timeout = 180_000)
    fun assessmentSafetyLimitFinishesWithoutConfirmation() =
        runBlocking<Unit> {
            run.open()
            val runId = run.start(run.assessmentStartRequest(safetyLimitMs = 60_000))
            feedSimulated()

            // 사용자가 아무것도 누르지 않아도 1분 뒤 스스로 끝난다.
            val saved =
                withTimeout(120_000) {
                    run.graph
                        .runs()
                        .observe(runId)
                        .filterNotNull()
                        .first { !it.inProgress }
                }
            Log.i(TAG, "safety limit voice=${saved.spoken(AssessmentPhrases.SAFETY_LIMIT)} elapsed=${saved.tracking.elapsedMs}")
            assertEquals(TrackingEndReason.SAFETY_LIMIT, saved.tracking.trackingEndReason)
            assertTrue(saved.tracking.elapsedMs in 60_000L..65_000L)
        }

    // 테스트 쪽 공급이 밀렸는지도 남겨 앱 쪽 간격과 구분한다.
    private fun feedMockGps() {
        feeding =
            feeder.launch {
                var index = 0
                var last = System.currentTimeMillis()
                while (isActive) {
                    run.pushMockGps(run.movingFix(index++))
                    val now = System.currentTimeMillis()
                    if (now - last > MAX_POINT_GAP_MS) Log.i(TAG, "feed lag ${now - last}ms")
                    last = now
                    delay(1_000)
                }
            }
    }

    private suspend fun feedSimulated() {
        run.awaitLocationSubscriber()
        feeding =
            feeder.launch {
                var index = 0
                while (isActive) {
                    run.location.emit(run.movingFix(index++))
                    delay(1_000)
                }
            }
    }

    private suspend fun finishAndLoad(runId: RunId): RunRecord {
        run.graph.runSessionController().finish(FinishReason.USER)
        return withTimeout(30_000) {
            run.graph
                .runs()
                .observe(runId)
                .filterNotNull()
                .first { !it.inProgress }
        }
    }

    private fun RunRecord.spoken(phraseKey: String): Int = tracking.voiceLogs.count { it.phraseKey == phraseKey }

    private fun dozeMs(): Long = (InstrumentationRegistry.getArguments().getString("dozeMinutes")?.toLongOrNull() ?: 10L) * 60_000

    private companion object {
        const val TAG = "RunTrackingEdgeCase"

        // 1초 요청에 FusedLocation 전달 지연을 더한 허용치.
        const val MAX_POINT_GAP_MS = 2_000L
    }
}
