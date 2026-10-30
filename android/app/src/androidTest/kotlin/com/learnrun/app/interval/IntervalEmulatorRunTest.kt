package com.learnrun.app.interval

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.learnrun.app.tracking.TrackingTestGraph
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.interval.ExcludedReason
import com.learnrun.core.domain.interval.IntervalPhrases
import com.learnrun.core.domain.interval.IntervalPlan
import com.learnrun.core.domain.interval.IntervalPlanInput
import com.learnrun.core.domain.interval.IntervalPlanner
import com.learnrun.core.domain.interval.IntervalSegmentPlan
import com.learnrun.core.domain.interval.IntervalView
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.simulator.inputs.SwitchableTrackingInputs
import com.learnrun.core.simulator.scenario.ScenarioClock
import com.learnrun.core.simulator.time.VirtualTimeline
import com.learnrun.feature.prerun.usecase.PreRunStartRequestFactory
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
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Properties
import java.util.UUID

/**
 * 007 T040 에뮬레이터 검증. 실제 앱 Hilt 그래프·RunTrackingService(FGS)·Room·TTS 음성 큐·IntervalPolicy로 26분 인터벌을 화면 끈 채 돌린다.
 *
 * 26분을 실제로 기다리지 않도록 debug 빌드의 015 입력 전환 지점(`SwitchableTrackingInputs`)에 015 [VirtualTimeline]의 시계·단조 시계·대기를 넣는다.
 * 엔진 1초 tick·`wakeAtMovingMs` 예약 tick·음성 큐 모으기 대기가 모두 가상 시간을 따른다. 테스트가 가상 1초씩 진행하고 tick이 끝나기를
 * 기다린 뒤 실제 [realMsPerSecond](기본 100ms, instrumentation 인자 `realMsPerSecond`)만큼 쉰다. 그래서 26분이 3~4분에 끝난다.
 * TTS 발화만 실제 시간이 걸려 안내 시작 시각(`voiceLogs.at`)이 전환보다 가상 수십 초 늦을 수 있다. 전환 안내는 만료가 없어 개수는 그대로다.
 * 발화 시각 차이는 실기기 T041이 잰다.
 * 006 voice-guidance 계약상 voiceLogs에는 TTS가 실제로 재생을 시작한 `Spoken`만 남는다. 그래서 기기에 한국어 TTS 음성이 있어야 한다.
 * 오프라인 한국어 음성이 없고 네트워크도 없는 에뮬레이터는 Google TTS 합성이 실패해 0회가 되므로, 시작 직후 한 문장을 말해 보고,
 * 안 되면 TTS 단언만 둔 `fullIntervalWithScreenOffLogsTransitions`를 원인 메시지와 함께 건너뛴다. 나머지 단언은 `fullIntervalWithScreenOffCompletes`가 본다.
 *
 * 위치는 GPX 대신 006 재생 fixture([TrackReplaySource.legs])로 계획 구간마다 페이스를 바꾼 1Hz 점을 만들고 가상 시각을 찍어 넣는다.
 * 워밍업·쿨다운은 스테이지 범위 가운데, 빠른 구간은 빠른 목표 가운데, 회복은 스테이지 범위 느린 쪽보다 60초/km 느리게 달린다.
 *
 * 화면은 006 run-session 계약 1.3.0을 따른다. 인터벌이면 구간 카드(`policySlot`)가 남은 시간 카드 자리를 대신하고 그 값은 snapshot의
 * [IntervalView]다. 화면을 끈 채 돌리므로 카드를 그리지 않고 카드가 읽는 값(구간·남은 시간·n/N)과 페이스 카드의 `targetPace`를 본다.
 * 카드 배치 자체는 JVM `IntervalRunSlotTest`가 본다.
 *
 * 강제 종료 복구는 006 T049(`RunTrackingServiceTest`)처럼 두 단계로 나눈다. 같은 프로세스의 instrumentation도 같이 죽기 때문이다.
 * 인자 `intervalRecovery`가 없으면 건너뛰므로 gradle 전체 실행에는 끼지 않는다. 호스트에서 차례로 돌린다.
 * ```
 * T=com.learnrun.fake.test/androidx.test.runner.AndroidJUnitRunner
 * C=com.learnrun.app.interval.IntervalEmulatorRunTest
 * adb shell am instrument -w -e class $C#killDuringFastSegment -e intervalRecovery true $T   # 의도대로 프로세스가 죽는다
 * adb shell am instrument -w -e class $C#resumeAfterKill -e intervalRecovery true $T
 * ```
 * 1단계는 일부러 앱 프로세스를 죽이므로 `INSTRUMENTATION_RESULT: shortMsg=Process crashed.`로 끝나는 것이 정상이다(실패가 아니다).
 * logcat `IntervalEmulatorRun`의 `kill runId=...` 줄이 있으면 1단계가 끝난 것이고, 성패는 2단계 `OK (1 test)`로 본다.
 * 1단계는 빠른 구간 2 가운데의 중간 저장 직후 5초를 더 달리고 `am force-stop`으로 죽인다. 2단계는 같은 가상 시계 원점에서
 * 죽은 시각 + [GAP_SECONDS]초로 시계를 두고 006 복구(`checkRecovery` → RESUME)로 이어 간 뒤 계획 끝까지 달린다.
 *
 * 코드에서 정리한 재개·APP_GAP 규칙(006 `RunRecovery`·`RunEngine.resumeAfterGap`, 007 `IntervalPolicy`·`SegmentJudge`).
 * - 재개 위치는 죽은 시점이 아니라 마지막 중간 저장(10초 주기)이다. 엔진 이동 시간과 `run_sessions.policyState`(구간 위치·남은 시간)를
 *   그 저장 값으로 되돌리므로 같은 구간·같은 남은 시간에서 이어 간다. 저장 뒤 죽기 전까지 달린 몇 초(여기선 5초)는 기록에서 빠지고 공백이 된다.
 *   그 사이 구간이 바뀌었으면 이전 구간으로 돌아가 전환 안내를 다시 한다.
 * - 공백은 마지막 저장부터 다시 연 때까지이고(같은 boot면 elapsedRealtime 차이) `TrackSegment(APP_GAP)`으로 남는다. 경과 시간에는 들어가고
 *   이동 시간·거리에는 들어가지 않는다.
 * - 구간 타이머는 이동 시간으로 가므로 공백 동안 남은 시간이 줄지 않는다. 공백에 걸친 구간은 벽시계로 계획 길이 + 공백만큼 길어지고,
 *   판정은 APP_GAP 초를 뺀 이동 초(계획 길이)로 한다. 그래서 그 구간은 제외되지 않는다(`excluded=false`).
 * - `excludedReason=APP_GAP`은 구간의 이동 초가 0일 때(구간 전체가 공백)만 붙는다. 구간은 이동 시간이 계획 길이에 닿아야 끝나므로
 *   지금 코드로는 끝난 구간이 공백만으로 채워질 수 없다. 이 테스트는 공백에 걸친 구간이 제외되지 않고, 어느 구간에도 APP_GAP 제외가 없음을 본다.
 */
