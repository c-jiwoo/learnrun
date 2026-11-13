package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/** 음성 요청과 실제 재생 결과를 분리해 반복·공백·안내 충돌을 검증한다. */
class PaceCoachDeliveryTest {
    private val target = PaceRange(420.0, 450.0)
    private val cues = PaceCue.entries.toSet()

    private fun tick(
        coach: PaceCoach,
        second: Int,
        pace: Double? = 400.0,
        allow: Boolean = true,
    ): List<GuidanceRequest> = coach.update(second * 1_000L, pace, target, 2_000.0, cues, false, allowRequests = allow).requests

    private fun spoken(
        coach: PaceCoach,
        request: GuidanceRequest,
        second: Int,
    ) = coach.onGuidanceResult(request, GuidanceResult.Spoken(GuidanceTicket(1), Instant.EPOCH, request.phraseKey), second * 1_000L)

    private fun skipped(
        coach: PaceCoach,
        request: GuidanceRequest,
        second: Int,
    ) = coach.onGuidanceResult(request, GuidanceResult.Skipped(GuidanceTicket(1), SkipReason.EXPIRED), second * 1_000L)

    @Test
    fun `실제 재생 시각부터 빠름 60초를 센다`() {
        val coach = PaceCoach()
        val request = (0..9).flatMap { tick(coach, it) }.single()
        (10..13).forEach { assertTrue(tick(coach, it).isEmpty()) }
        spoken(coach, request, 13)
        assertTrue((14..72).flatMap { tick(coach, it) }.isEmpty())
        assertEquals(TrackingPhrases.FAST, tick(coach, 73).single().phraseKey)
    }

    @Test
    fun `만료된 빠름은 발화로 세지 않고 20초 뒤 재시도한다`() {
        val coach = PaceCoach()
        val request = (0..9).flatMap { tick(coach, it) }.single()
        skipped(coach, request, 10)
        assertTrue((10..29).flatMap { tick(coach, it) }.isEmpty())
        assertEquals(TrackingPhrases.FAST, tick(coach, 30).single().phraseKey)
    }

    @Test
    fun `응답을 잃어도 큐에 매초 요청하지 않고 만료 뒤 간격을 두어 재시도한다`() {
        val coach = PaceCoach()
        val requested = (0..50).mapNotNull { second -> tick(coach, second).singleOrNull()?.let { second } }
        assertEquals(listOf(9, 37), requested)
    }

    @Test
    fun `재생 전 느림으로 바뀌면 이전 빠름 안내를 폐기한다`() {
        val coach = PaceCoach()
        val request = (0..9).flatMap { tick(coach, it) }.single()
        assertTrue(request.isStillValid!!.invoke())
        tick(coach, 10, 500.0)
        assertFalse(request.isStillValid!!.invoke())
    }

    @Test
    fun `멈춤과 재출발 사이의 오래된 요청은 다시 유효해지지 않는다`() {
        val coach = PaceCoach()
        val request = (0..9).flatMap { tick(coach, it) }.single()
        tick(coach, 10, null)
        assertFalse(request.isStillValid!!.invoke())
        (11..30).forEach { tick(coach, it) }
        assertFalse(request.isStillValid!!.invoke())
    }

    @Test
    fun `결과 없는 요청도 멈춤에서 폐기하고 재출발 확정 직후 다시 안내한다`() {
        val coach = PaceCoach()
        val request = (0..9).flatMap { tick(coach, it) }.single()
        tick(coach, 10, null)
        assertTrue((11..19).flatMap { tick(coach, it) }.isEmpty())
        assertEquals(TrackingPhrases.FAST, tick(coach, 20).single().phraseKey)
        assertFalse(request.isStillValid!!.invoke())
    }

