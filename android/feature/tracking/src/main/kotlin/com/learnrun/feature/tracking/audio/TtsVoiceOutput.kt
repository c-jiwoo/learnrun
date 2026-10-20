package com.learnrun.feature.tracking.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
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
 *
 * 오디오(T063): 발화마다 `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`으로 음악을 잠깐 낮추고 끝나면 돌려준다(FR-021).
 * 통화 중이거나 포커스를 못 받으면 건너뛴다(FR-023). 출력 장치는 시스템 경로를 따른다. 이어폰이 없으면 스피커로 나가고,
 * 달리는 중 이어폰이 끊겨도(`ACTION_AUDIO_BECOMING_NOISY`) 안내를 멈추지 않으므로 다음 발화부터 스피커로 이어서 나간다.
 * 다시 연결되면 시스템이 이어폰으로 돌린다(FR-022). 재생 중인 문장은 끊지 않는다.
 */
class TtsVoiceOutput(
    context: Context,
) : VoiceOutput {
    private class Utterance(
        val onStarted: () -> Unit,
        val done: CompletableDeferred<SpeakOutcome>,
    )

    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes =
        AudioAttributes
            .Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    private val focus =
        AudioFocusRequest
            .Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { }
            .build()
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
                    tts.setAudioAttributes(attributes)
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
        if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) return SpeakOutcome.IN_CALL
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return SpeakOutcome.FOCUS_DENIED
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
            audio.abandonAudioFocusRequest(focus)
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

    // 오디오 속성은 setAudioAttributes로 정했다. stream을 따로 주면 그 속성을 덮어쓰므로 비워 둔다.
    private fun params(): Bundle = Bundle()
}