@RunWith(AndroidJUnit4::class)
class IntervalEmulatorRunTest {
    private val run = TrackingTestGraph(Id(UUID.fromString("00700000-0000-4000-8000-000000000040")))
    private val pumpScope = CoroutineScope(Dispatchers.Default)
    private var pump: Job? = null
    private var virtual: VirtualRun? = null
    private var ttsSpeaks: Boolean? = null
    private val marker = File(run.context.filesDir, "t040-recovery.properties")
    private val realMsPerSecond =
        InstrumentationRegistry.getArguments().getString("realMsPerSecond")?.toLongOrNull() ?: DEFAULT_REAL_MS_PER_SECOND

    @After
    fun tearDown() =
        runBlocking<Unit> {
            // 끝나지 않은 run을 닫는 동안에도 가상 시간이 가야 종료 전 음성 대기가 풀린다.
            virtual?.let { if (pump?.isActive != true) pump = it.pumpAsync(until = null) }
            run.shell("input keyevent KEYCODE_WAKEUP")
            // 1단계(killDuringFastSegment)는 프로세스가 죽어 여기 오지 않는다.
            run.close()
            pump?.cancelAndJoin()
        }

    // ---------- 26분 전체 ----------

    /** TTS와 무관한 부분. 한국어 TTS가 없는 에뮬레이터에서도 돌고 결과가 드러난다. */
    @Test
    fun fullIntervalWithScreenOffCompletes() =
        runBlocking<Unit> {
            val full = runFullInterval()
            val plan = full.plan

            // 계약 1.3.0: 인터벌이면 구간 카드가 남은 시간 카드 자리다. 빠른 구간 1 가운데에서 카드 값과 페이스 카드 목표를 본다.
            val card = full.fastProbe.policyView as IntervalView
            assertEquals(FAST_1, card.segmentIndex)
            assertEquals(SegmentKind.FAST, card.kind)
            assertEquals(1, card.index)
            assertEquals(plan.repetitions, card.total)
            assertTrue("남은 시간 ${card.remainingMs}", card.remainingMs in 1..plan.segments[FAST_1].plannedMs)
            assertEquals(plan.segments[FAST_1].targetPace, full.fastProbe.targetPace)

            // (1) 계획 끝까지 진행하고 완료로 저장.
            val tracking = full.saved.tracking
            val intervals = requireNotNull(tracking.intervals)
            val summary = requireNotNull(tracking.intervalSummary)
            assertEquals(RunKind.INTERVAL, full.saved.kind)
            assertEquals(TrackingEndReason.USER, tracking.trackingEndReason)
            assertEquals(plan.segments.size, intervals.size)
            intervals.forEach { assertNotNull("구간 ${it.index} 시작", it.startedAt) }
            assertEquals(true, summary.completed)
            assertEquals(true, tracking.completed)
            assertEquals(summary.plannedWorkSegments, summary.finishedWorkSegments)
            assertTrue("화면 끈 동안 위치 ${tracking.routePoints.size}점", tracking.routePoints.size >= full.endSecond * 9 / 10)
        }

