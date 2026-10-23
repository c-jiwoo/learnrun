package com.learnrun.core.domain.fatigue.coaching

import com.learnrun.core.domain.fatigue.CoachingDecision
import com.learnrun.core.domain.fatigue.CoachingPriority
import com.learnrun.core.domain.fatigue.FatiguePhrases
import com.learnrun.core.domain.fatigue.detect.FatigueCauses
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.VoiceLog
import com.learnrun.core.domain.tracking.SkipReason
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class CoachingPolicyTest {
    @Test
    fun `과강도에서 멈춤 조건이 새로 켜지면 그 시각부터 발화 기한을 센다`() {
        val policy = CoachingPolicy(Experience.CURRENT)
        val overload = signal(1, FatigueSignalKind.OVERLOAD)
        val first = policy.decide(at(0), listOf(overload))!!
        policy.onSpoken(first, at(0))
        val stop = overload.copy(evidence = mapOf(CoachingPolicy.STOP_ADVICE to 1.0))
        val next = policy.decide(at(180), listOf(stop))!!
        assertEquals(FatiguePhrases.STOP, next.phraseKey)
        assertEquals(at(180), next.decidedAt)
    }

    @Test
    fun `처음 1km 대체 문구의 발화도 복원 뒤 과강도 안내 횟수에 센다`() {
        val overload = signal(1, FatigueSignalKind.OVERLOAD).copy(spoken = true)
        val policy = CoachingPolicy(Experience.CURRENT)
        policy.restore(listOf(overload), listOf(VoiceLog(at(0), "pace.first_km_overload", "늦춰요", overload.id, false, overload.ruleVersion)))
        assertNull(policy.decide(at(5), listOf(overload)))
        assertEquals(FatiguePhrases.OVERLOAD, policy.speak(90, overload)!!.phraseKey)
        policy.speak(180, overload)
        assertNull(policy.decide(at(270), listOf(overload)))
    }

    @Test
    fun `복원한 발화 로그로 같은 문구의 간격과 횟수 제한을 유지한다`() {
        val fatigue = signal(1).copy(spoken = true)
        val log = VoiceLog(at(0), FatiguePhrases.CADENCE, "박자", fatigue.id, true, fatigue.ruleVersion)
        val policy = CoachingPolicy(Experience.CURRENT)
        policy.restore(listOf(fatigue), listOf(log))
        assertNull(policy.decide(at(5), listOf(fatigue)))
        val repeated = policy.speak(90, fatigue)!!
        assertEquals(FatiguePhrases.CADENCE, repeated.phraseKey)
        assertEquals(at(90), repeated.decidedAt)
        policy.speak(180, fatigue)
        assertNull(policy.decide(at(270), listOf(fatigue)))
    }

    @Test
    fun `모든 건너뜀 사유를 처리하고 일시 실패는 90초 뒤에만 다시 요청한다`() {
        SkipReason.entries.forEach { reason ->
            val policy = CoachingPolicy(Experience.CURRENT)
            val fatigue = signal(1)
            val decision = policy.decide(at(0), listOf(fatigue))!!
            policy.onSkipped(decision, reason, at(10))
            when (reason) {
                SkipReason.EXPIRED -> {
                    assertEquals(at(15), policy.decide(at(15), listOf(fatigue))!!.decidedAt)
                }

                SkipReason.STALE, SkipReason.IN_CALL, SkipReason.FOCUS_DENIED, SkipReason.TTS_UNAVAILABLE -> {
                    assertNull(policy.decide(at(15), listOf(fatigue)), reason.name)
                    assertNull(policy.decide(at(99), listOf(fatigue)), reason.name)
                    assertEquals(at(100), policy.decide(at(100), listOf(fatigue))!!.decidedAt)
                }

                SkipReason.VOICE_DISABLED, SkipReason.REPEAT_SUPPRESSED, SkipReason.NO_SESSION, SkipReason.UNKNOWN_PHRASE -> {
                    assertNull(policy.decide(at(1000), listOf(fatigue)), reason.name)
                }
            }
        }
    }

    @Test
    fun `피로 안내의 재시도 대기는 새 과강도 멈춤 안내를 막지 않는다`() {
        val policy = CoachingPolicy(Experience.CURRENT)
        val fatigue = signal(1)
        policy.onSkipped(policy.decide(at(0), listOf(fatigue))!!, SkipReason.FOCUS_DENIED)
        val overload = signal(2, FatigueSignalKind.OVERLOAD, evidence = mapOf(CoachingPolicy.STOP_ADVICE to 1.0))
        assertEquals(FatiguePhrases.STOP, policy.decide(at(5), listOf(fatigue, overload))!!.phraseKey)
    }

    private val start = Instant.parse("2026-10-20T06:15:00Z")

    private fun at(seconds: Long): Instant = start.plusSeconds(seconds)

    private fun signal(
        n: Int,
        kind: FatigueSignalKind = FatigueSignalKind.FATIGUE,
        causes: List<String> = listOf(FatigueCauses.CADENCE_DROP, FatigueCauses.PACE_SLOWDOWN),
        evidence: Map<String, Double> = emptyMap(),
    ) = FatigueSignal(
        id = Id(UUID.fromString("00000000-0000-4000-8000-%012d".format(n))),
        kind = kind,
        startedAt = start.minusSeconds(120),
        endedAt = null,
        causes = causes,
        evidence = evidence,
        sensitive = false,
        spoken = false,
        ruleVersion = "fatigue-1.1.0",
    )

    private fun CoachingPolicy.speak(
        seconds: Long,
        vararg active: FatigueSignal,
    ): CoachingDecision? = decide(at(seconds), active.toList())?.also { onSpoken(it, at(seconds)) }

    @Test
    fun `케이던스 하락 신호는 박자 문구와 메트로놈 요청이고 판정 시각은 신호를 처음 본 tick이다`() {
        val policy = CoachingPolicy(Experience.CURRENT)

        val decision = policy.decide(at(0), listOf(signal(1)))!!

        assertEquals(FatiguePhrases.CADENCE, decision.phraseKey)
        assertEquals(CoachingPriority.FATIGUE, decision.priority)
        assertTrue(decision.metronomeRequested)
        assertEquals(signal(1).id, decision.triggerSignalId)
        assertEquals(at(0), decision.decidedAt)
    }

    @Test
    fun `케이던스 없이 페이스 저하만 있어도 박자 문구, 흔들림뿐이면 호흡 문구이고 메트로놈은 없다`() {
        val slowdown = CoachingPolicy(Experience.CURRENT).decide(at(0), listOf(signal(1, causes = listOf(FatigueCauses.PACE_SLOWDOWN))))!!
        val unstable = CoachingPolicy(Experience.CURRENT).decide(at(0), listOf(signal(2, causes = listOf(FatigueCauses.PACE_UNSTABLE))))!!

        assertEquals(FatiguePhrases.CADENCE, slowdown.phraseKey)
        assertTrue(slowdown.metronomeRequested)
        assertEquals(FatiguePhrases.UNSTABLE, unstable.phraseKey)
        assertFalse(unstable.metronomeRequested)
    }

    @Test
    fun `같은 안내는 Spoken 시각 기준 90초 간격, 한 달리기 3회까지다`() {
        val policy = CoachingPolicy(Experience.CURRENT)
        val fatigue = signal(1)

        policy.speak(0, fatigue)!!
        assertNull(policy.decide(at(60), listOf(fatigue)))
        assertEquals(FatiguePhrases.CADENCE, policy.speak(90, fatigue)!!.phraseKey)
        assertEquals(FatiguePhrases.CADENCE, policy.speak(180, fatigue)!!.phraseKey)
        assertNull(policy.decide(at(270), listOf(fatigue)))
        assertNull(policy.decide(at(600), listOf(signal(2))))
    }

    @Test
    fun `한 tick에 하나만, 과강도가 피로보다 먼저이고 결과가 오기 전에는 다음 안내를 고르지 않는다`() {
        val policy = CoachingPolicy(Experience.CURRENT)
        val fatigue = signal(1)
        val overload = signal(2, kind = FatigueSignalKind.OVERLOAD, causes = listOf(FatigueCauses.HR_OVER_LIMIT))

        val first = policy.decide(at(0), listOf(fatigue, overload))!!
        assertEquals(FatiguePhrases.OVERLOAD, first.phraseKey)
        assertNull(policy.decide(at(5), listOf(fatigue, overload)))

        policy.onSpoken(first, at(2))
        assertEquals(FatiguePhrases.CADENCE, policy.decide(at(5), listOf(fatigue, overload))!!.phraseKey)
    }

    @Test
    fun `처음 달려요 사용자는 첫 피로 안내 뒤 2분이 지나도 신호가 열려 있으면 걷기를 한 번 권한다`() {
        val policy = CoachingPolicy(Experience.NEW)
        val fatigue = signal(1)

        policy.speak(0, fatigue)
        assertEquals(FatiguePhrases.CADENCE, policy.speak(90, fatigue)!!.phraseKey)
        // 120초: 박자 문구는 90초 간격에 막히고, 첫 안내 뒤 2분이 지나 걷기를 권한다.
        val walk = policy.decide(at(120), listOf(fatigue))!!
        assertEquals(FatiguePhrases.WALK, walk.phraseKey)
        assertEquals(CoachingPriority.WALK, walk.priority)
        policy.onSpoken(walk, at(120))

        assertEquals(FatiguePhrases.CADENCE, policy.speak(180, fatigue)!!.phraseKey)
        assertNull(policy.decide(at(240), listOf(fatigue)))
    }

    @Test
    fun `경험이 NEW가 아니면 걷기를 권하지 않는다`() {
        val policy = CoachingPolicy(Experience.CURRENT)
        val fatigue = signal(1)

        policy.speak(0, fatigue)
        policy.speak(90, fatigue)

        assertNull(policy.decide(at(120), listOf(fatigue)))
    }

    @Test
    fun `멈춤 조건이면 멈춤을 가장 먼저, 한 번만 말한다`() {
        val policy = CoachingPolicy(Experience.CURRENT)
        val overload =
            signal(
                1,
                kind = FatigueSignalKind.OVERLOAD,
                causes = listOf(FatigueCauses.HR_OVER_LIMIT),
                evidence = mapOf(CoachingPolicy.STOP_ADVICE to 1.0),
            )

        assertEquals(FatiguePhrases.STOP, policy.speak(0, overload)!!.phraseKey)
        assertEquals(FatiguePhrases.OVERLOAD, policy.speak(5, overload)!!.phraseKey)
        assertNull(policy.decide(at(600), listOf(overload))?.takeIf { it.phraseKey == FatiguePhrases.STOP })
    }

    @Test
    fun `처음 1km 과강도도 과강도 문구로 요청한다`() {
        val overload = signal(1, kind = FatigueSignalKind.OVERLOAD, causes = listOf(FatigueCauses.HR_OVER_LIMIT))

        assertEquals(FatiguePhrases.OVERLOAD, CoachingPolicy(Experience.CURRENT).decide(at(0), listOf(overload))!!.phraseKey)
    }

    @Test
    fun `만료로 건너뛰면 다음 tick에 다시 고르고 판정 시각은 그 tick이다`() {
        val policy = CoachingPolicy(Experience.CURRENT)
        val fatigue = signal(1)

        policy.onSkipped(policy.decide(at(0), listOf(fatigue))!!, SkipReason.EXPIRED)
        val retry = policy.decide(at(5), listOf(fatigue))!!

        assertEquals(at(5), retry.decidedAt)
    }

    @Test
    fun `음성을 껐으면 그 신호로 다시 요청하지 않는다`() {
        val policy = CoachingPolicy(Experience.CURRENT)
        val fatigue = signal(1)

        policy.onSkipped(policy.decide(at(0), listOf(fatigue))!!, SkipReason.VOICE_DISABLED)

        assertNull(policy.decide(at(200), listOf(fatigue)))
    }
}
