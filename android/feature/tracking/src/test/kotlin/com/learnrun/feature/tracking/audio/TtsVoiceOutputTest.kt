package com.learnrun.feature.tracking.audio

import android.speech.tts.TextToSpeech
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech
import java.util.Locale

/** 문장 하나의 실패를 한국어 음성 준비 상태와 혼동하지 않는지 실제 출력 조합으로 확인한다. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TtsVoiceOutputTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `삼성 발화가 시작 후 실패해도 기본 한국어 음성이 있으면 unavailable이 아니다`() =
        runBlocking {
            ShadowTextToSpeech.addLanguageAvailability(Locale.KOREAN)
            val context = SamsungTtsTestContext()
            val output = TtsVoiceOutput(context)
            shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).onInitListener.onInit(TextToSpeech.SUCCESS)
            try {
                val result = async(Dispatchers.Default) { output.speak("안내") {} }
                context.engine.awaitSpeech()
                context.engine.callback(1)
                context.engine.callback(4)
                assertEquals(SpeakOutcome.TTS_UNAVAILABLE, withTimeout(5_000) { result.await() })
                assertFalse(output.unavailable.value)
            } finally {
                output.shutdown()
            }
        }

    @Test fun `삼성과 기본 한국어 음성이 모두 준비되지 않으면 unavailable이다`() =
        runBlocking {
            val output = TtsVoiceOutput(SamsungTtsTestContext(acceptBind = false))
            shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).onInitListener.onInit(TextToSpeech.ERROR)
            try {
                withTimeout(5_000) { output.unavailable.first { it } }
                assertEquals(SpeakOutcome.TTS_UNAVAILABLE, output.speak("안내") {})
            } finally {
                output.shutdown()
            }
        }

    @Test fun `기본 엔진 초기화가 실패해도 삼성 음성으로 재생하면 unavailable이 아니다`() =
        runBlocking {
            val context = SamsungTtsTestContext()
            val output = TtsVoiceOutput(context)
            shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).onInitListener.onInit(TextToSpeech.ERROR)
            try {
                val result = async(Dispatchers.Default) { output.speak("안내") {} }
                context.engine.awaitSpeech()
                context.engine.callback(1)
                context.engine.callback(2)
                assertEquals(SpeakOutcome.DONE, withTimeout(5_000) { result.await() })
                assertFalse(output.unavailable.value)
            } finally {
                output.shutdown()
            }
        }
}