    /**
     * TTS에 기대는 부분. 006 계약상 voiceLogs에는 실제로 재생을 시작한 Spoken만 남아서, 기기에서 한국어 TTS가 소리를 못 내면
     * 26분을 돌려도 0회다. 그런 기기에서는 시작 직후 원인 메시지와 함께 건너뛴다.
     */
    @Test
    fun fullIntervalWithScreenOffLogsTransitions() =
        runBlocking<Unit> {
            val full = runFullInterval(requireTts = true)
            // (2) 전환 안내 14회 이상.
            assertTransitionsLogged(full.saved)
        }

    // ---------- 강제 종료 복구(호스트가 두 단계로 실행) ----------

    @Test
    fun killDuringFastSegment() =
        runBlocking<Unit> {
            recoveryEnabled()
            val (runId, v) = startInterval()
            val origin = v.origin
            val plan = v.plan
            // 빠른 구간 2 가운데의 중간 저장 시각. 저장은 시작부터 10초마다다.
            val middle = startSecondOf(plan, FAST_2) + plan.segments[FAST_2].plannedMs / SECOND_MS / 2
            val checkpointSecond = middle / CHECKPOINT_SECONDS * CHECKPOINT_SECONDS
            v.advanceTo(checkpointSecond)
            withTimeout(10_000) {
                while (requireNotNull(run.saved(runId)).tracking.elapsedMs < checkpointSecond * SECOND_MS) delay(100)
            }
            val saved = snapshot()
            assertEquals(checkpointSecond * SECOND_MS, saved.elapsedMs)
            val savedCard = saved.policyView as IntervalView
            assertEquals(FAST_2, savedCard.segmentIndex)

            // 저장 뒤 몇 초 더 달리고 죽인다. 이 몇 초는 기록에서 빠진다.
            val killSecond = checkpointSecond + AFTER_CHECKPOINT_SECONDS
            v.advanceTo(killSecond)
            val killed = snapshot().policyView as IntervalView
            Properties()
                .apply {
                    setProperty("runId", runId.toString())
                    setProperty(
                        "startedAt",
                        origin.startedAt
                            .toInstant()
                            .toEpochMilli()
                            .toString(),
                    )
                    setProperty("zone", origin.zoneId.id)
                    setProperty("monotonicOriginNanos", origin.monotonicOriginNanos.toString())
                    setProperty("bootCount", origin.bootCount.toString())
                    setProperty("checkpointSecond", checkpointSecond.toString())
                    setProperty("killSecond", killSecond.toString())
                    setProperty("segmentIndex", savedCard.segmentIndex.toString())
                    setProperty("remainingMs", savedCard.remainingMs.toString())
                    setProperty("movingMs", saved.movingMs.toString())
                    // 다시 뜬 프로세스는 시작 요청이 없어 재생 페이스를 저장된 계획 intervals와 이 범위로 다시 만든다.
                    setProperty("stageFast", plan.stageTargetPace.fastSecPerKm.toString())
                    setProperty("stageSlow", plan.stageTargetPace.slowSecPerKm.toString())
                }.let { props -> marker.outputStream().use { props.store(it, "007 T040") } }
            Log.i(
                TAG,
                "kill runId=$runId checkpoint=${checkpointSecond}s remaining=${savedCard.remainingMs} " +
                    "kill=${killSecond}s remainingAtKill=${killed.remainingMs}",
            )
            // 여기서 이 프로세스(테스트 포함)가 죽는다. instrumentation 결과는 의도대로 "Process crashed."다.
            run.shell("am force-stop ${run.context.packageName}")
            delay(30_000)
            error("프로세스가 죽지 않았다")
        }

