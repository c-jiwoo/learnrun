package com.learnrun.feature.tracking.audio

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** 재생 전 실패만 재시도한다. 이미 시작한 문장이나 사용자가 중단한 문장은 다시 읽지 않는다. */
internal class FallbackVoiceOutput(
    private val preferred: VoiceOutput,
    private val fallback: VoiceOutput,
) : VoiceOutput {
    private val generation = AtomicLong()

    override suspend fun speak(
        text: String,
        onStarted: () -> Unit,
    ): SpeakOutcome {
        val requestedGeneration = generation.get()
        val started = AtomicBoolean(false)
        val result =
            preferred.speak(text) {
                started.set(true)
                onStarted()
            }
        if (requestedGeneration != generation.get()) return SpeakOutcome.INTERRUPTED
        return if (result == SpeakOutcome.TTS_UNAVAILABLE && !started.get()) {
            fallback.speak(text, onStarted)
        } else {
            result
        }
    }

    override fun stop() {
        generation.incrementAndGet()
        preferred.stop()
        fallback.stop()
    }
}
