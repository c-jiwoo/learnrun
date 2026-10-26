package com.learnrun.core.domain.fatigue.coaching

import com.learnrun.core.domain.fatigue.CoachingDecision
import com.learnrun.core.domain.fatigue.CoachingPriority
import com.learnrun.core.domain.fatigue.FatiguePhrases
import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.fatigue.detect.FatigueCauses
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.VoiceLog
import com.learnrun.core.domain.tracking.SkipReason
import java.time.Duration
import java.time.Instant

/**
 * 008 코칭 정책(research 9절, FR-018~FR-023). 열린 신호를 보고 tick마다 안내를 많아야 하나 고른다.
 *
 * - 우선순위: 멈춤 > 과강도 > 피로 > 걷기 권유. 높은 것이 말할 수 있으면 그것만 고르고, 요청 결과가 오기 전에는 다음 안내를 고르지 않는다.
 * - 같은 `phraseKey`는 [FatigueRuleSet.samePhraseIntervalMs] 간격, 한 달리기 [FatigueRuleSet.samePhraseMaxCount]회까지. 멈춤은 한 번만.
 *   간격과 횟수는 006이 돌려준 `Spoken.at` 기준이고 `Skipped`는 세지 않는다.
 * - 피로 문구: 원인에 케이던스 하락·페이스 저하가 있으면 `fatigue.cadence` + 메트로놈, 흔들림뿐이면 `fatigue.unstable`.
 * - 걷기 권유: 경험이 NEW이고 그 신호의 첫 피로 안내 뒤 [FatigueRuleSet.walkAdviceAfterMs] 넘게 신호가 열려 있으면 신호마다 한 번.
 * - 멈춤: 과강도 신호 evidence의 `stopAdvice`가 1이면(US3) 한 번.
 * - 첫 안내의 판정 시각은 신호를 처음 본 tick이다. 그 뒤 다시 고르는 안내(재시도·반복)는 그 tick이 판정 시각이다.
 */