    @Test
    fun resumeAfterKill() =
        runBlocking<Unit> {
            recoveryEnabled()
            val props = Properties().apply { marker.inputStream().use { load(it) } }
            val runId = Id(UUID.fromString(props.getProperty("runId")))
            val zone = ZoneId.of(props.getProperty("zone"))
            val origin =
                ScenarioClock(
                    startedAt = OffsetDateTime.ofInstant(Instant.ofEpochMilli(props.getProperty("startedAt").toLong()), zone),
                    zoneId = zone,
                    monotonicOriginNanos = props.getProperty("monotonicOriginNanos").toLong(),
                    bootCount = props.getProperty("bootCount").toInt(),
                )
            val checkpointSecond = props.getProperty("checkpointSecond").toLong()
            val resumeSecond = props.getProperty("killSecond").toLong() + GAP_SECONDS
            val gapMs = (resumeSecond - checkpointSecond) * SECOND_MS

            run.reopen(simulated = false)
            val record = requireNotNull(run.saved(runId)) { "죽기 전 run이 없다" }
            val stage = PaceRange(props.getProperty("stageFast").toDouble(), props.getProperty("stageSlow").toDouble())
            val plan = planOf(record, stage)
            val v = VirtualRun(origin, resumeSecond, plan).also { virtual = it }
            v.install()

            val controller = run.graph.runSessionControllerImpl()
            controller.checkRecovery()
            val prompt = withTimeout(10_000) { controller.observeRecovery().filterNotNull().first() }
            assertEquals(runId, prompt.runId)
            assertEquals(RunKind.INTERVAL, prompt.kind)
            assertEquals(checkpointSecond * SECOND_MS, prompt.elapsedMs)
            assertEquals(gapMs, prompt.gapMs)
            assertTrue(controller.recover(RecoveryDecision.RESUME) is DomainResult.Success)
            // 이어 가며 FGS가 올라온 뒤라 오디오 포커스를 받을 수 있다.
            ttsSpeaks = probeKoreanTts()
            run.shell("input keyevent KEYCODE_SLEEP")

            // (3) 같은 구간·같은 남은 시간에서 재개. 이동 시간은 저장 값 그대로, 경과 시간은 공백만큼 늘어난다.
            val resumed = run.awaitSnapshot { it.runId == runId && it.state == RunSessionState.RUNNING && it.policyView is IntervalView }
            val card = resumed.policyView as IntervalView
            assertEquals(props.getProperty("segmentIndex").toInt(), card.segmentIndex)
            assertEquals(props.getProperty("remainingMs").toLong(), card.remainingMs)
            assertEquals(props.getProperty("movingMs").toLong(), resumed.movingMs)
            assertEquals(checkpointSecond * SECOND_MS + gapMs, resumed.elapsedMs)

            v.advanceTo(plan.totalPlannedMs / SECOND_MS + TAIL_SECONDS + gapMs / SECOND_MS)
            val saved = finishAndLoad(runId, v)
            val tracking = saved.tracking
            val gapAt = v.timeline.instantAt(checkpointSecond * SECOND_MS)
            val resumedAt = v.timeline.instantAt(resumeSecond * SECOND_MS)

            // 공백은 APP_GAP 구간으로 남고 이동 시간에서 빠진다.
            val gap = tracking.segments.single { it.kind == TrackSegmentKind.APP_GAP }
            assertEquals(gapAt, gap.startedAt)
            assertEquals(resumedAt, gap.endedAt)
            assertTrue("경과 ${tracking.elapsedMs} 이동 ${tracking.movingMs}", tracking.elapsedMs - tracking.movingMs >= gapMs)
            assertTrue("공백 안 위치 점", tracking.routePoints.none { it.at > gapAt && it.at < resumedAt })

            // 공백에 걸친 구간은 공백 초를 빼고 판정해 제외되지 않는다. 어느 구간도 APP_GAP으로 제외되지 않는다.
            val intervals = requireNotNull(tracking.intervals)
            val spanned = intervals[card.segmentIndex]
            val planned = plan.segments[card.segmentIndex].plannedMs
            assertEquals(planned, spanned.movingMs)
            val wall = Duration.between(spanned.startedAt, spanned.endedAt).toMillis()
            assertTrue("공백에 걸친 구간 벽시계 ${wall}ms", wall in planned + gapMs..planned + gapMs + SLACK_MS)
            assertFalse(spanned.excluded)
            assertNull(spanned.excludedReason)
            assertNotNull(spanned.inRangeTimeRatio)
            assertTrue(intervals.none { it.excludedReason == ExcludedReason.APP_GAP })

            // 끝까지 이어 가 완료로 저장되고 전환 안내도 남는다.
            val summary = requireNotNull(tracking.intervalSummary)
            assertEquals(true, summary.completed)
            assertEquals(summary.plannedWorkSegments, summary.finishedWorkSegments)
            // 복구 검증의 본체는 위다. 한국어 TTS가 없는 기기면 전환 안내 개수는 로그로만 남긴다.
            if (ttsSpeaks == true) assertTransitionsLogged(saved) else Log.w(TAG, "$NO_KOREAN_TTS 전환 안내 개수는 보지 않는다")
            marker.delete()
        }

