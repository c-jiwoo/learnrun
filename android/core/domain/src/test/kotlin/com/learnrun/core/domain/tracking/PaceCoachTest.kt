package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T058: 페이스 상태 판정과 안내(FR-017~020, research 6절). 목표 7:00~7:30/km.
class PaceCoachTest {
    private val target = PaceRange(420.0, 450.0)
    private val allCues = PaceCue.entries.toSet()

    private class Spoken(
        val second: Int,
        val request: GuidanceRequest,
    )

    /** 초마다 페이스(초/km)를 넣는다. 거리는 [startDistance]에서 페이스대로 늘린다. */
    private fun run(
        paces: List<Double?>,
        startDistance: Double = 2_000.0,
        cues: Set<PaceCue> = allCues,
        goalCompletedAt: Int? = null,
        coach: PaceCoach = PaceCoach(),
        target: PaceRange? = this.target,
        // 0초의 이동 시간. 기본은 처음 3분이 지난 뒤라 이탈 안내 제한에 걸리지 않는다.
        movingStartMs: Long = 600_000,
    ): Pair<List<Spoken>, List<Pair<Int, PaceState>>> {
        var distance = startDistance
        val spoken = mutableListOf<Spoken>()
        val confirmed = mutableListOf<Pair<Int, PaceState>>()
        paces.forEachIndexed { second, pace ->
            pace?.let { distance += 1_000 / it }
            val out =
                coach.update(
                    second * 1_000L,
                    pace,
                    target,
                    distance,
                    cues,
                    goalCompletedAt?.let { second >= it } == true,
                    movingStartMs + second * 1_000L,
                )
            out.newlyConfirmed?.let { confirmed += second to it }
            out.requests.forEach {
                spoken += Spoken(second, it)
                coach.onGuidanceResult(
                    it,
                    GuidanceResult.Spoken(GuidanceTicket(second.toLong()), java.time.Instant.EPOCH, it.phraseKey),
                    second * 1_000L,
                )
            }
        }
        return spoken to confirmed
    }

    private fun keys(spoken: List<Spoken>) = spoken.map { it.request.phraseKey }

    @Test
    fun `처음 1km 안에 빠름이 확정되면 초반에는 조금 천천히 달리세요를 한 번 말한다`() {
        val (spoken, confirmed) = run(List(30) { 330.0 }, startDistance = 0.0)

        assertEquals(listOf(9 to PaceState.FAST), confirmed)
        assertEquals(listOf(TrackingPhrases.FIRST_KM), keys(spoken))
        // 확정과 요청이 같은 tick이다.
        assertEquals(9, spoken.single().second)
    }

    @Test
    fun `빠름이 10초 이어지면 속도를 조금 줄이세요, 90초 이어지면 60초 간격으로 두 번이다`() {
        val (spoken, _) = run(List(90) { 400.0 })

        assertEquals(listOf(TrackingPhrases.FAST, TrackingPhrases.FAST), keys(spoken))
        assertEquals(listOf(9, 69), spoken.map { it.second })
    }

    @Test
    fun `범위 밖에서 범위 안으로 10초 머물면 좋아요, 지금 속도를 유지하세요`() {
        val (spoken, _) = run(List(20) { 400.0 } + List(20) { 435.0 })

        assertEquals(listOf(TrackingPhrases.FAST, TrackingPhrases.IN_RANGE), keys(spoken))
    }

    @Test
    fun `범위 안에서 범위 폭만큼 두 차례 오르내리면 일정한 속도로 달리세요가 나온다`() {
        val paces = List(15) { 420.0 } + List(15) { 450.0 } + List(15) { 420.0 } + List(15) { 450.0 }

        val (spoken, _) = run(paces)

        assertTrue(TrackingPhrases.SWAY in keys(spoken), keys(spoken).toString())
        assertTrue(TrackingPhrases.FAST !in keys(spoken))
    }

    @Test
    fun `빠르다가 편하게 달리는 재생 스트림은 빠름 뒤 범위 안 안내다`() {
        val track = TrackReplaySource.load(ReplayStream.SPRINT_THEN_EASY)
        val paces = track.fixes.map { 1_000 / it.speedMps!! }.toList()

        val (spoken, _) = run(paces, startDistance = 0.0)

        assertEquals(listOf(TrackingPhrases.FIRST_KM, TrackingPhrases.FAST, TrackingPhrases.IN_RANGE), keys(spoken))
    }

    // T191: 느린 쪽 이탈·복귀(FR-018·FR-020, 2026-11-04). 느린 쪽 경계 450, 여유 5초라 455보다 느리면 이탈, 445 이하면 깊은 범위 안이다.
    @Test
    fun `처음 3분에는 느려도 이탈 안내가 없다`() {
        val (spoken, confirmed) = run(List(120) { 500.0 }, movingStartMs = 0)

        assertEquals(listOf(9 to PaceState.SLOW), confirmed)
        assertEquals(emptyList<String>(), keys(spoken))
    }

    @Test
    fun `느린 쪽 여유 밖이 15초 이어지면 안내하고 지속되면 60초 뒤 다시 말한다`() {
        val (spoken, confirmed) = run(List(120) { 470.0 })

        assertEquals(listOf(9 to PaceState.SLOW), confirmed)
        assertEquals(listOf(TrackingPhrases.SLOW_EXIT, TrackingPhrases.SLOW_EXIT), keys(spoken))
        assertEquals(listOf(14, 74), spoken.map { it.second })
    }