    @Test
    fun `큐 스레드는 엔진의 재생 허용 스냅샷으로 음소거와 신호 공백을 확인한다`() {
        val coach = PaceCoach()
        val request = (0..9).flatMap { tick(coach, it) }.single()
        val queue =
            java.util.concurrent.Executors
                .newSingleThreadExecutor()
        try {
            assertTrue(queue.submit<Boolean> { request.isStillValid!!.invoke() }.get())
            coach.muted = true
            assertFalse(queue.submit<Boolean> { request.isStillValid!!.invoke() }.get())
            coach.muted = false
            assertTrue(queue.submit<Boolean> { request.isStillValid!!.invoke() }.get())
            tick(coach, 10, null)
            assertFalse(queue.submit<Boolean> { request.isStillValid!!.invoke() }.get())
        } finally {
            queue.shutdownNow()
        }
    }

    @Test
    fun `느린 상태의 큰 흔들림보다 느림 교정을 우선하고 60초마다 반복한다`() {
        val coach = PaceCoach()
        val keys = mutableListOf<Pair<Int, String>>()
        (0..100).forEach { second ->
            tick(coach, second, if (second / 15 % 2 == 0) 480.0 else 540.0).forEach {
                keys += second to it.phraseKey
                spoken(coach, it, second)
            }
        }
        assertEquals(listOf(14 to TrackingPhrases.SLOW_EXIT, 74 to TrackingPhrases.SLOW_EXIT), keys)
    }

    @Test
    fun `빠른 상태의 큰 흔들림도 흔들림 대신 빠름 교정을 고른다`() {
        val coach = PaceCoach()
        val keys =
            (0..100)
                .flatMap { second ->
                    tick(coach, second, if (second / 15 % 2 == 0) 330.0 else 390.0).onEach { spoken(coach, it, second) }
                }.map { it.phraseKey }
        assertEquals(listOf(TrackingPhrases.FAST, TrackingPhrases.FAST), keys)
    }

    @Test
    fun `다른 안내를 들은 직후 대기 중인 페이스 안내는 유효하지 않다`() {
        val coach = PaceCoach()
        val request = (0..9).flatMap { tick(coach, it) }.single()
        coach.noteOtherGuidance(9_000)
        assertFalse(request.isStillValid!!.invoke())
        skipped(coach, request, 9)
        assertTrue((10..28).flatMap { tick(coach, it) }.isEmpty())
        assertEquals(TrackingPhrases.FAST, tick(coach, 29).single().phraseKey)
    }

    @Test
    fun `재생 실패한 복귀 안내는 조건이 유지되면 다시 요청한다`() {
        val coach = PaceCoach()
        val exit = (0..14).flatMap { tick(coach, it, 500.0) }.single()
        spoken(coach, exit, 14)
        val back = (15..34).flatMap { tick(coach, it, 440.0) }.single()
        assertEquals(TrackingPhrases.BACK_IN_RANGE, back.phraseKey)
        skipped(coach, back, 34)
        assertTrue((35..53).flatMap { tick(coach, it, 440.0) }.isEmpty())
        assertEquals(TrackingPhrases.BACK_IN_RANGE, tick(coach, 54, 440.0).single().phraseKey)
    }

    @Test
    fun `카운트다운으로 요청을 막아도 안내한 것으로 처리하지 않는다`() {
        val coach = PaceCoach()
        assertTrue((0..30).flatMap { tick(coach, it, allow = false) }.isEmpty())
        assertEquals(TrackingPhrases.FAST, tick(coach, 31).single().phraseKey)
    }

    private fun fatigue(ended: Boolean = false) =
        FatigueSignal(
            Id(UUID(0, 1)),
            FatigueSignalKind.FATIGUE,
            Instant.EPOCH,
            if (ended) Instant.EPOCH.plusSeconds(200) else null,
            emptyList(),
            emptyMap(),
            false,
            false,
            "test",
        )