    // ---------- 준비 ----------

    private class FullRun(
        val plan: IntervalPlan,
        val endSecond: Long,
        val fastProbe: RunSessionSnapshot,
        val saved: RunRecord,
    )

    /** 26분 계획 + 30초를 화면 끈 채 달리고 끝낸다. [requireTts]면 한국어 TTS가 재생되지 않는 기기에서 시작 직후 건너뛴다. */
    private suspend fun runFullInterval(requireTts: Boolean = false): FullRun {
        val (runId, v) = startInterval()
        if (requireTts) assumeTrue(NO_KOREAN_TTS, ttsSpeaks == true)
        val plan = v.plan
        val endSecond = plan.totalPlannedMs / SECOND_MS + TAIL_SECONDS
        val fastProbe = startSecondOf(plan, FAST_1) + plan.segments[FAST_1].plannedMs / SECOND_MS / 2
        var probed: RunSessionSnapshot? = null
        v.advanceTo(endSecond) { second -> if (second == fastProbe) probed = snapshot() }
        val saved = finishAndLoad(runId, v)
        return FullRun(plan, endSecond, requireNotNull(probed) { "빠른 구간 1 snapshot이 없다" }, saved)
    }

    /** 가상 시계 원점. 단조 시각을 초 단위로 맞춰 엔진 1초 tick이 가상 정수 초에 온다. */
    private fun newOrigin(): ScenarioClock {
        val zone = ZoneId.systemDefault()
        return ScenarioClock(
            startedAt = OffsetDateTime.ofInstant(Instant.now().truncatedTo(ChronoUnit.SECONDS), zone),
            zoneId = zone,
            monotonicOriginNanos = android.os.SystemClock.elapsedRealtimeNanos() / NANOS_PER_SECOND * NANOS_PER_SECOND,
            bootCount = run.monotonic.bootCount(),
        )
    }

    /** 계정 DB에 스테이지를 넣고 가상 시계를 설치한 뒤 005 시작 경로와 같은 요청으로 인터벌을 시작하고 화면을 끈다. */
    private suspend fun startInterval(): Pair<RunId, VirtualRun> {
        run.open(simulated = false)
        // 스테이지 시드 시각보다 앞서지 않게 계정 DB를 연 뒤 원점을 잡는다.
        val origin = newOrigin()
        val request = intervalStartRequest(origin)
        val plan = request.policyInput as IntervalPlan
        val v = VirtualRun(origin, 0, plan).also { virtual = it }
        v.install()
        // 시작 버튼을 누를 때처럼 앱이 최상단이어야 첫 안내의 오디오 포커스를 받는다(Android 15).
        run.showApp()
        ttsSpeaks = probeKoreanTts()
        val runId = run.start(request)
        run.awaitSnapshot { it.runId == runId && it.state == RunSessionState.RUNNING }
        run.shell("input keyevent KEYCODE_SLEEP")
        return runId to v
    }