    @Test
    fun `이탈 뒤 여유 안쪽으로 10초 돌아오면 복귀를 안내한다`() {
        val (spoken, _) = run(List(30) { 470.0 } + List(30) { 440.0 })

        assertEquals(listOf(TrackingPhrases.SLOW_EXIT, TrackingPhrases.BACK_IN_RANGE), keys(spoken))
        assertEquals(listOf(14, 39), spoken.map { it.second })
    }

    @Test
    fun `느린 쪽 경계 근처를 들락날락하면 아무 말도 하지 않는다`() {
        // 452(범위 밖이지만 여유 안)와 448(범위 안이지만 깊지 않음)을 12초씩 오간다.
        val paces = (0 until 240).map { if ((it / 12) % 2 == 0) 452.0 else 448.0 }
        val (spoken, confirmed) = run(paces)

        assertTrue(confirmed.size > 4, confirmed.toString())
        assertEquals(emptyList<String>(), keys(spoken))
    }

    @Test
    fun `도달 안내는 앞 페이스 안내와 20초 간격을 지킨다`() {
        // 9초에 속도를 조금 줄이세요, 24초에 범위 안 확정. 20초 간격 때문에 29초에 좋아요, 지금 속도를 유지하세요.
        val (spoken, _) = run(List(15) { 400.0 } + List(30) { 440.0 })

        assertEquals(listOf(TrackingPhrases.FAST, TrackingPhrases.IN_RANGE), keys(spoken))
        assertEquals(listOf(9, 29), spoken.map { it.second })
    }

    @Test
    fun `008 안내 뒤 60초 동안은 이탈 안내를 미룬다`() {
        val coach = PaceCoach().apply { noteFatigue(5_000) }
        val (spoken, _) = run(List(90) { 470.0 }, coach = coach)

        assertEquals(listOf(TrackingPhrases.SLOW_EXIT), keys(spoken))
        assertEquals(65, spoken.single().second)
    }

    @Test
    fun `느림 안내를 켜지 않은 정책은 이탈 안내가 없다`() {
        val (spoken, _) = run(List(60) { 470.0 } + List(30) { 440.0 }, cues = setOf(PaceCue.FAST, PaceCue.IN_RANGE))

        assertEquals(listOf(TrackingPhrases.IN_RANGE), keys(spoken))
    }

    // T190: 코칭 음소거(FR-041).
    @Test
    fun `음소거면 상태는 확정하고 안내는 하지 않으며 이어 달리기에도 유지한다`() {
        val coach = PaceCoach().apply { muted = true }
        val (spoken, confirmed) = run(List(30) { 400.0 } + List(40) { 470.0 }, coach = coach)
        val restored = PaceCoach().apply { restore(coach.encode()) }

        assertEquals(listOf(9 to PaceState.FAST, 39 to PaceState.SLOW), confirmed)
        assertEquals(emptyList<String>(), keys(spoken))
        assertTrue(restored.muted)
    }

    @Test
    fun `목표를 채운 뒤에는 페이스 안내를 요청하지 않는다`() {
        val (spoken, _) = run(List(40) { 400.0 }, goalCompletedAt = 5)

        assertEquals(emptyList<String>(), keys(spoken))
    }

    @Test
    fun `요청에는 7초 만료와 재생 직전 상태 재확인이 들어 있다`() {
        val coach = PaceCoach()
        val request = (0 until 10).flatMap { coach.update(it * 1_000L, 400.0, target, 3_000.0, allCues, false).requests }.single()

        assertEquals(7_000L, request.expiresAfterMs)
        assertNotNull(request.isStillValid)
        assertEquals(true, request.isStillValid!!.invoke())
        // 상태가 범위 안으로 바뀌면 재생 직전 확인에서 버려진다.
        (10 until 20).forEach { coach.update(it * 1_000L, 435.0, target, 3_000.0, allCues, false) }
        assertEquals(false, request.isStillValid!!.invoke())
    }

    @Test
    fun `켜지 않은 안내나 목표 페이스가 없으면 요청하지 않는다`() {
        assertEquals(emptyList<String>(), keys(run(List(30) { 400.0 }, cues = emptySet()).first))
        assertEquals(emptyList<String>(), keys(run(List(30) { 400.0 }, target = null).first))
    }

    @Test
    fun `페이스가 끊긴 공백 뒤에는 10초를 처음부터 다시 센다`() {
        // 빠름 5초, 신호등에서 60초 멈춤(페이스 없음), 다시 빠름 20초. 공백 전 5초와 공백 시간을 확정 시간에 넣지 않는다.
        val paces = List<Double?>(5) { 400.0 } + List<Double?>(60) { null } + List<Double?>(20) { 400.0 }

        val (spoken, confirmed) = run(paces)

        assertEquals(listOf(74 to PaceState.FAST), confirmed)
        assertEquals(listOf(74), spoken.map { it.second })
    }

    @Test
    fun `이어 달리기 뒤에도 60초 반복 금지를 지킨다`() {
        val first = PaceCoach()
        run(List(30) { 400.0 }, coach = first)
        val restored = PaceCoach().apply { restore(first.encode()) }

        // 9초에 말했으므로 이어 간 뒤 50초까지는 다시 말하지 않는다.
        val out = (30 until 60).flatMap { restored.update(it * 1_000L, 400.0, target, 3_000.0, allCues, false).requests }

        assertEquals(emptyList<GuidanceRequest>(), out)
    }
}
