package com.learnrun.feature.fatigue

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.input.RecordFrameSource
import com.learnrun.core.domain.interval.ActiveSegment
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.tracking.RunSample
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.fatigue.FakeIntervalSegmentsReader
import com.learnrun.core.fixtures.fatigue.FakeMetronomeRequests
import com.learnrun.core.fixtures.fatigue.FakeRunSessionReader
import com.learnrun.core.fixtures.fatigue.FakeVoiceGuidance
import com.learnrun.core.fixtures.fatigue.FatigueScenario
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * fake 006·007로 [FatigueSession]을 돌리는 테스트 도구. 저장된 기록의 1Hz 샘플을 진행 중 run에 흘리고,
 * fake 음성의 지금 시각은 방금 흘린 샘플 시각이다. 신호 이벤트는 나온 순서와 그때 시각을 [events]에 남긴다.
 */
class SessionHarness(
    private val scope: CoroutineScope,
    val scenario: FatigueScenario,
    wrapVoice: (VoiceGuidance) -> VoiceGuidance = { it },
    wrapRuns: (RunRepository) -> RunRepository = { it },
) {
    private val clock = FatigueScenarios.clock()
    val runs = InMemoryRunRepository(FatigueScenarios.OWNER, clock, SeededIdGenerator(FatigueScenarios.SEED))
    private val sessionRuns = wrapRuns(runs)
    private val profiles = InMemoryProfileRepository(FatigueScenarios.OWNER, clock, SeededIdGenerator(FatigueScenarios.SEED))
    val reader = FakeRunSessionReader()
    val segments = FakeIntervalSegmentsReader()
    var now: Instant = scenario.run.startedAt
    val voice = FakeVoiceGuidance(now = { now })
    val metronome = FakeMetronomeRequests()
    val feed = FatigueSignalFeed()
    val events = mutableListOf<Pair<Instant, FatigueSignal>>()
    val session =
        FatigueSession(
            reader = reader,
            segments = segments,
            voice = wrapVoice(voice),
            metronome = metronome,
            runs = sessionRuns,
            contexts = FatigueContextLoader(sessionRuns, profiles),
            feed = feed,
            ids = SeededIdGenerator(1),
            scope = scope,
        )

    // 출발 직후의 진행 중 run. 판정 입력은 [samples]로 흘린다.
    private val inProgress: RunRecord =
        scenario.run.copy(
            tracking = Tracking.empty().copy(trackingRuleVersion = scenario.run.tracking.trackingRuleVersion),
            report = null,
            supplementedGroups = emptySet(),
        )

    val samples: List<RunSample> = RecordFrameSource.samples(scenario.run)

    suspend fun start(
        mode: RunMode = scenario.run.mode,
        stored: RunRecord = inProgress,
    ) {
        check(runs.restore(stored) is DomainResult.Success) { "진행 중 run 저장 실패" }
        profiles.patch(ProfilePatch(experience = Patch.Set(scenario.profile.experience), birthYear = Patch.Set(scenario.profile.birthYear)))
        scope.launch { feed.events.collect { events += now to it } }
        session.install()
        reader.start(inProgress.id, inProgress.kind, mode, RecordFrameSource.cadenceSourceOf(mode))
    }

    // 007이 낼 지금 구간. 쿨다운이 끝나면 null이다.
    private val intervals =
        scenario.run.tracking.intervals
            .orEmpty()
            .sortedBy { it.startedAt }

    /** 샘플을 [count]개(기본 전부) 흘린다. 인터벌이면 그 시각의 구간을 먼저 007 fake에 넣는다. */
    suspend fun run(count: Int = samples.size) {
        samples.take(count).forEach { sample ->
            now = sample.at
            if (intervals.isNotEmpty()) {
                val current = intervals.lastOrNull { !it.startedAt!!.isAfter(sample.at) && it.endedAt!!.isAfter(sample.at) }
                segments.current.value = current?.let { ActiveSegment(it.index, it.kind, it.startedAt!!, it.targetPace) }
            }
            reader.emit(sample)
        }
    }

    suspend fun finish() = reader.finish(inProgress.id)

    suspend fun stored(): RunRecord = runs.observe(inProgress.id).first()!!
}