    /** 005 `PreRunStartRequestFactory`로 만든 인터벌 시작 요청. 구성은 005 ViewModel처럼 `IntervalPlanner.build`로 만든다. */
    private suspend fun intervalStartRequest(origin: ScenarioClock): RunStartRequest {
        val today =
            withTimeout(10_000) {
                run.graph
                    .todayRunPlanReader()
                    .observe()
                    .first()
            }
        val target = requireNotNull(today.maintenance) { "오늘 계획에 기록 유지 목표가 없다: $today" }
        val profile = run.profile
        val plan =
            when (
                val built =
                    IntervalPlanner.build(
                        IntervalPlanInput(
                            selectedKind = RunKind.INTERVAL,
                            source = IntervalSource.USER_SELECTED,
                            experience = requireNotNull(profile.experience) { "프로필 경험이 없다" },
                            selectedStageNumber = target.selectedStageNumber,
                            stageTargetPace = target.paceRange,
                            mode = RunMode.PHONE,
                            heartRateBasis = null,
                        ),
                    )
            ) {
                is DomainResult.Success -> built.value
                is DomainResult.Failure -> error("인터벌 구성을 만들지 못했다: ${built.error}")
            }
        val now = origin.startedAt.toInstant()
        val draft =
            PreRunDraft(
                userId = profile.userId,
                draftId = Id(UUID.randomUUID()),
                mode = PreRunMode.STAGE,
                assessmentType = null,
                selectionKind = RunKind.INTERVAL,
                selectionLowerStage = null,
                pain = false,
                painAreas = emptySet(),
                fatigue = 2,
                checkInCompletedAt = now,
                runMode = RunMode.PHONE,
                phonePosition = PhonePosition.HAND,
                painNoticeShownAt = null,
                windNoticeShownAt = null,
                gpsJumpNoticeShownAt = null,
                createdAt = now,
                updatedAt = now,
            )
        val state =
            PreRunState(
                screenMode = PreRunScreenMode.STAGE,
                todayPlan = today,
                selection = RunSelection(RunSlotKind.INTERVAL),
                intervalPlan = plan,
                gps = GpsStatus.READY,
            )
        return when (val request = PreRunStartRequestFactory().create(draft, state, profile)) {
            is DomainResult.Success -> request.value
            is DomainResult.Failure -> error("005 시작 요청을 만들지 못했다: ${request.error}")
        }
    }

    /** 다시 뜬 프로세스에는 시작 요청이 없다. 저장된 계획 `intervals`와 [stage]로 재생 페이스를 다시 만든다. */
    private fun planOf(
        record: RunRecord,
        stage: PaceRange,
    ): IntervalPlan {
        val intervals = requireNotNull(record.tracking.intervals) { "인터벌 계획이 저장돼 있지 않다" }
        val fast = intervals.first { it.kind == SegmentKind.FAST }
        return IntervalPlan(
            variant = IntervalVariant.DEFAULT,
            source = IntervalSource.USER_SELECTED,
            stageTargetPace = stage,
            heartRateBasis = null,
            segments =
                intervals.map {
                    IntervalSegmentPlan(
                        index = it.index,
                        kind = it.kind,
                        plannedMs = it.plannedMs,
                        targetPace = if (it.kind == SegmentKind.FAST) it.targetPace ?: fast.targetPace else null,
                        targetHeartRateMin = null,
                        targetHeartRateMax = null,
                    )
                },
            ruleVersion = "t040",
        )
    }

    /**
     * 앱과 같은 TTS 출력으로 한국어 한 문장을 말해 보고 재생이 시작되면 true. 음성 큐는 TTS가 재생을 시작한 안내만 voiceLogs에 넘긴다.
     * 오프라인 한국어 음성이 없고 네트워크도 없는 에뮬레이터는 Google TTS가 합성 오류(-7·-4)를 내 false다.
     */
    private suspend fun probeKoreanTts(): Boolean {
        var started = false
        val outcome = withTimeoutOrNull(TTS_PROBE_MS) { run.graph.ttsVoiceOutput().speak(TTS_PROBE_TEXT) { started = true } }
        Log.i(TAG, "tts probe started=$started outcome=$outcome")
        return started
    }

    private fun recoveryEnabled() {
        val enabled = InstrumentationRegistry.getArguments().getString("intervalRecovery")
        assumeTrue("호스트가 intervalRecovery를 줄 때만 돈다", enabled != null)
    }

