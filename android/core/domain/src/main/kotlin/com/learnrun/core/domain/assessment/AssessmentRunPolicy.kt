package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.AssessmentHudState
import com.learnrun.core.domain.assessment.model.AssessmentLiveState
import com.learnrun.core.domain.assessment.model.AssessmentPlan
import com.learnrun.core.domain.assessment.model.EndDecision
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.EngineTick
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceSource
import com.learnrun.core.domain.tracking.PolicyDecision
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.PolicyResult
import com.learnrun.core.domain.tracking.PolicyState
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.TrackingCue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Duration

/** 003의 계획·종료 규칙을 006에 연결한다. 추적 원본은 유지하고 측정값의 절단은 MeasurementCalculator가 맡는다. */
object AssessmentRunPolicy : RunPolicy {
    data class Input(
        val plan: AssessmentPlan,
    ) : PolicyInput

    private data class State(
        val plan: AssessmentPlan,
        val progress: Progress = Progress(),
        val broken: Boolean = false,
        val view: AssessmentHudState? = null,
    ) : PolicyState

    @Serializable
    private data class Progress(
        val version: Int = 1,
        val nextCue: Int = 0,
        val lastElapsedMs: Long = 0,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val disabled = setOf(TrackingCue.GOAL_COMPLETED, TrackingCue.SPLIT_KM)

    override fun initialState(
        input: PolicyInput,
        start: RunStartSnapshot,
    ): PolicyState = State(requireNotNull(input as? Input) { "ASSESSMENT 정책은 저장된 측정 계획이 필요하다" }.plan)

    override fun onTick(
        state: PolicyState,
        tick: EngineTick,
    ): PolicyDecision {
        val run = state as State
        if (run.broken) return decide(run, finish = FinishReason.APP_EXIT)
        val prior = run.progress
        val rawStop = tick.stoppedForMs.coerceAtMost(tick.elapsedMs)
        // 직접 일시정지도 멈춤으로 본다(FR-006, 2026-11-13). 멈춘 뒤 이어 눌렀으면 더 이른 멈춤 시작부터 센다.
        val pausedFor =
            tick.pausedSince
                ?.takeIf { tick.paused }
                ?.let { Duration.between(it, tick.at).toMillis().coerceIn(0, tick.elapsedMs) }
                ?: 0
        val restedFor = maxOf(rawStop, pausedFor)
        val moving = requireNotNull(tick.assessmentMovingMs) { "006이 측정 제외 구간을 반영한 이동 시간을 제공해야 한다" }
        val live =
            AssessmentLiveState(
                elapsedMs = tick.elapsedMs,
                movingMs = moving,
                distanceMeters = tick.distanceMeters,
                currentPaceSecPerKm = tick.sample?.paceSecPerKm?.takeIf { rawStop == 0L && !tick.paused },
                stoppedSinceMs = if (restedFor > 0) tick.elapsedMs - restedFor else null,
                permissionRevoked = false,
                resumedGapMs = null,
            )
        val updated =
            run.copy(
                progress =
                    prior.copy(
                        lastElapsedMs = tick.elapsedMs,
                    ),
            )
        return when (val end = AssessmentEndPolicy.evaluate(run.plan, live)) {
            is EndDecision.End -> {
                decide(updated, end.cuePhraseKey?.let { listOf(cue(it)) }.orEmpty(), FinishReason.valueOf(end.endReason.name))
            }

            is EndDecision.Continue -> {
                val due =
                    run.plan.voiceCues
                        .drop(prior.nextCue)
                        .takeWhile { it.atElapsedMs <= tick.elapsedMs }
                decide(
                    updated.copy(progress = updated.progress.copy(nextCue = prior.nextCue + due.size), view = end.hud),
                    due.map { cue(it.phraseKey) },
                )
            }
        }
    }

    override fun onEvent(
        state: PolicyState,
        event: RunEvent,
    ): PolicyDecision {
        val run = state as State
        if (run.broken) return decide(run, finish = FinishReason.APP_EXIT)
        if (event is RunEvent.Started && run.progress.nextCue == 0) {
            return decide(run.copy(progress = run.progress.copy(nextCue = 1)), listOf(cue(AssessmentPhrases.START)))
        }
        // 일시정지를 누르면 20초 넘게 쉬면 끝난다고 한 번 알린다(FR-006, 2026-11-13).
        if (event is RunEvent.Paused) return decide(run, listOf(cue(AssessmentPhrases.PAUSED)))
        return decide(run)
    }

    override fun onExternalSignal(
        state: PolicyState,
        signal: FatigueSignal,
    ) = decide(state as State)

    override fun finalize(
        state: PolicyState,
        tracking: Tracking,
        reason: FinishReason,
    ): PolicyResult = PolicyResult(tracking.copy(completed = null))

    override fun encodeState(state: PolicyState): String = json.encodeToString(Progress.serializer(), (state as State).progress)

    override fun decodeState(
        text: String?,
        input: PolicyInput,
        start: RunStartSnapshot,
    ): PolicyState {
        val initial = initialState(input, start) as State
        if (text == null) return initial
        val progress = runCatching { json.decodeFromString(Progress.serializer(), text) }.getOrNull()
        val valid =
            progress != null && progress.version == 1 && progress.nextCue in 0..initial.plan.voiceCues.size &&
                progress.lastElapsedMs >= 0
        // 알 수 없는 안내 상태를 초기화하면 시작·구간 안내를 반복하므로 그대로 이어가지 않는다.
        return if (valid) initial.copy(progress = requireNotNull(progress)) else initial.copy(broken = true)
    }

    private fun cue(key: String) = GuidanceRequest(key, GuidanceSource.ASSESSMENT)

    private fun decide(
        run: State,
        voice: List<GuidanceRequest> = emptyList(),
        finish: FinishReason? = null,
    ) = PolicyDecision(
        targetPace = null,
        paceCues = emptySet(),
        voice = voice,
        finish = finish,
        state = run,
        disableCues = disabled,
        view = run.view,
    )
}
