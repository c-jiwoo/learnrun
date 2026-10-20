package com.learnrun.feature.tracking.audio

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.InMemoryPhraseRegistry
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.GuidanceSource
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.SkipReason
import com.learnrun.core.fixtures.tracking.ReplayClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T017: 음성 큐 우선순위·끊기·밀린 요청 처리·로그(contracts/voice-guidance.md).
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceGuidanceQueueTest {
    /** 문장마다 [durationMs] 동안 말하는 fake. [stop]이 오면 그 문장을 끊는다. */
    private class FakeOutput(
        private val scope: TestScope,
    ) : VoiceOutput {
        var durationMs = 2_000L
        var nextOutcome: SpeakOutcome? = null
        val spoken = mutableListOf<String>()
        private var current: CompletableDeferred<Unit>? = null

        override suspend fun speak(
            text: String,
            onStarted: () -> Unit,
        ): SpeakOutcome {
            nextOutcome?.let {
                nextOutcome = null
                return it
            }
            onStarted()
            spoken += text
            val done = CompletableDeferred<Unit>()
            current = done
            val interrupted = withTimeoutOrNull(durationMs) { done.await() } != null
            current = null
            return if (interrupted) SpeakOutcome.INTERRUPTED else SpeakOutcome.DONE
        }

        override fun stop() {
            current?.complete(Unit)
        }
    }

    private class Harness(
        val test: TestScope,
    ) {
        val clock = ReplayClock()
        val output = FakeOutput(test)
        val registry =
            InMemoryPhraseRegistry().apply {
                listOf(
                    "pace.fast",
                    "pace.in_range",
                    "split.km",
                    "interval.switch",
                    "fatigue.overload",
                    "assessment.start",
                    "wind.headwind",
                    "battery.low",
                ).forEach { register(it, if (it == "split.km") "{km}킬로, 남은 {remaining}이에요" else "$it 이에요", CoachChannel.VOICE) }
            }
        var active = true

        // null이면 설정을 아직 읽지 못한 상태다. 그때는 [loaded]가 채워질 때까지 재생을 미룬다.
        var enabled: Boolean? = true
        val loaded = CompletableDeferred<Boolean>()
        val loopScope = CoroutineScope(StandardTestDispatcher(test.testScheduler))
        val queue =
            VoiceGuidanceQueue(
                phrases = registry,
                output = output,
                clock = clock,
                elapsedMs = { test.testScheduler.currentTime },
                scope = loopScope,
                sessionActive = { active },
                voiceEnabled = { enabled },
                awaitVoiceEnabled = { loaded.await() },
                ruleVersion = "tracking-1",
            )
        val results = mutableMapOf<GuidanceTicket, GuidanceResult>()

        init {
            queue.results.onEach { results[it.ticket] = it }.launchIn(loopScope)
            queue.start()
        }

        fun request(
            key: String,
            source: GuidanceSource,
            expiresAfterMs: Long? = null,
            priority: Int? = null,
            interruptLower: Boolean = false,
            dedupeKey: String? = null,
            isStillValid: (() -> Boolean)? = null,
            refreshArgs: (() -> Map<String, String>)? = null,
        ): GuidanceTicket =
            queue.request(
                GuidanceRequest(
                    phraseKey = key,
                    source = source,
                    priority = priority,
                    interruptLower = interruptLower,
                    expiresAfterMs = expiresAfterMs,
                    dedupeKey = dedupeKey,
                    isStillValid = isStillValid,
                    refreshArgs = refreshArgs,
                ),
            )

        fun spokenKeys(): List<String> = output.spoken.map { it.removeSuffix(" 이에요") }

        fun close() = loopScope.cancel()
    }

    private fun harness(block: suspend TestScope.(Harness) -> Unit) =
        runTest {
            val h = Harness(this)
            try {
                h.test.runCurrent()
                block(h)
            } finally {
                h.close()
            }
        }

    @Test
    fun `우선순위가 작은 것부터, 같으면 먼저 온 순서로 한 문장씩 재생한다`() =
        harness { h ->
            // 맞바람 안내가 재생되는 동안 다른 요청이 쌓인다.
            h.request("wind.headwind", GuidanceSource.TRACKING, priority = 4)
            // 큐는 비어 있다 깨어나면 50ms 동안 같은 tick 요청을 모은 뒤 재생을 시작한다.
            advanceTimeBy(100)
            h.request("battery.low", GuidanceSource.TRACKING, priority = 4)
            h.request("pace.fast", GuidanceSource.TRACKING)
            h.request("fatigue.overload", GuidanceSource.FATIGUE)
            h.request("interval.switch", GuidanceSource.INTERVAL)
            h.request("assessment.start", GuidanceSource.ASSESSMENT)
            advanceTimeBy(20_000)

            assertEquals(
                listOf("wind.headwind", "assessment.start", "interval.switch", "fatigue.overload", "pace.fast", "battery.low"),
                h.spokenKeys(),
            )
        }

    @Test
    fun `INTERVAL 전환만 재생 중인 낮은 우선순위 발화를 끊는다`() =
        harness { h ->
            h.output.durationMs = 3_000
            h.request("pace.fast", GuidanceSource.TRACKING)
            advanceTimeBy(100)
            // FATIGUE가 interruptLower를 보내도 무시한다.
            h.request("fatigue.overload", GuidanceSource.FATIGUE, interruptLower = true)
            advanceTimeBy(500)
            assertEquals(listOf("pace.fast"), h.spokenKeys())

            h.request("interval.switch", GuidanceSource.INTERVAL, interruptLower = true)
            runCurrent()

            // 3초 문장이 끝나기 전(0.6초)에 전환 안내가 끊고 들어간다.
            assertEquals(listOf("pace.fast", "interval.switch"), h.spokenKeys())
            assertEquals(600L, testScheduler.currentTime)
        }

    @Test
    fun `페이스 상태 안내는 7초 넘게 밀리면 EXPIRED, 재생 직전 상태가 바뀌었으면 STALE로 버린다`() =
        harness { h ->
            h.output.durationMs = 8_000
            h.request("assessment.start", GuidanceSource.ASSESSMENT)
            runCurrent()
            val late = h.request("pace.fast", GuidanceSource.TRACKING, expiresAfterMs = 7_000, isStillValid = { true })
            advanceTimeBy(9_000)
            assertEquals(GuidanceResult.Skipped(late, SkipReason.EXPIRED), h.results[late])

            h.output.durationMs = 2_000
            h.request("assessment.start", GuidanceSource.ASSESSMENT)
            runCurrent()
            var stillFast = true
            val stale = h.request("pace.fast", GuidanceSource.TRACKING, expiresAfterMs = 7_000, isStillValid = { stillFast })
            stillFast = false
            advanceTimeBy(3_000)
            assertEquals(GuidanceResult.Skipped(stale, SkipReason.STALE), h.results[stale])
            assertEquals(listOf("assessment.start", "assessment.start"), h.spokenKeys())
        }

    @Test
    fun `1km 구간 안내는 버리지 않고 재생 직전 값으로 문장을 다시 만든다`() =
        harness { h ->
            h.output.durationMs = 30_000
            h.request("assessment.start", GuidanceSource.ASSESSMENT)
            runCurrent()
            var remaining = "20분"
            val split = h.request("split.km", GuidanceSource.TRACKING, refreshArgs = { mapOf("km" to "1", "remaining" to remaining) })
            remaining = "19분"
            advanceTimeBy(31_000)

            val result = h.results[split] as GuidanceResult.Spoken
            assertEquals("1킬로, 남은 19분이에요", result.text)
        }

    @Test
    fun `007·008 요청은 요청에 담긴 만료만 따르고 null이면 오래 기다려도 재생한다`() =
        harness { h ->
            h.output.durationMs = 30_000
            h.request("assessment.start", GuidanceSource.ASSESSMENT)
            runCurrent()
            val noExpiry = h.request("interval.switch", GuidanceSource.INTERVAL)
            val tenSeconds = h.request("fatigue.overload", GuidanceSource.FATIGUE, expiresAfterMs = 10_000)
            advanceTimeBy(70_000)

            assertTrue(h.results[noExpiry] is GuidanceResult.Spoken)
            assertEquals(GuidanceResult.Skipped(tenSeconds, SkipReason.EXPIRED), h.results[tenSeconds])
        }

    @Test
    fun `같은 dedupeKey 요청은 큐에 있던 요청을 바꾼다`() =
        harness { h ->
            h.request("assessment.start", GuidanceSource.ASSESSMENT)
            runCurrent()
            val old = h.request("fatigue.overload", GuidanceSource.FATIGUE, dedupeKey = "overload")
            val new = h.request("fatigue.overload", GuidanceSource.FATIGUE, dedupeKey = "overload")
            advanceTimeBy(10_000)

            assertEquals(GuidanceResult.Skipped(old, SkipReason.STALE), h.results[old])
            assertTrue(h.results[new] is GuidanceResult.Spoken)
            assertEquals(listOf("assessment.start", "fatigue.overload"), h.spokenKeys())
        }

    @Test
    fun `없는 문구·세션 없음·음성 꺼짐은 바로 건너뛴다`() =
        harness { h ->
            val unknown = h.request("nope.key", GuidanceSource.TRACKING)
            h.enabled = false
            val disabled = h.request("pace.fast", GuidanceSource.TRACKING)
            h.active = false
            val noSession = h.request("pace.fast", GuidanceSource.TRACKING)
            runCurrent()

            assertEquals(GuidanceResult.Skipped(unknown, SkipReason.UNKNOWN_PHRASE), h.results[unknown])
            assertEquals(GuidanceResult.Skipped(disabled, SkipReason.VOICE_DISABLED), h.results[disabled])
            assertEquals(GuidanceResult.Skipped(noSession, SkipReason.NO_SESSION), h.results[noSession])
            assertEquals(emptyList<String>(), h.spokenKeys())
        }

    @Test
    fun `설정을 읽기 전에 들어온 요청은 읽을 때까지 미루고 꺼져 있으면 건너뛴다`() =
        harness { h ->
            h.enabled = null
            val ticket = h.request("pace.fast", GuidanceSource.TRACKING)
            advanceTimeBy(100)
            runCurrent()
            assertEquals(null, h.results[ticket])

            h.loaded.complete(false)
            runCurrent()

            assertEquals(GuidanceResult.Skipped(ticket, SkipReason.VOICE_DISABLED), h.results[ticket])
            assertEquals(emptyList<String>(), h.spokenKeys())
        }

    @Test
    fun `설정을 읽기 전에 들어온 요청은 켜져 있으면 읽은 뒤 재생한다`() =
        harness { h ->
            h.enabled = null
            val ticket = h.request("pace.fast", GuidanceSource.TRACKING)
            advanceTimeBy(100)

            h.loaded.complete(true)
            advanceTimeBy(100)
            runCurrent()

            assertTrue(h.results[ticket] is GuidanceResult.Spoken)
            assertEquals(listOf("pace.fast"), h.spokenKeys())
        }

    @Test
    fun `재생을 시작한 발화만 로그에 남는다`() =
        harness { h ->
            h.request("pace.fast", GuidanceSource.TRACKING)
            advanceTimeBy(100)
            h.output.nextOutcome = SpeakOutcome.IN_CALL
            val inCall = h.request("pace.in_range", GuidanceSource.TRACKING)
            h.request("nope.key", GuidanceSource.TRACKING)
            advanceTimeBy(10_000)

            assertEquals(GuidanceResult.Skipped(inCall, SkipReason.IN_CALL), h.results[inCall])
            val logs = h.queue.drainVoiceLogs()
            assertEquals(listOf("pace.fast"), logs.map { it.phraseKey })
            assertEquals("tracking-1", logs.single().ruleVersion)
            assertEquals(emptyList<Any>(), h.queue.drainVoiceLogs())
        }

    @Test
    fun `재생 시작 전에 끊긴 발화는 TTS_UNAVAILABLE이 아니라 STALE로 돌려준다`() =
        harness { h ->
            h.output.nextOutcome = SpeakOutcome.INTERRUPTED
            val interrupted = h.request("pace.fast", GuidanceSource.TRACKING)
            advanceTimeBy(100)
            h.output.nextOutcome = SpeakOutcome.TTS_UNAVAILABLE
            val unavailable = h.request("pace.in_range", GuidanceSource.TRACKING)
            advanceTimeBy(100)

            assertEquals(GuidanceResult.Skipped(interrupted, SkipReason.STALE), h.results[interrupted])
            assertEquals(GuidanceResult.Skipped(unavailable, SkipReason.TTS_UNAVAILABLE), h.results[unavailable])
            assertEquals(emptyList<Any>(), h.queue.drainVoiceLogs())
        }
}