class CoachingPolicy(
    private val experience: Experience?,
    private val rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
) {
    private class Spoken(
        var lastAt: Instant? = null,
        var count: Int = 0,
    )

    private val spoken = mutableMapOf<String, Spoken>()
    private val firstSeen = mutableMapOf<Pair<Id, String>, Instant>()
    private val attempted = mutableSetOf<Pair<Id, String>>()
    private val firstFatigueSpokenAt = mutableMapOf<Id, Instant>()
    private val walked = mutableSetOf<Id>()
    private val blocked = mutableSetOf<Pair<Id, String>>()
    private val voiceOff = mutableSetOf<Id>()
    private val retryAfter = mutableMapOf<Pair<Id, String>, Instant>()
    private var inFlight: CoachingDecision? = null

    /** 복원 때 실제 발화 기록으로 제한을 되살린다. 발화 표시만 있고 로그가 아직 없으면 같은 신호의 안내를 보수적으로 막는다. */
    fun restore(
        signals: List<FatigueSignal>,
        logs: List<VoiceLog>,
    ) {
        val normalized = logs.map { if (it.phraseKey == "pace.first_km_overload") it.copy(phraseKey = FatiguePhrases.OVERLOAD) else it }
        normalized.filter { it.phraseKey in FatiguePhrases.VOICE }.sortedBy { it.at }.forEach { log ->
            val id = log.triggerSignalId ?: return@forEach
            onSpoken(CoachingDecision(log.phraseKey, CoachingPriority.FATIGUE, id, log.at, false), log.at)
        }
        signals.filter { it.spoken }.forEach { signal ->
            if (normalized.none { it.triggerSignalId == signal.id && it.phraseKey in FatiguePhrases.VOICE }) {
                blocked += signal.id to if (signal.kind == FatigueSignalKind.OVERLOAD) FatiguePhrases.OVERLOAD else fatigueKey(signal)
                if (signal.kind == FatigueSignalKind.OVERLOAD &&
                    signal.evidence[STOP_ADVICE] == 1.0
                ) {
                    blocked += signal.id to FatiguePhrases.STOP
                }
            }
        }
    }

    /** [now] tick에 [active](열린 신호) 중 하나에 대한 안내를 고른다. 없으면 null. 고른 안내는 결과가 올 때까지 다른 안내를 막는다. */
    fun decide(
        now: Instant,
        active: List<FatigueSignal>,
    ): CoachingDecision? {
        val available = candidates(now, active)
        available.forEach { (key, signal, _) -> firstSeen.putIfAbsent(signal.id to key, now) }
        if (inFlight != null) return null
        val decision = available.firstOrNull { allowed(now, it.first, it.second) } ?: return null
        val (key, signal, priority) = decision
        val first = attempted.add(signal.id to key)
        return CoachingDecision(
            phraseKey = key,
            priority = priority,
            triggerSignalId = signal.id,
            decidedAt = if (first) firstSeen.getValue(signal.id to key) else now,
            metronomeRequested = key == FatiguePhrases.CADENCE,
        ).also { inFlight = it }
    }

    fun onSpoken(
        decision: CoachingDecision,
        at: Instant,
    ) {
        if (inFlight == decision) inFlight = null
        attempted += decision.triggerSignalId to decision.phraseKey
        val state = spoken.getOrPut(decision.phraseKey) { Spoken() }
        state.lastAt = at
        state.count += 1
        when (decision.phraseKey) {
            FatiguePhrases.CADENCE, FatiguePhrases.UNSTABLE -> firstFatigueSpokenAt.putIfAbsent(decision.triggerSignalId, at)
            FatiguePhrases.WALK -> walked += decision.triggerSignalId
        }
    }

    /** 요청이 재생되지 않았다. 사용자가 음성을 껐으면 그 신호로 다시 요청하지 않고, 되풀이해도 소용없는 이유면 그 안내만 막는다. */
    fun onSkipped(
        decision: CoachingDecision,
        reason: SkipReason,
        at: Instant = decision.decidedAt,
    ) {
        if (inFlight == decision) inFlight = null
        when (reason) {
            SkipReason.VOICE_DISABLED -> {
                voiceOff += decision.triggerSignalId
            }

            SkipReason.REPEAT_SUPPRESSED, SkipReason.NO_SESSION, SkipReason.UNKNOWN_PHRASE -> {
                blocked +=
                    decision.triggerSignalId to decision.phraseKey
            }

            SkipReason.EXPIRED -> {
                Unit
            }

            // 만료는 계약대로 다음 tick에 재평가한다.
            SkipReason.STALE, SkipReason.IN_CALL, SkipReason.FOCUS_DENIED, SkipReason.TTS_UNAVAILABLE -> {
                retryAfter[decision.triggerSignalId to decision.phraseKey] = at.plusMillis(rules.samePhraseIntervalMs)
            }
        }
    }

    private fun candidates(
        now: Instant,
        active: List<FatigueSignal>,
    ): List<Triple<String, FatigueSignal, CoachingPriority>> =
        buildList {
            val overloads = active.filter { it.kind == FatigueSignalKind.OVERLOAD }
            overloads.filter { it.evidence[STOP_ADVICE] == 1.0 }.forEach { add(Triple(FatiguePhrases.STOP, it, CoachingPriority.STOP)) }
            overloads.forEach { add(Triple(FatiguePhrases.OVERLOAD, it, CoachingPriority.OVERLOAD)) }
            val fatigues = active.filter { it.kind == FatigueSignalKind.FATIGUE }
            fatigues.forEach { add(Triple(fatigueKey(it), it, CoachingPriority.FATIGUE)) }
            if (experience == Experience.NEW) {
                fatigues
                    .filter { signal ->
                        val first = firstFatigueSpokenAt[signal.id]
                        signal.id !in walked && first != null && Duration.between(first, now).toMillis() >= rules.walkAdviceAfterMs
                    }.forEach { add(Triple(FatiguePhrases.WALK, it, CoachingPriority.WALK)) }
            }
        }

    private fun allowed(
        now: Instant,
        key: String,
        signal: FatigueSignal,
    ): Boolean {
        if (signal.id in voiceOff || (signal.id to key) in blocked) return false
        if (retryAfter[signal.id to key]?.isAfter(now) == true) return false
        val state = spoken[key] ?: return true
        val max = if (key == FatiguePhrases.STOP) 1 else rules.samePhraseMaxCount
        if (state.count >= max) return false
        val last = state.lastAt ?: return true
        return Duration.between(last, now).toMillis() >= rules.samePhraseIntervalMs
    }

    private fun fatigueKey(signal: FatigueSignal): String =
        if (FatigueCauses.CADENCE_DROP in signal.causes ||
            FatigueCauses.PACE_SLOWDOWN in signal.causes
        ) {
            FatiguePhrases.CADENCE
        } else {
            FatiguePhrases.UNSTABLE
        }

    companion object {
        /** 과강도 신호 evidence 키. 1이면 멈춤 안내 조건(상한 초과 5분·불규칙, FR-023)이다. */
        const val STOP_ADVICE = "stopAdvice"
    }
}