    @Test
    fun `피로 신호가 열려 있으면 60초가 지나도 가속하지 않고 닫힌 뒤 여유 시간을 둔다`() {
        val coach = PaceCoach()
        coach.onFatigueSignal(fatigue(), 0)
        assertTrue((0..199).flatMap { tick(coach, it, 500.0) }.isEmpty())
        coach.onFatigueSignal(fatigue(ended = true), 200_000)
        assertTrue((200..259).flatMap { tick(coach, it, 500.0) }.isEmpty())
        assertEquals(TrackingPhrases.SLOW_EXIT, tick(coach, 260, 500.0).single().phraseKey)
    }

    @Test
    fun `대기 요청을 복원해도 발화로 세지 않고 유효한 페이스를 새로 확인한다`() {
        val coach = PaceCoach()
        (0..9).forEach { tick(coach, it) }
        val restored = PaceCoach().apply { restore(coach.encode()) }
        assertTrue((10..18).flatMap { tick(restored, it) }.isEmpty())
        assertEquals(TrackingPhrases.FAST, tick(restored, 19).single().phraseKey)
    }

    @Test
    fun `복원한 피로 상태도 가속 안내를 막는다`() {
        val original = PaceCoach().apply { onFatigueSignal(fatigue(), 0) }
        val restored = PaceCoach().apply { restore(original.encode()) }
        assertTrue((0..100).flatMap { tick(restored, it, 500.0) }.isEmpty())
    }

    @Test
    fun `음소거하면 재생 직전 요청도 무효다`() {
        val coach = PaceCoach()
        val request = (0..9).flatMap { tick(coach, it) }.single()
        coach.muted = true
        assertFalse(request.isStillValid!!.invoke())
    }

    @Test
    fun `실제로 재생된 결과가 늦게 도착해도 60초 반복 간격을 남긴다`() {
        val coach = PaceCoach()
        val request = (0..9).flatMap { tick(coach, it) }.single()
        (10..17).forEach { tick(coach, it) }
        spoken(coach, request, 18)
        assertTrue((18..77).flatMap { tick(coach, it) }.isEmpty())
        assertEquals(TrackingPhrases.FAST, tick(coach, 78).single().phraseKey)
    }

    @Test
    fun `과거 발화 결과가 최신 문구와 다른 안내의 간격을 되돌리지 않는다`() {
        val coach = PaceCoach()
        val fast = GuidanceRequest(TrackingPhrases.FAST, GuidanceSource.TRACKING)
        coach.onStarted(fast, 100_000)
        coach.noteOtherGuidance(150_000)
        coach.onStarted(fast, 50_000)
        coach.noteOtherGuidance(40_000)
        assertTrue((150..169).flatMap { tick(coach, it) }.isEmpty())
        assertEquals(TrackingPhrases.FAST, tick(coach, 170).single().phraseKey)
    }

    @Test
    fun `복귀 뒤 늦게 받은 과거 느림 발화는 복귀 상태를 되돌리지 않는다`() {
        val coach = PaceCoach()
        val slow = (0..14).flatMap { tick(coach, it, 500.0) }.single()
        spoken(coach, slow, 14)
        val back = (15..34).flatMap { tick(coach, it, 440.0) }.single()
        assertEquals(TrackingPhrases.BACK_IN_RANGE, back.phraseKey)
        spoken(coach, back, 34)
        spoken(coach, slow, 14)
        assertTrue((35..49).flatMap { tick(coach, it, 500.0) }.isEmpty())
        val arrival = (50..59).flatMap { tick(coach, it, 440.0) }.single()
        assertEquals(TrackingPhrases.IN_RANGE, arrival.phraseKey)
    }

    @Test
    fun `이전 버전의 느림 안내 상태도 복원 직후 반복하지 않는다`() {
        val coach =
            PaceCoach().apply {
                restore("""{"confirmed":"SLOW","slowExitSpoken":true,"lastPaceCueMs":10000}""")
            }
        assertTrue((20..69).flatMap { tick(coach, it, 500.0) }.isEmpty())
        assertEquals(TrackingPhrases.SLOW_EXIT, tick(coach, 70, 500.0).single().phraseKey)
    }
}