    private fun snapshot(): RunSessionSnapshot =
        requireNotNull(
            run.graph
                .runSessionReader()
                .snapshot.value,
        ) { "진행 중 달리기가 없다" }

    /** 가상 시간을 계속 흘리면서 끝낸다. 종료는 남은 음성 시작을 가상 시간으로 기다린다. */
    private suspend fun finishAndLoad(
        runId: RunId,
        v: VirtualRun,
    ): RunRecord {
        pump = v.pumpAsync(until = null)
        val finished = run.graph.runSessionController().finish(FinishReason.USER)
        assertEquals(DomainResult.Success(Unit), finished)
        val saved =
            withTimeout(60_000) {
                run.graph
                    .runs()
                    .observe(runId)
                    .filterNotNull()
                    .first { !it.inProgress }
            }
        pump?.cancelAndJoin()
        run.shell("input keyevent KEYCODE_WAKEUP")
        return saved
    }

    /** 워밍업 1 + 빠른 6 + 회복 6 + 쿨다운 1 + 끝 1 중 14회 이상(SC-001 측정 전제). 걷기·달리기 구성 문구도 센다. */
    private fun assertTransitionsLogged(saved: RunRecord) {
        val logged = saved.tracking.voiceLogs.map { it.phraseKey }
        val transitions = logged.filter { it in TRANSITION_KEYS }
        Log.i(TAG, "run=${saved.id} transitions=${transitions.size} ${transitions.groupingBy { it }.eachCount()} all=${logged.size}")
        assertTrue("전환 안내 ${transitions.size}회: $logged", transitions.size >= MIN_TRANSITIONS)
    }

    private fun startSecondOf(
        plan: IntervalPlan,
        index: Int,
    ): Long = plan.segments.take(index).sumOf { it.plannedMs } / SECOND_MS

    // ---------- 가상 시간 진행 ----------

    /**
     * 015 가상 시간 진행기와 재생 위치. [startSecond]는 가상 시계가 서 있는 초다(복구면 다시 연 시각).
     * 1초마다 진행 → 그 초의 위치 공급 → 엔진 tick이 snapshot을 낼 때까지 대기 → [realMsPerSecond] 쉼 순서다.
     */
    private inner class VirtualRun(
        val origin: ScenarioClock,
        startSecond: Long,
        val plan: IntervalPlan,
    ) {
        val timeline = VirtualTimeline(origin, startAtMs = startSecond * SECOND_MS)
        private val fixes = track(plan)

        @Volatile
        var second: Long = startSecond
            private set

        fun install() {
            SwitchableTrackingInputs.install(run.inputs(timeline.clock, timeline.monotonic, timeline.waiter))
        }

        suspend fun advanceTo(
            target: Long,
            onSecond: (Long) -> Unit = {},
        ) {
            awaitRunnerScheduled()
            while (second < target) {
                step(strict = true)
                onSecond(second)
            }
        }

        private var runnerScheduled = false

        /**
         * 006 runner는 PREPARING 동안 실제 1초 `delay`로 상태를 보다가 RUNNING이 된 뒤에야 가상 대기(`waiter.delay`)로 다음 tick을 예약한다.
         * 그 전에 가상 시간을 1초 넘기면 첫 tick 예약이 2초로 밀려 1초 tick이 없다. 그래서 첫 진행 전에 runner가 가상 deadline을
         * 걸 때까지 실제 시간으로 기다린다. 음성 큐의 모으기 대기도 deadline이라, runner가 PREPARING 확인 주기(1초)를 지나도록 함께 기다린다.
         */
        private suspend fun awaitRunnerScheduled() {
            if (runnerScheduled) return
            delay(RUNNER_SETTLE_MS)
            withTimeout(RUNNER_SETTLE_MS) { while (timeline.nextDeadlineMs() == null) delay(50) }
            runnerScheduled = true
        }

        fun pumpAsync(until: Long?): Job =
            pumpScope.launch {
                // 종료·정리 중에는 snapshot이 사라지거나 늦을 수 있어 tick을 기다리기만 하고 실패시키지 않는다.
                while (isActive && (until == null || second < until)) step(strict = false)
            }

        /**
         * [strict]면 그 초 tick이 [TICK_WAIT_MS] 안에 오지 않을 때 몇 초째인지 담아 바로 실패한다.
         * 늦은 tick을 넘기면 가상 시간이 엔진을 앞질러 결과가 흐려진다.
         */
        private suspend fun step(strict: Boolean) {
            second += 1
            timeline.advanceTo(second * SECOND_MS)
            fixes.getOrNull(second.toInt())?.let { fix ->
                run.location.emit(fix.copy(elapsedRealtimeNanos = timeline.monotonic.elapsedRealtimeNanos()))
            }
            val ticked =
                withTimeoutOrNull(TICK_WAIT_MS) {
                    run.graph
                        .runSessionReader()
                        .snapshot
                        .first { it == null || it.elapsedMs >= second * SECOND_MS }
                    true
                }
            if (strict && ticked == null) {
                val last =
                    run.graph
                        .runSessionReader()
                        .snapshot.value
                throw AssertionError(
                    "가상 ${second}초 tick이 ${TICK_WAIT_MS}ms 안에 오지 않았다(snapshot elapsed=${last?.elapsedMs}, state=${last?.state})",
                )
            }
            delay(realMsPerSecond)
        }
    }

