package com.learnrun.app.interval

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.InMemoryPhraseRegistry
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.interval.IntervalPhrases
import com.learnrun.core.domain.interval.IntervalPolicy
import com.learnrun.core.domain.interval.IntervalView
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.IntervalAdjustmentReason
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.stage.JudgementRule
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceSource
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunSessionStore
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.tracking.ReplayClock
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.ReplayTrack
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.tracking.audio.SpeakOutcome
import com.learnrun.feature.tracking.audio.VoiceGuidanceQueue
import com.learnrun.feature.tracking.audio.VoiceOutput
import com.learnrun.feature.tracking.engine.ActiveRunSessionHolder
import com.learnrun.feature.tracking.engine.RunContext
import com.learnrun.feature.tracking.engine.RunEngine
import com.learnrun.feature.tracking.engine.RunSessions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalDate
import java.util.UUID

/**
 * 007 T039: 실제 006 엔진(RunEngine)과 음성 큐(VoiceGuidanceQueue)에 실제 IntervalPolicy를 물리고, 008은 fake SharedFlow<FatigueSignal>로 넣는다.
 * feature 모듈끼리 의존하지 않도록 app 모듈에 둔다. 기기 없이 도는 엔진이라 androidTest가 아니라 JVM 테스트로 돌린다.
 *
 * 008 fake는 실제 008처럼 두 가지를 같이 한다. 자기 안내(GuidanceSource.FATIGUE)를 음성 큐에 넣고, 신호를 SharedFlow로 낸다.
 * 엔진은 RunEngineRunner와 같은 방식으로 그 Flow를 구독해 onFatigueSignal로 받는다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IntervalEngineIntegrationTest {
    private val plan = IntervalSamples.plan(IntervalSamples.USER_A)

    // ---------- 같은 tick의 전환·008·페이스 ----------

    @Test
    fun `같은 tick의 전환·008·페이스 요청은 전환, 008, 페이스 순서로 재생된다`() =
        rig(speechMs = 300, track = track(fastPaceOf = { if (it == 2) TOO_FAST else IN_RANGE_FAST })) { rig ->
            var overloadAt: Long? = null
            rig.replay(toSecond = END_SECOND) { second ->
                // 빠른 구간 2에서 006 페이스 코치가 "조금 빨라요"를 요청한 바로 그 tick에 008이 과강도를 낸다.
                if (overloadAt == null && rig.segmentIndex() == FAST_2 && rig.requestedThisTick(TrackingPhrases.FAST)) {
                    overloadAt = second
                    rig.fatigue.overload(OVERLOAD_ID)
                }
            }

            assertNotNull(overloadAt, "빠른 구간 2에서 페이스 안내가 나오지 않았다")
            val switchAt = rig.output.spoken.indexOf(IntervalPhrases.text(IntervalPhrases.SWITCH_RECOVERY))
            assertTrue(switchAt >= 0, "과강도 전환 안내가 재생되지 않았다: ${rig.output.spoken}")
            assertEquals(
                listOf(IntervalPhrases.text(IntervalPhrases.SWITCH_RECOVERY), OVERLOAD_TEXT, TrackingPhrases.text(TrackingPhrases.FAST)),
                rig.output.spoken.subList(switchAt, switchAt + 3),
            )
            assertTrue(rig.output.interrupted.isEmpty(), "재생 중이던 안내가 없어야 한다: ${rig.output.interrupted}")

            // 과강도 조정 결과가 001 기록에 남는다.
            val record = rig.saved()
            val summary = requireNotNull(record.tracking.intervalSummary)
            val adjustment = summary.adjustments.single()
            assertEquals(IntervalAdjustmentReason.OVERLOAD, adjustment.reason)
            assertEquals(OVERLOAD_ID, adjustment.signalId)
            assertEquals(FAST_2, adjustment.segmentIndex)
            assertNull(adjustment.fromPace)
            assertNull(adjustment.toPace)
            assertEquals(1, summary.adjustmentCount)
            val cut = requireNotNull(record.tracking.intervals)[FAST_2]
            assertTrue(cut.adjusted)
            assertEquals(IntervalSamples.FAST_PACE, cut.originalTargetPace)
            assertTrue(requireNotNull(cut.movingMs) < plan.segments[FAST_2].plannedMs, "과강도로 끊은 구간은 계획보다 짧다")
            assertTrue(
                record.tracking.voiceLogs.any { it.phraseKey == TrackingPhrases.FATIGUE_OVERLOAD && it.triggerSignalId == OVERLOAD_ID },
                "008 안내가 신호 id와 함께 voiceLogs에 남아야 한다",
            )
        }

    @Test
    fun `재생 중인 페이스 안내는 구간 전환 안내가 끊는다`() =
        rig(speechMs = 1_500, track = track(fastPaceOf = { if (it == 2) TOO_FAST else IN_RANGE_FAST })) { rig ->
            var paceAt: Long? = null
            var overloadSent = false
            rig.replay(toSecond = END_SECOND) { second ->
                if (paceAt == null && rig.segmentIndex() == FAST_2 && rig.requestedThisTick(TrackingPhrases.FAST)) paceAt = second
                // "조금 빨라요"(1.5초)를 말하는 도중인 다음 tick에 008 과강도로 회복 전환이 들어온다.
                if (!overloadSent && paceAt != null && second == paceAt!! + 1) {
                    overloadSent = true
                    rig.fatigue.overload(OVERLOAD_ID)
                }
            }

            assertTrue(overloadSent)
            assertEquals(listOf(TrackingPhrases.text(TrackingPhrases.FAST)), rig.output.interrupted)
            val paceIndex = rig.output.spoken.lastIndexOf(TrackingPhrases.text(TrackingPhrases.FAST))
            assertEquals(
                listOf(TrackingPhrases.text(TrackingPhrases.FAST), IntervalPhrases.text(IntervalPhrases.SWITCH_RECOVERY), OVERLOAD_TEXT),
                rig.output.spoken.subList(paceIndex, paceIndex + 3),
            )
        }

    // ---------- 완료·조정 저장·일시정지 구간 판정·004 ----------

    @Test
    fun `완료한 인터벌은 완료로 저장되고 피로 조정과 일시정지 구간 판정이 기록에 남으며 현재 단계는 그대로다`() =
        rig(speechMs = 1_500, track = track(fastPaceOf = { IN_RANGE_FAST }, pausedFast = PAUSED_REPETITION)) { rig ->
            rig.replay(
                toSecond = END_SECOND + PAUSE_SECONDS,
                beforeTick = { second -> if (second == PAUSE_END_SECOND) rig.engine.resume() },
            ) { second ->
                // 빠른 구간 1 중 008 피로 신호. 다음 빠른 구간(2)부터 목표가 20초/km 늦춰진다.
                if (second == FATIGUE_SECOND) rig.fatigue.signal(IntervalSamples.fatigue(atMovingMs = second * 1_000))
                // 빠른 구간 3 중간에 30초 일시정지.
                if (second == PAUSE_START_SECOND) rig.engine.pause()
            }

            val record = rig.saved()
            val tracking = record.tracking
            val intervals = requireNotNull(tracking.intervals)
            val summary = requireNotNull(tracking.intervalSummary)

            // 012·004가 읽는 완료 값(006 FR-039, 007 FR-019).
            assertEquals(RunKind.INTERVAL, record.kind)
            assertEquals(true, tracking.completed)
            assertEquals(true, summary.completed)
            assertEquals(summary.plannedWorkSegments, summary.finishedWorkSegments)

            // 피로 조정 결과 저장.
            val fatigueSignal = IntervalSamples.fatigue(atMovingMs = FATIGUE_SECOND * 1_000)
            val adjustment = summary.adjustments.single()
            assertEquals(IntervalAdjustmentReason.FATIGUE, adjustment.reason)
            assertEquals(fatigueSignal.id, adjustment.signalId)
            assertEquals(FAST_2, adjustment.segmentIndex)
            assertEquals(IntervalSamples.FAST_PACE, adjustment.fromPace)
            assertEquals(EASED_PACE, adjustment.toPace)
            assertEquals(IntervalSamples.FAST_PACE, intervals[FAST_1].targetPace)
            assertFalse(intervals[FAST_1].adjusted)
            listOf(FAST_2, FAST_3).forEach { index ->
                assertEquals(EASED_PACE, intervals[index].targetPace)
                assertTrue(intervals[index].adjusted)
                assertEquals(IntervalSamples.FAST_PACE, intervals[index].originalTargetPace)
            }

            // 일시정지가 낀 빠른 구간 3. 이동 시간은 계획 길이 그대로이고 일시정지 30초는 판정 분모에 들어가지 않는다.
            val pause = tracking.pauses.single()
            assertEquals(PauseKind.MANUAL, pause.kind)
            val paused = intervals[FAST_3]
            val plain = intervals[FAST_2]
            assertEquals(plan.segments[FAST_3].plannedMs, paused.movingMs)
            assertEquals(
                Duration.ofMillis(plan.segments[FAST_3].plannedMs + PAUSE_SECONDS * 1_000),
                Duration.between(paused.startedAt, paused.endedAt),
            )
            assertTrue(pause.startedAt > paused.startedAt && pause.endedAt!! < paused.endedAt)
            assertFalse(paused.excluded)
            // 같은 페이스로 달린 빠른 구간 2(일시정지 없음)와 비율이 같아야 한다. 일시정지 초를 미달로 세면 60/90 근처로 떨어진다.
            val pausedRatio = requireNotNull(paused.inRangeTimeRatio)
            assertEquals(requireNotNull(plain.inRangeTimeRatio), pausedRatio, 1e-9)
            assertTrue(pausedRatio >= MIN_STEADY_RATIO, "범위 안 페이스로 달렸는데 비율이 $pausedRatio 다")

            // 004 판정: 완료한 인터벌은 기록 유지 1회로 인정하고, 승급 없이 현재 단계는 그대로다(FR-019).
            val state = stageStateFor(record)
            val guide = guideFor(record)
            val judgedAt = requireNotNull(record.endedAt).plusSeconds(60)
            val decision = JudgementRule().apply(state, record, JudgementContext(ladder = null, guide = guide, now = judgedAt))
            assertEquals(Judgement(JudgementStatus.NOT_APPLICABLE, judgedAt, false, true), decision.judgement)
            assertEquals(guide.copy(recognizedRunIds = setOf(record.id), updatedAt = judgedAt), decision.weeklyGuide)
            val counted = requireNotNull(decision.stageState)
            assertEquals(1, counted.weeklyCompletedRuns)
            assertEquals(state.currentStageNumber, counted.currentStageNumber)
            assertEquals(state.maintenanceGoal, counted.maintenanceGoal)
            assertEquals(state.targetPace, counted.targetPace)
        }

    @Test
    fun `인터벌 전환 안내가 워밍업부터 끝까지 재생되고 voiceLogs에 남는다`() =
        rig(speechMs = 1_500, track = track(fastPaceOf = { IN_RANGE_FAST })) { rig ->
            rig.replay(toSecond = END_SECOND)

            val transitions =
                listOf(
                    IntervalPhrases.WARMUP,
                    IntervalPhrases.FAST,
                    IntervalPhrases.RECOVERY,
                    IntervalPhrases.COOLDOWN,
                    IntervalPhrases.DONE,
                )
            val tracking = rig.saved().tracking
            val logged = tracking.voiceLogs.map { it.phraseKey }
            assertEquals(1, logged.count { it == IntervalPhrases.WARMUP }, "워밍업 안내: $logged")
            assertEquals(plan.repetitions, logged.count { it == IntervalPhrases.FAST })
            assertEquals(plan.repetitions, logged.count { it == IntervalPhrases.RECOVERY })
            assertEquals(1, logged.count { it == IntervalPhrases.COOLDOWN })
            assertEquals(1, logged.count { it == IntervalPhrases.DONE })
            assertTrue(logged.count { it in transitions } >= MIN_TRANSITIONS)
        }

    // ---------- 004 판정 입력 ----------

    /** 저장된 run과 같은 사용자·소속 주의 현재 단계. 시작 목표를 그대로 유지 목표로 둔다. */
    private fun stageStateFor(record: RunRecord): StageState {
        val start = record.start
        return StageState(
            userId = record.userId,
            currentStageNumber = requireNotNull(start.currentStageNumber),
            reachedAt = record.startedAt.minus(Duration.ofDays(3)),
            axis = GOAL.axis,
            maintenanceGoal = GOAL,
            challengeGoal = Goal(Axis.DURATION, durationMs = 28 * 60_000L),
            targetPace = IntervalSamples.STAGE_PACE,
            ladderId = requireNotNull(start.ladderId),
            firstStageNumber = 1,
            firstStageGoal = Goal(Axis.DURATION, durationMs = 16 * 60_000L),
            assessmentId = Id(UUID(0, 2)),
            weeklyCompletedRuns = 0,
            belongingWeek = start.belongingWeek,
        )
    }

    private fun guideFor(record: RunRecord): WeeklyRunGuide =
        WeeklyRunGuide(
            userId = record.userId,
            weekStart = record.start.belongingWeek,
            zoneId = record.start.zoneId,
            weeklyFrequency = 3,
            axis = GOAL.axis,
            slotKinds = WeeklyPlanner().slotKinds(3),
            recognizedRunIds = emptySet(),
            lowerStageSuggestedAt = null,
            createdAt = record.startedAt,
            revision = 0,
            updatedAt = record.startedAt,
        )

    // ---------- 재생 스트림 ----------

    /**
     * 계획 구간 길이대로 달리는 재생 스트림. 워밍업 7:00, 빠른 구간은 [fastPaceOf](1부터), 회복 8:00, 쿨다운 7:30/km.
     * [pausedFast]번째 빠른 구간은 일시정지 [PAUSE_SECONDS]만큼 경과 시간이 늘어난다. 일시정지 중에도 같은 속도로 위치가 들어와
     * 재개 직후 페이스가 흔들리지 않는다(일시정지 처리만 보려는 것).
     */
    private fun track(
        fastPaceOf: (Int) -> Double,
        pausedFast: Int? = null,
    ): ReplayTrack {
        var repetition = 0
        val legs =
            plan.segments.map { segment ->
                val seconds = (segment.plannedMs / 1_000).toInt()
                when (segment.kind) {
                    SegmentKind.WARMUP -> {
                        leg(seconds, 420.0)
                    }

                    SegmentKind.FAST -> {
                        repetition += 1
                        leg(if (repetition == pausedFast) seconds + PAUSE_SECONDS.toInt() else seconds, fastPaceOf(repetition))
                    }

                    SegmentKind.RECOVERY -> {
                        leg(seconds, 480.0)
                    }

                    SegmentKind.COOLDOWN -> {
                        leg(seconds + TAIL_SECONDS, 450.0)
                    }
                }
            }
        return TrackReplaySource.legs(ReplayStream.LONG_RUN_6H, legs)
    }

    private fun leg(
        seconds: Int,
        paceSecPerKm: Double,
    ) = TrackReplaySource.Leg(seconds, 1_000.0 / paceSecPerKm, 0.0)

    // ---------- 엔진·큐 묶음 ----------

    /** 문장마다 [durationMs] 말하는 출력. [stop]이 오면 그 문장을 끊는다. */
    private class TimedOutput(
        private val durationMs: Long,
    ) : VoiceOutput {
        val spoken = mutableListOf<String>()
        val interrupted = mutableListOf<String>()
        private var current: Pair<String, CompletableDeferred<SpeakOutcome>>? = null

        override suspend fun speak(
            text: String,
            onStarted: () -> Unit,
        ): SpeakOutcome {
            onStarted()
            spoken += text
            val done = CompletableDeferred<SpeakOutcome>()
            current = text to done
            val outcome = withTimeoutOrNull(durationMs) { done.await() } ?: SpeakOutcome.DONE
            current = null
            return outcome
        }

        override fun stop() {
            val (text, done) = current ?: return
            current = null
            interrupted += text
            done.complete(SpeakOutcome.INTERRUPTED)
        }
    }

    /** 실제 큐 앞에서 요청만 남긴다. tick마다 새로 들어온 요청을 본다. */
    private class RecordingGuidance(
        private val inner: VoiceGuidanceQueue,
    ) : VoiceGuidance by inner {
        val requests = mutableListOf<GuidanceRequest>()

        override fun request(req: GuidanceRequest): GuidanceTicket {
            requests += req
            return inner.request(req)
        }
    }

    /** RunCheckpointWriter처럼 중간 저장·종료 확정을 001 저장소에 쓴다. */
    private class RepositorySessionStore(
        private val runs: RunRepository,
    ) : RunSessionStore {
        private val active = MutableStateFlow<RunSessionRecord?>(null)

        override suspend fun active(): RunSessionRecord? = active.value

        override fun observeActive() = active

        override suspend fun checkpoint(
            session: RunSessionRecord,
            patch: TrackingPatch?,
        ): DomainResult<Unit> {
            patch?.let { runs.appendTracking(session.runId, it) }?.let { if (it is DomainResult.Failure) return it }
            active.value = session
            return DomainResult.Success(Unit)
        }

        override suspend fun finish(
            session: RunSessionRecord,
            result: TrackingResult,
            holdUpload: Boolean,
        ): DomainResult<Unit> {
            val saved = runs.finish(session.runId, result, holdUpload = holdUpload)
            if (saved is DomainResult.Success) active.value = null
            return saved
        }
    }

    /** 008 fake. 자기 안내를 큐에 넣고 신호를 SharedFlow로 낸다. */
    private class FakeFatigue(
        private val test: TestScope,
        private val voice: VoiceGuidance,
    ) {
        val signals = MutableSharedFlow<FatigueSignal>()

        suspend fun overload(id: Id) {
            voice.request(
                GuidanceRequest(TrackingPhrases.FATIGUE_OVERLOAD, GuidanceSource.FATIGUE, triggerSignalId = id, expiresAfterMs = 10_000),
            )
            signal(IntervalSamples.overload(atMovingMs = 0).copy(id = id))
        }

        suspend fun signal(signal: FatigueSignal) {
            signals.emit(signal)
            test.runCurrent()
        }
    }

    private inner class Rig(
        private val test: TestScope,
        speechMs: Long,
        private val track: ReplayTrack,
    ) {
        val loop = CoroutineScope(StandardTestDispatcher(test.testScheduler))
        val clock = ReplayClock()
        val output = TimedOutput(speechMs)
        val holder = ActiveRunSessionHolder()
        val runs = InMemoryRunRepository(Id(UUID.fromString("00000000-0007-4039-8000-000000000001")), clock, SeededIdGenerator(39))
        private val registry =
            InMemoryPhraseRegistry().apply {
                TrackingPhrases.registerTo(this)
                IntervalPhrases.registerTo(this)
                register(TrackingPhrases.FATIGUE_OVERLOAD, OVERLOAD_TEXT, CoachChannel.VOICE)
            }
        val queue =
            VoiceGuidanceQueue(
                phrases = registry,
                output = output,
                clock = clock,
                elapsedMs = { test.testScheduler.currentTime },
                scope = loop,
                sessionActive = { true },
                voiceEnabled = { true },
                awaitVoiceEnabled = { true },
                ruleVersion = TrackingRuleConfig.DEFAULT.version,
                firstKilometer = { holder.snapshot.value?.firstKilometer != false },
            )
        val voice = RecordingGuidance(queue)
        val fatigue = FakeFatigue(test, voice)
        val request: StartRequest =
            TrackingStarts.stage(
                GOAL,
                RunKind.INTERVAL,
                TrackReplaySource.DEFAULT_START,
                TrackingStarts.RUN_ID,
                true,
                IntervalSamples.STAGE_PACE,
                RunMode.PHONE,
                emptyList(),
            )
        val context =
            RunContext(
                runId = request.runId!!,
                kind = request.kind,
                mode = request.mode,
                goalSnapshot = request.goalSnapshot!!,
                start = request.startSnapshot!!,
                startedAt = TrackReplaySource.DEFAULT_START,
                weather = request.weather,
            )
        lateinit var engine: RunEngine
        private var tickStart = 0

        suspend fun start() {
            assertEquals(DomainResult.Success(context.runId), runs.start(request))
            queue.start()
            engine =
                RunEngine(
                    context = context,
                    session = RunSessions.fresh(context, clock, clock, TrackingRuleConfig.DEFAULT),
                    restored = null,
                    policy = IntervalPolicy,
                    policyInput = plan,
                    config = TrackingRuleConfig.DEFAULT,
                    clock = clock,
                    monotonic = clock,
                    store = RepositorySessionStore(runs),
                    voice = voice,
                    drainVoiceLogs = queue::drainVoiceLogs,
                    holder = holder,
                    awaitVoiceStarted = { queue.awaitStarted(VOICE_WAIT_MS) },
                    phoneCadenceAvailable = true,
                )
            // RunEngineRunner와 같이 008 Flow를 엔진에 잇는다.
            fatigue.signals.onEach { engine.onFatigueSignal(it) }.launchIn(loop)
            test.runCurrent()
        }

        /**
         * 1초마다 위치·걸음을 넣고 tick한 뒤 큐를 1초 흘린다. [beforeTick]은 입력 뒤 tick 전, [afterTick]은 tick 직후(같은 tick)다.
         * 끝나면 사용자가 종료한다.
         */
        suspend fun replay(
            toSecond: Long,
            beforeTick: suspend (Long) -> Unit = {},
            afterTick: suspend (Long) -> Unit = {},
        ) {
            start()
            engine.begin()
            test.runCurrent()
            val fixes = track.fixes.groupBy { it.elapsedRealtimeNanos / SECOND_NANOS }
            val steps = track.steps.associateBy { it.elapsedRealtimeNanos / SECOND_NANOS }
            for (second in 1..toSecond) {
                clock.advanceTo(second * SECOND_NANOS)
                steps[second]?.let { engine.onSteps(it) }
                fixes[second].orEmpty().forEach { engine.onLocation(it) }
                beforeTick(second)
                tickStart = voice.requests.size
                engine.tick()
                afterTick(second)
                test.advanceTimeBy(1_000)
            }
            assertEquals(DomainResult.Success(Unit), engine.finish(FinishReason.USER))
            test.advanceTimeBy(5_000)
        }

        fun requestedThisTick(phraseKey: String): Boolean = voice.requests.drop(tickStart).any { it.phraseKey == phraseKey }

        fun segmentIndex(): Int? = (holder.snapshot.value?.policyView as? IntervalView)?.segmentIndex

        fun saved(): RunRecord = runs.records().single()

        fun close() = loop.cancel()
    }

    private fun rig(
        speechMs: Long,
        track: ReplayTrack,
        block: suspend TestScope.(Rig) -> Unit,
    ) = runTest {
        val rig = Rig(this, speechMs, track)
        try {
            block(rig)
        } finally {
            rig.close()
        }
    }

    private companion object {
        const val SECOND_NANOS = 1_000_000_000L
        const val VOICE_WAIT_MS = 3_000L

        // 계획 26분(1,560초) 뒤 30초 더 달리고 끝낸다.
        const val TAIL_SECONDS = 30
        const val END_SECOND = 1_560L + TAIL_SECONDS

        // 구간 위치(0 워밍업, 1·3·5 빠른 구간 1·2·3).
        const val FAST_1 = 1
        const val FAST_2 = 3
        const val FAST_3 = 5

        // 빠른 목표 6:30~7:00 안(415)과 훨씬 빠른 5:30(330). 415는 피로 조정 뒤 6:50~7:20 안에도 든다.
        const val IN_RANGE_FAST = 415.0
        const val TOO_FAST = 330.0
        val EASED_PACE = PaceRange(410.0, 440.0)

        // 빠른 구간 1은 300~360초. 그 중 320초 tick 직후 피로 신호.
        const val FATIGUE_SECOND = 320L

        // 빠른 구간 3은 660초에 시작한다. 680초 tick 뒤 일시정지, 710초 tick 전 재개.
        const val PAUSED_REPETITION = 3
        const val PAUSE_START_SECOND = 680L
        const val PAUSE_SECONDS = 30L
        const val PAUSE_END_SECOND = PAUSE_START_SECOND + PAUSE_SECONDS

        // 회복 8:00에서 6:55로 올라가는 페이스 평활 몇 초를 빼면 범위 안이다.
        const val MIN_STEADY_RATIO = 0.8

        // 워밍업 1 + 빠른 6 + 회복 6 + 쿨다운 1.
        const val MIN_TRANSITIONS = 14

        val GOAL = Goal(Axis.DURATION, durationMs = 25 * 60_000L)
        val OVERLOAD_ID = Id(UUID.fromString("00000000-0007-4039-8001-000000000001"))
        const val OVERLOAD_TEXT = "속도를 조금 줄여요"
    }
}
