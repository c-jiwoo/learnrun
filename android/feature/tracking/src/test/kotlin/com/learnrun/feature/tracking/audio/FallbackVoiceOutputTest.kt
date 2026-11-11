package com.learnrun.feature.tracking.audio

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** 선택 실패·발화 후 오류·사용자 중단을 구분해 같은 안내를 두 번 읽지 않는지 검증한다. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FallbackVoiceOutputTest {
    private class FakeOutput(
        var result: SpeakOutcome = SpeakOutcome.DONE,
        var starts: Boolean = true,
    ) : VoiceOutput {
        var calls = 0
        var stops = 0
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun speak(
            text: String,
            onStarted: () -> Unit,
        ): SpeakOutcome {
            calls++
            gate?.await()
            if (starts) onStarted()
            return result
        }

        override fun stop() {
            stops++
            gate?.complete(Unit)
        }
    }

    @Test
    fun `삼성이 성공하면 기본 엔진을 호출하지 않는다`() =
        runTest {
            val samsung = FakeOutput()
            val default = FakeOutput()
            var starts = 0
            assertEquals(SpeakOutcome.DONE, FallbackVoiceOutput(samsung, default).speak("안내") { starts++ })
            assertEquals(1, starts)
            assertEquals(0, default.calls)
        }

    @Test
    fun `삼성이 재생 전에 거부하면 기본 엔진으로 한 번 전환한다`() =
        runTest {
            val samsung = FakeOutput(SpeakOutcome.TTS_UNAVAILABLE, starts = false)
            val default = FakeOutput()
            var starts = 0
            assertEquals(SpeakOutcome.DONE, FallbackVoiceOutput(samsung, default).speak("안내") { starts++ })
            assertEquals(1, samsung.calls)
            assertEquals(1, default.calls)
            assertEquals(1, starts)
        }

    @Test
    fun `삼성에서 시작한 문장은 실패해도 다시 읽지 않는다`() =
        runTest {
            val samsung = FakeOutput(SpeakOutcome.TTS_UNAVAILABLE)
            val default = FakeOutput()
            assertEquals(SpeakOutcome.TTS_UNAVAILABLE, FallbackVoiceOutput(samsung, default).speak("안내") {})
            assertEquals(0, default.calls)
        }

    @Test
    fun `중단과 통화 포커스 거절은 기본 엔진으로 재시도하지 않는다`() =
        runTest {
            for (outcome in listOf(SpeakOutcome.INTERRUPTED, SpeakOutcome.IN_CALL, SpeakOutcome.FOCUS_DENIED)) {
                val default = FakeOutput()
                assertEquals(outcome, FallbackVoiceOutput(FakeOutput(outcome, starts = false), default).speak("안내") {})
                assertEquals(0, default.calls)
            }
        }

    @Test
    fun `두 엔진 모두 불가능하면 unavailable이고 시작 콜백은 없다`() =
        runTest {
            val samsung = FakeOutput(SpeakOutcome.TTS_UNAVAILABLE, starts = false)
            val default = FakeOutput(SpeakOutcome.TTS_UNAVAILABLE, starts = false)
            var starts = 0
            assertEquals(SpeakOutcome.TTS_UNAVAILABLE, FallbackVoiceOutput(samsung, default).speak("안내") { starts++ })
            assertEquals(0, starts)
        }

    @Test
    fun `삼성 연결을 기다리다가 중단하면 기본 엔진을 실행하지 않는다`() =
        runTest {
            val samsung = FakeOutput(SpeakOutcome.TTS_UNAVAILABLE, starts = false).apply { gate = CompletableDeferred() }
            val default = FakeOutput()
            val output = FallbackVoiceOutput(samsung, default)
            val result = async { output.speak("안내") {} }
            runCurrent()
            output.stop()
            assertEquals(SpeakOutcome.INTERRUPTED, result.await())
            assertEquals(0, default.calls)
            assertEquals(1, samsung.stops)
            assertEquals(1, default.stops)
        }

    @Test
    fun `코루틴 취소는 기본 엔진 전환을 유발하지 않는다`() =
        runTest {
            val samsung = FakeOutput().apply { gate = CompletableDeferred() }
            val default = FakeOutput()
            val result = async { FallbackVoiceOutput(samsung, default).speak("안내") {} }
            runCurrent()
            result.cancelAndJoin()
            assertEquals(0, default.calls)
        }
}
