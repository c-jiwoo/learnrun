package com.learnrun.feature.tracking.audio

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 시스템 TTS 출력(research 11절). 서비스 시작 때 만들어 미리 초기화해 첫 안내가 늦지 않게 한다.
 * 한국어 음성이 없으면 [unavailable]이 true가 되고 모든 발화를 TTS_UNAVAILABLE로 돌려준다. 기록은 계속한다.
 */
class TtsVoiceOutput(
    context: Context,
) : VoiceOutput {
    private class Utterance(
        val onStarted: () -> Unit,
        val done: CompletableDeferred<SpeakOutcome>,
    )

    private val ready = CompletableDeferred<Boolean>()
    private val utterances = ConcurrentHashMap<String, Utterance>()
    private val unavailableFlow = MutableStateFlow(false)
    private lateinit var tts: TextToSpeech

    /** 한국어 TTS를 쓸 수 없으면 true. 화면에 한 번 알린다. */
    val unavailable: StateFlow<Boolean> = unavailableFlow.asStateFlow()

    private val listener =
        object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {
                utterances[utteranceId]?.onStarted?.invoke()
            }

            override fun onDone(utteranceId: String) {
                utterances[utteranceId]?.done?.complete(SpeakOutcome.DONE)
            }

            override fun onStop(
                utteranceId: String,
                interrupted: Boolean,
            ) {
                utterances[utteranceId]?.done?.complete(SpeakOutcome.INTERRUPTED)
            }

            @Deprecated("API 21 이전 콜백")
            override fun onError(utteranceId: String) {
                utterances[utteranceId]?.done?.complete(SpeakOutcome.TTS_UNAVAILABLE)
            }

            override fun onError(
                utteranceId: String,
                errorCode: Int,
            ) {
                utterances[utteranceId]?.done?.complete(SpeakOutcome.TTS_UNAVAILABLE)
            }
        }

    init {
        tts =
            TextToSpeech(context.applicationContext) { status ->
                val korean = status == TextToSpeech.SUCCESS && tts.isLanguageAvailable(Locale.KOREAN) >= TextToSpeech.LANG_AVAILABLE
                if (korean) {
                    tts.language = Locale.KOREAN
                    tts.setOnUtteranceProgressListener(listener)
                }
                unavailableFlow.value = !korean
                ready.complete(korean)
            }
    }

    override suspend fun speak(
        text: String,
        onStarted: () -> Unit,
    ): SpeakOutcome {
        if (!ready.await()) return SpeakOutcome.TTS_UNAVAILABLE
        val id = UUID.randomUUID().toString()
        val utterance = Utterance(onStarted, CompletableDeferred())
        utterances[id] = utterance
        return try {
            if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, params(), id) != TextToSpeech.SUCCESS) {
                SpeakOutcome.TTS_UNAVAILABLE
            } else {
                utterance.done.await()
            }
        } finally {
            utterances.remove(id)
        }
    }

    override fun stop() {
        if (ready.isCompleted) tts.stop()
    }

    /** 서비스가 끝날 때 부른다. */
    fun shutdown() {
        tts.stop()
        tts.shutdown()
        utterances.values.forEach { it.done.complete(SpeakOutcome.INTERRUPTED) }
    }

    /** 발화별 오디오 속성. 오디오 포커스·출력 장치 처리는 T063에서 붙인다. */
    private fun params(): Bundle = Bundle()
}