    /** 계획 구간 길이대로 페이스를 바꾼 동쪽 직선 1Hz 위치. 공백 동안에도 계속 달린 것처럼 위치가 이어진다. */
    private fun track(plan: IntervalPlan): List<LocationFix> {
        val stage = plan.stageTargetPace
        val stagePace = (stage.fastSecPerKm + stage.slowSecPerKm) / 2
        val legs =
            plan.segments.map { segment ->
                val pace =
                    when (segment.kind) {
                        SegmentKind.FAST -> segment.targetPace!!.let { (it.fastSecPerKm + it.slowSecPerKm) / 2 }
                        SegmentKind.RECOVERY -> stage.slowSecPerKm + RECOVERY_SLOWER_SEC_PER_KM
                        SegmentKind.WARMUP, SegmentKind.COOLDOWN -> stagePace
                    }
                TrackReplaySource.Leg((segment.plannedMs / SECOND_MS).toInt(), 1_000.0 / pace, EAST)
            } + TrackReplaySource.Leg(EXTRA_SECONDS, 1_000.0 / stagePace, EAST)
        return TrackReplaySource.legs(ReplayStream.LONG_RUN_6H, legs).fixes.toList()
    }

    private companion object {
        const val TAG = "IntervalEmulatorRun"
        const val SECOND_MS = 1_000L
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val DEFAULT_REAL_MS_PER_SECOND = 100L
        const val TICK_WAIT_MS = 2_000L

        // runner PREPARING 확인 주기(실제 1초)에 여유를 둔 값.
        const val RUNNER_SETTLE_MS = 1_500L

        // 계획(26분) 뒤 30초 더 달리고 끝낸다. 쿨다운 끝 안내가 재생될 시간이다.
        const val TAIL_SECONDS = 30L

        // 공백·꼬리·종료 대기 동안 쓸 위치 여유(초).
        const val EXTRA_SECONDS = 600
        const val EAST = 90.0
        const val RECOVERY_SLOWER_SEC_PER_KM = 60.0

        // plan.segments 순번. 0 워밍업, 1 빠른 구간 1, 3 빠른 구간 2.
        const val FAST_1 = 1
        const val FAST_2 = 3

        // 006 중간 저장 주기와 복구 시나리오.
        const val CHECKPOINT_SECONDS = 10L
        const val AFTER_CHECKPOINT_SECONDS = 5L
        const val GAP_SECONDS = 40L

        // 재개 직후 움직임 판정이 다시 잡히는 몇 초를 넉넉히 둔다.
        const val SLACK_MS = 10_000L

        const val MIN_TRANSITIONS = 14
        const val TTS_PROBE_MS = 15_000L
        const val TTS_PROBE_TEXT = "음성 안내를 확인해요"
        const val NO_KOREAN_TTS =
            "이 기기에서 한국어 TTS가 재생을 시작하지 못했다. 006 계약상 Spoken만 voiceLogs에 남으므로 전환 안내를 셀 수 없다. " +
                "TTS 설정에서 한국어 음성을 내려받거나 네트워크가 되는 기기에서 돌린다(logcat GoogleTTSServiceImpl 확인)."
        val TRANSITION_KEYS =
            setOf(
                IntervalPhrases.WARMUP,
                IntervalPhrases.FAST,
                IntervalPhrases.RUN,
                IntervalPhrases.RECOVERY,
                IntervalPhrases.WALK,
                IntervalPhrases.COOLDOWN,
                IntervalPhrases.DONE,
            )
    }
}
